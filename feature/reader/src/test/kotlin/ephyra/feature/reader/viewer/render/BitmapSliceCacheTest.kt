package ephyra.feature.reader.viewer.render

import android.graphics.Bitmap
import ephyra.domain.reader.media.SliceCacheKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The Android-value specialization of [ephyra.domain.reader.media.BoundedSliceCache].
 *
 * The LRU, the exact accounting and the oversized-value refusal are the pure cache's, tested on the
 * JVM; this only proves the `Bitmap` byte cost is wired (`Bitmap.getByteCount`) and that a real
 * decoded set round-trips.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BitmapSliceCacheTest {

    private fun key(name: String) =
        SliceCacheKey(pageKey = name, targetWidth = 1080, sliceKey = "0-1", sampleSize = 1)

    private fun bitmap(width: Int, height: Int) =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

    @Test
    fun `a cached set is returned on the next read`() {
        val cache = BitmapSliceCache(memoryClassMb = 512)
        val slices = listOf(bitmap(1080, 256), bitmap(1080, 256))
        assertTrue(cache.put(key("a"), slices))
        val hit = cache.get(key("a"))
        assertNotNull(hit)
        assertEquals(2, hit!!.size)
    }

    @Test
    fun `an unknown key is a miss`() {
        assertNull(BitmapSliceCache(memoryClassMb = 512).get(key("missing")))
    }

    @Test
    fun `retained bytes never exceed the budget`() {
        // The defect this bounds: decoded slices re-decoded on every revisit with no working-set cap.
        val cache = BitmapSliceCache(memoryClassMb = 512)
        repeat(50) { cache.put(key("p$it"), listOf(bitmap(1080, 512))) }
        assertTrue(
            "retained ${cache.retainedBytes} > budget ${cache.budgetBytes}",
            cache.retainedBytes <= cache.budgetBytes,
        )
    }

    @Test
    fun `an oversized set is refused rather than evicting the working set`() {
        val cache = BitmapSliceCache(memoryClassMb = 64) // small budget (8 MB)
        // 8 x 2048x2048 ARGB = 8 x 16 MB = 128 MB, far above the whole budget.
        val huge = (0 until 8).map { bitmap(2048, 2048) }
        assertFalse(
            "a set larger than the whole budget must be refused",
            cache.put(key("huge"), huge),
        )
        assertEquals(0, cache.entryCount)
    }

    @Test
    fun `clear drops everything`() {
        val cache = BitmapSliceCache(memoryClassMb = 512)
        repeat(5) { cache.put(key("p$it"), listOf(bitmap(1080, 256))) }
        assertTrue(cache.entryCount > 0)
        cache.clear()
        assertEquals(0, cache.entryCount)
        assertEquals(0, cache.retainedBytes)
    }
}
