package ephyra.domain.reader.media

/**
 * A bounded LRU cache for decoded page slices, sized by an exact byte count.
 *
 * This is the decoded-pixel counterpart to [BoundedPageByteStore]: that store bounds the *encoded*
 * page bytes, this bounds the *decoded* `Bitmap`s produced by region slicing. The two exist because
 * they bound different allocations — a page's compressed bytes are small and durable, while its
 * decoded slices are ~4 bytes/pixel and are what actually exhausts the heap on a long strip.
 *
 * The rules mirror the byte store, minus pins (a slice set is never pinned: the composition that is
 * rendering it holds its own reference, and the cache is only a cross-composition backup):
 *
 *  1. **Oversized values are refused, not admitted.** A set larger than the whole budget can never be
 *     retained alongside anything else; admitting it would evict the working set and then itself.
 *  2. **Accounting is exact.** [retainedBytes] is mutated by the same operations that mutate the map,
 *     so it cannot drift into reporting a full cache that is nearly empty.
 *
 * **Thread safety.** Every mutator is `@Synchronized`: the decode path runs `withIOContext` per
 * visible page on several `Dispatchers.IO` threads at once, so two concurrent `put`s would otherwise
 * lose a counter update and exceed the budget this class exists to enforce.
 *
 * [sizeOf] is supplied by the caller because the value type is generic — the domain cannot name
 * `Bitmap`, so the byte cost of a value is the one thing the cache cannot know on its own.
 */
class BoundedSliceCache<V>(
    val budgetBytes: Int,
    private val sizeOf: (V) -> Int,
) {

    init {
        require(budgetBytes > 0) { "budgetBytes must be positive" }
    }

    private data class Entry<V>(val value: V, val bytes: Int)

    /** Insertion-ordered map used as an LRU: re-inserting on access moves the key to the end. */
    private val entries = LinkedHashMap<SliceCacheKey, Entry<V>>()

    private var retained = 0

    /** Sum of the byte costs of the entries actually held, for tests to cross-check [retainedBytes]. */
    val retainedEntryBytes: Int
        get() = synchronized(this) { entries.values.sumOf { it.bytes } }

    /** Number of retained entries. */
    val entryCount: Int
        get() = synchronized(this) { entries.size }

    /** Bytes currently retained. */
    val retainedBytes: Int
        get() = synchronized(this) { retained }

    /**
     * Returns the cached value for [key], or null on a miss. Marks the entry most recently used.
     */
    @Synchronized
    fun get(key: SliceCacheKey): V? {
        val entry = entries[key] ?: return null
        entries.remove(key)
        entries[key] = entry
        return entry.value
    }

    /**
     * Retains [value] under [key], evicting least-recently-used entries to make room.
     *
     * Returns `true` when the value was retained, `false` when it was refused (empty, or larger than
     * the whole budget). A refused value is never admitted and never triggers an eviction.
     */
    @Synchronized
    fun put(key: SliceCacheKey, value: V): Boolean {
        val bytes = sizeOf(value)
        if (bytes <= 0 || bytes > budgetBytes) return false

        val existing = entries.remove(key)
        if (existing != null) retained -= existing.bytes

        var needed = retained + bytes
        if (needed > budgetBytes) {
            evictUntil(needed - budgetBytes)
        }
        if (retained + bytes > budgetBytes) return false

        entries[key] = Entry(value, bytes)
        retained += bytes
        return true
    }

    /** Removes [key] and returns its value, or null when absent. */
    @Synchronized
    fun remove(key: SliceCacheKey): V? {
        val entry = entries.remove(key) ?: return null
        retained -= entry.bytes
        return entry.value
    }

    /** Drops every entry. Called when the owning chapter is disposed. */
    @Synchronized
    fun clear() {
        entries.clear()
        retained = 0
    }

    /** Drops least-recently-used entries until at least [target] bytes are freed. */
    private fun evictUntil(target: Int) {
        var remaining = target
        if (remaining <= 0) return
        val iterator = entries.entries.iterator()
        while (iterator.hasNext() && remaining > 0) {
            val candidate = iterator.next()
            retained -= candidate.value.bytes
            iterator.remove()
            remaining -= candidate.value.bytes
        }
    }
}
