package ephyra.domain.reader.media

/**
 * Identifies one decoded-slice set within the reader's working-set cache.
 *
 * A slice set is the product of four facts, and a cache hit is only correct when all four match:
 *
 *  - [pageKey] — chapter + page index; scopes the entry to one page so a recycled composition for a
 *    different page cannot inherit another page's decoded slices.
 *  - [targetWidth] — the display width the slices were decoded to; a width change (rotation, split
 *    screen) makes the same source rows a different set of bitmaps.
 *  - [sliceKey] — the exact tiling (each slice's top/bottom). Describes geometry, not bytes, so a
 *    hash collision can never reuse a different partition.
 *  - [sampleSize] — the region-decode subsample; a different sample is a different (coarser/finer)
 *    decode of the same rows.
 *
 * Pure and Android-free so the cache that keys on it is testable on the JVM.
 */
data class SliceCacheKey(
    val pageKey: String,
    val targetWidth: Int,
    val sliceKey: String,
    val sampleSize: Int,
)
