package ephyra.domain.reader.media

/**
 * Derives the decoded-slice cache budget from the device's heap ceiling.
 *
 * A fixed budget is wrong both ways, and more sharply than for the encoded store: a decoded slice is
 * ~4 bytes/pixel, so a single 1080-wide, 2048-tall slice is ~8.4 MiB. A budget that is generous for
 * compressed bytes is a rounding error here, and one that is generous for pixels evicts the renderer.
 *
 * So this is a **smaller fraction of the heap** than [PageByteBudget], clamped at both ends, and it
 * never claims more than [MAX_HEAP_SHARE] of the heap whatever the floor would like.
 *
 * Pure and Android-free so the bounds are testable on the JVM.
 */
object SliceCacheBudget {

    /** Lower clamp. Below roughly this, caching a couple of slices is the best we can do. */
    const val MIN_BYTES: Int = 16 * 1024 * 1024

    /** Upper clamp. A decoded-slice cache larger than this is itself a memory-pressure risk. */
    const val MAX_BYTES: Int = 96 * 1024 * 1024

    /**
     * Share of the heap the decoded working set may occupy.
     *
     * Deliberately a fraction of [PageByteBudget.HEAP_FRACTION]: decoded slices, the Compose image
     * cache, the frame buffers and the encoded store all draw from the same heap, and this cache
     * holds *retained* pixels reusable at any moment.
     */
    const val HEAP_FRACTION: Double = 0.0625

    /**
     * The cache may never claim more than this share of the heap, whatever the floor would like.
     *
     * The ceiling that binds on small devices: a 16 MiB floor is a sensible *cache* size, but on a
     * 64 MB heap it is a quarter of the whole app budget. The floor yields to this, not the reverse.
     */
    const val MAX_HEAP_SHARE: Double = 0.125

    /**
     * Bytes the decoded working set may retain for a device with [memoryClassMb] megabytes of heap.
     *
     * [memoryClassMb] is `ActivityManager.getMemoryClass()` — the per-app ceiling, not device RAM.
     * Zero or negative input is treated as the smallest realistic class rather than producing a zero
     * budget, which would make every [BoundedSliceCache.put] fail and silently disable caching.
     */
    fun forMemoryClassMb(memoryClassMb: Int): Int {
        val heapBytes = (memoryClassMb.coerceAtLeast(1).toLong()) * 1024L * 1024L
        val shareCeiling = minOf(MAX_BYTES.toLong(), (heapBytes * MAX_HEAP_SHARE).toLong())
        val floor = minOf(MIN_BYTES.toLong(), shareCeiling)
        val fractionBytes = (heapBytes * HEAP_FRACTION).toLong()
        return fractionBytes.coerceIn(floor, shareCeiling).toInt()
    }
}
