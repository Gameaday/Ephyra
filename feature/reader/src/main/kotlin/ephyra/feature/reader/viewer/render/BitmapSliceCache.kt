package ephyra.feature.reader.viewer.render

import android.graphics.Bitmap
import ephyra.domain.reader.media.BoundedSliceCache
import ephyra.domain.reader.media.SliceCacheBudget
import ephyra.domain.reader.media.SliceCacheKey

/**
 * A bounded LRU cache of region-decoded page slices — the decoded-pixel counterpart to
 * [ephyra.feature.reader.model.PageByteStoreOwner].
 *
 * That owner bounds the *encoded* page bytes (small, durable); this bounds the *decoded* `Bitmap`s
 * that region slicing produces (~4 bytes/pixel, the allocation that actually exhausts the heap on a
 * long strip). Before this cache, [PagePixelSurface] decoded into `produceState`, so a page's slices
 * were dropped the moment its LazyColumn item was disposed and re-decoded on every revisit. The cache
 * keeps a bounded, LRU working set that survives composition disposal within the chapter, so
 * scrolling back to a page reuses its slices instead of re-decoding them.
 *
 * Chapter-scoped (one per [ephyra.feature.reader.model.ReaderChapter], cleared on disposal), so no
 * stale chapter's pixels survive into the next one — the same discipline as the byte store.
 *
 * The byte cost of a set is the sum of its bitmaps' [Bitmap.getByteCount]; the LRU, the exact
 * accounting and the oversized-value refusal all live in the pure [BoundedSliceCache], which is
 * tested on the JVM. This class only names the Android value type.
 */
class BitmapSliceCache(memoryClassMb: Int) {

    private val cache = BoundedSliceCache<List<Bitmap?>>(
        budgetBytes = SliceCacheBudget.forMemoryClassMb(memoryClassMb),
        sizeOf = { slices -> slices.sumOf { it?.byteCount ?: 0 } },
    )

    /** The cached slice set for [key], or null on a miss. Marks the entry most recently used. */
    fun get(key: SliceCacheKey): List<Bitmap?>? = cache.get(key)

    /**
     * Retains [slices] under [key], evicting least-recently-used sets to make room.
     *
     * Returns `true` when retained, `false` when refused (empty, or larger than the whole budget).
     */
    fun put(key: SliceCacheKey, slices: List<Bitmap?>): Boolean = cache.put(key, slices)

    /** Drops every retained slice set. Called when the owning chapter is disposed. */
    fun clear() = cache.clear()

    /** Bytes currently retained, for tests and the on-device measurement. */
    val retainedBytes: Int get() = cache.retainedBytes

    /** The configured ceiling, for the same reason. */
    val budgetBytes: Int get() = cache.budgetBytes

    /** Number of page slice sets currently held. */
    val entryCount: Int get() = cache.entryCount
}
