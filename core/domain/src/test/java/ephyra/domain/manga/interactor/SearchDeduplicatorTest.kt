package ephyra.domain.manga.interactor

import ephyra.source.api.SourceContentItem
import ephyra.source.api.SourceId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Unit tests for [dedupeByUrl] — the search-side URL de-duplication. */
class SearchDeduplicatorTest {

    private fun item(url: String, title: String = "T") =
        SourceContentItem(sourceId = SourceId("src"), url = url, title = title)

    @Test
    fun `empty input produces empty output`() {
        assertTrue(dedupeByUrl(emptyList()).isEmpty())
    }

    @Test
    fun `a single item passes through`() {
        val items = listOf(item("/a"))
        assertEquals(items, dedupeByUrl(items))
    }

    @Test
    fun `duplicate URLs are removed keeping the first`() {
        val items = listOf(item("/a", "First"), item("/a", "Second"), item("/b"))
        val result = dedupeByUrl(items)
        assertEquals(2, result.size)
        assertEquals("First", result.first().title, "the first occurrence must be kept")
        assertEquals("/b", result.last().url)
    }

    @Test
    fun `distinct URLs are all kept`() {
        val items = listOf(item("/a"), item("/b"), item("/c"))
        assertEquals(items, dedupeByUrl(items))
    }

    @Test
    fun `order is preserved`() {
        val items = listOf(item("/c"), item("/a"), item("/b"), item("/a"))
        val result = dedupeByUrl(items)
        assertEquals(listOf("/c", "/a", "/b"), result.map { it.url })
    }
}
