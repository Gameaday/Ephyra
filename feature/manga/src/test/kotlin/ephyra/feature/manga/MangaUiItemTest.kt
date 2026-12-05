package ephyra.feature.manga

import ephyra.domain.manga.model.Manga
import ephyra.domain.manga.model.MangaWithChapterCount
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MangaUiItemTest {

    @Test
    fun `a manga maps to the ui snapshot`() {
        val manga = Manga.create().copy(
            url = "/a",
            title = "A",
            artist = "Ar",
            author = "Au",
            description = "D",
            genre = listOf("X", "Y"),
            status = 1L,
            thumbnailUrl = "t",
            favorite = true,
            canonicalId = "jf:1",
            coverLastModified = 5,
            sourceStatus = 2,
            source = 3,
            fetchInterval = -1,
            dateAdded = 7,
            lastUpdate = 8,
            initialized = true,
            lockedFields = 9,
            notes = "N",
            deadSince = 10,
        )

        val item = manga.toUiItem()

        assertEquals(manga.id, item.id)
        assertEquals("A", item.title)
        assertEquals("Ar", item.artist)
        assertEquals("Au", item.author)
        assertEquals("D", item.description)
        assertEquals(listOf("X", "Y"), item.genre)
        assertEquals(1L, item.status)
        assertEquals("t", item.thumbnailUrl)
        assertTrue(item.favorite)
        assertEquals("jf:1", item.canonicalId)
        assertEquals(5L, item.coverLastModified)
        assertEquals(2, item.sourceStatus)
        assertEquals(3L, item.source)
        assertEquals(-1, item.fetchInterval)
        assertEquals(7L, item.dateAdded)
        assertEquals(8L, item.lastUpdate)
        assertTrue(item.initialized)
        assertEquals(9L, item.lockedFields)
        assertEquals("N", item.notes)
        assertEquals(10L, item.deadSince)
        assertEquals(manga.sorting, item.sorting)
        assertFalse(item.isLocal)
        assertEquals(item.id, item.cover.mangaId)
        assertEquals(item.thumbnailUrl, item.cover.url)
    }

    @Test
    fun `toUiItem maps a duplicate row`() {
        val manga = Manga.create().copy(id = 3L, title = "Alt")
        val duplicate = MangaWithChapterCount(manga = manga, chapterCount = 7L).toUiItem()

        assertEquals(3L, duplicate.manga.id)
        assertEquals("Alt", duplicate.manga.title)
        assertEquals(7, duplicate.chapterCount)
    }

    @Test
    fun `a local source is recognised`() {
        assertTrue(Manga.create().copy(source = 0L).toUiItem().isLocal)
    }
}
