package ephyra.domain.manga.model

import ephyra.source.api.SourceContentItem
import ephyra.source.api.SourceId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Pins how [SourceContentItem.toDomainManga] maps the gateway's stable string [SourceId]
 * onto the domain's legacy numeric `source` field.
 *
 * The first mapping parsed the raw value as a number, so a gateway id like "legacy:123"
 * collapsed to source -1 — every global-search hit resolved to a missing source and could
 * not load details/chapters/covers on open.
 */
class SourceContentItemMappingTest {

    private fun item(sourceId: String) = SourceContentItem(
        sourceId = SourceId(sourceId),
        url = "/manga/1",
        title = "Manga",
    )

    @Test
    fun `legacy-prefixed id maps to the numeric source id`() {
        assertEquals(123L, item("legacy:123").toDomainManga().source)
    }

    @Test
    fun `bare numeric id maps to the numeric source id`() {
        assertEquals(123L, item("123").toDomainManga().source)
    }

    @Test
    fun `non-numeric id falls back to -1`() {
        assertEquals(-1L, item("source-a").toDomainManga().source)
    }
}
