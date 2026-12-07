package ephyra.domain.reader.media

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SliceCacheBudgetTest {

    @Test
    fun `a small heap clamps to the heap-share ceiling`() {
        // 64 MB heap -> 8 MB by the share ceiling. The 16 MiB floor cannot apply: it is a quarter of
        // the entire heap, so the cache would evict the renderer instead of sitting beside it.
        val budget = SliceCacheBudget.forMemoryClassMb(64)
        assertEquals(8 * 1024 * 1024, budget, "the floor must yield to the heap-share ceiling")
        assertTrue(budget < SliceCacheBudget.MIN_BYTES, "the floor is unreachable on a 64 MB heap")
    }

    @Test
    fun `a large heap clamps down`() {
        // 4096 MB heap -> 256 MB by fraction, which is itself a memory-pressure risk.
        assertEquals(SliceCacheBudget.MAX_BYTES, SliceCacheBudget.forMemoryClassMb(4096))
    }

    @Test
    fun `a mid-range heap tracks the fraction`() {
        // 512 MB * 0.0625 = 32 MB: inside the clamps, so the fraction governs.
        assertEquals(32 * 1024 * 1024, SliceCacheBudget.forMemoryClassMb(512))
    }

    @Test
    fun `the budget grows with the device`() {
        val small = SliceCacheBudget.forMemoryClassMb(256)
        val large = SliceCacheBudget.forMemoryClassMb(1024)
        assertTrue(large > small, "a larger heap must not get a smaller budget")
    }

    @Test
    fun `a nonsensical memory class cannot disable caching`() {
        // The failure this prevents: a zero budget makes every put() return false, so nothing is
        // ever cached and the slice cache silently stops existing.
        assertTrue(SliceCacheBudget.forMemoryClassMb(0) > 0)
        assertTrue(SliceCacheBudget.forMemoryClassMb(-8) > 0)
    }

    @Test
    fun `the budget is always positive and bounded`() {
        for (mb in intArrayOf(1, 16, 64, 128, 256, 512, 1024, 2048, 4096, 16384)) {
            val budget = SliceCacheBudget.forMemoryClassMb(mb)
            assertTrue(budget > 0, "mb=$mb produced a non-positive budget of $budget")
            assertTrue(budget <= SliceCacheBudget.MAX_BYTES, "mb=$mb budget=$budget above ceiling")
        }
    }

    @Test
    fun `the slice budget is smaller than the encoded-byte budget at the same heap`() {
        // Decoded pixels are ~4 bytes each; the slice cache must not claim the encoded store's share.
        for (mb in intArrayOf(64, 256, 512, 1024, 4096)) {
            assertTrue(
                SliceCacheBudget.forMemoryClassMb(mb) < PageByteBudget.forMemoryClassMb(mb),
                "mb=$mb: the decoded-slice budget must be smaller than the encoded-byte budget",
            )
        }
    }
}
