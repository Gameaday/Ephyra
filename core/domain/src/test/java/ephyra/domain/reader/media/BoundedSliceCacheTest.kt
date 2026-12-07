package ephyra.domain.reader.media

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class BoundedSliceCacheTest {

    private fun key(name: String) = SliceCacheKey(pageKey = name, targetWidth = 1080, sliceKey = "0-1", sampleSize = 1)

    /** A cache whose "size" is the string length, so the tests need no Android. */
    private fun cache(budget: Int) = BoundedSliceCache<String>(budgetBytes = budget, sizeOf = { it.length })

    @Test
    fun `a stored value is returned on the next read`() {
        val cache = cache(1024)
        assertTrue(cache.put(key("a"), "hello"))
        assertEquals("hello", cache.get(key("a")))
    }

    @Test
    fun `an unknown key is a miss`() {
        assertNull(cache(1024).get(key("missing")))
    }

    @Test
    fun `retained bytes never exceed the budget`() {
        // The defect this replaces: decoded slices dropped on composition disposal and re-decoded
        // forever, with no bound on the working set.
        val cache = cache(1000)
        repeat(50) { cache.put(key("page-$it"), "x".repeat(300)) }
        assertTrue(cache.retainedBytes <= 1000, "retained ${cache.retainedBytes} > 1000")
    }

    @Test
    fun `a long scroll keeps the cache within budget`() {
        val cache = cache(2048)
        repeat(500) { cache.put(key("page-$it"), "x".repeat(512)) }
        assertTrue(cache.retainedBytes <= 2048)
        assertTrue(cache.entryCount <= 4)
    }

    @Test
    fun `the least recently used entry is evicted first`() {
        val cache = cache(300)
        cache.put(key("a"), "x".repeat(100))
        cache.put(key("b"), "x".repeat(100))
        cache.put(key("c"), "x".repeat(100))
        // Touch a and b so c is now the least recently used.
        cache.get(key("a"))
        cache.get(key("b"))
        cache.put(key("d"), "x".repeat(100))

        assertNull(cache.get(key("c")), "c was least recently used and should be evicted")
        assertEquals("x".repeat(100), cache.get(key("a")))
    }

    @Test
    fun `an oversized value is refused rather than evicting the working set`() {
        // The failure this prevents: admitting a value larger than the whole budget would evict
        // everything and then immediately evict itself, leaving the cache emptier than before.
        val cache = cache(100)
        cache.put(key("a"), "x".repeat(80))
        assertFalse(cache.put(key("huge"), "x".repeat(200)), "oversized value must be refused")
        assertEquals("x".repeat(80), cache.get(key("a")), "the working set must survive the refusal")
    }

    @Test
    fun `an empty value is refused`() {
        assertFalse(cache(1024).put(key("a"), ""), "an empty value has no bytes to account")
    }

    @Test
    fun `replacing a key updates the accounting instead of leaking the old size`() {
        val cache = cache(1024)
        cache.put(key("a"), "x".repeat(100))
        cache.put(key("a"), "y".repeat(50))
        assertEquals(50, cache.retainedBytes, "the replaced value's bytes must be released")
        assertEquals(50, cache.retainedEntryBytes)
    }

    @Test
    fun `remove returns the value and frees its bytes`() {
        val cache = cache(1024)
        cache.put(key("a"), "hello")
        assertEquals("hello", cache.remove(key("a")))
        assertEquals(0, cache.retainedBytes)
        assertNull(cache.get(key("a")))
    }

    @Test
    fun `clear drops everything`() {
        val cache = cache(1024)
        repeat(5) { cache.put(key("p$it"), "x".repeat(100)) }
        cache.clear()
        assertEquals(0, cache.entryCount)
        assertEquals(0, cache.retainedBytes)
    }

    @Test
    fun `the counter always agrees with the real contents`() {
        // The two are maintained by different paths on purpose; recomputing catches drift.
        val cache = cache(1000)
        repeat(20) { cache.put(key("p$it"), "x".repeat(120)) }
        assertEquals(cache.retainedEntryBytes, cache.retainedBytes)
    }

    @Test
    fun `concurrent puts never exceed the budget`() {
        // The decode path runs withIOContext per visible page on several IO threads; two concurrent
        // puts would otherwise lose a counter update and exceed the budget.
        val cache = cache(4096)
        val threads = 8
        val perThread = 200
        val start = CountDownLatch(1)
        val done = CountDownLatch(threads)
        repeat(threads) { t ->
            Thread {
                start.await()
                repeat(perThread) { cache.put(key("t$t-$it"), "x".repeat(64)) }
                done.countDown()
            }.start()
        }
        start.countDown()
        assertTrue(done.await(10, TimeUnit.SECONDS), "workers did not finish")
        assertTrue(cache.retainedBytes <= 4096, "retained ${cache.retainedBytes} exceeded budget")
        assertEquals(cache.retainedEntryBytes, cache.retainedBytes)
    }
}
