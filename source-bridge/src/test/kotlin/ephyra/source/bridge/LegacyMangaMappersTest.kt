package ephyra.source.bridge

import ephyra.domain.manga.model.Manga
import ephyra.domain.manga.model.UpdateStrategy
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LegacyMangaMappersTest {

    @Test
    fun `a manga round trips through the legacy model`() {
        val manga = Manga.create().copy(
            url = "/series/a",
            title = "A",
            artist = "Artist",
            author = "Author",
            description = "Desc",
            genre = listOf("Action", "Drama"),
            status = 1L,
            thumbnailUrl = "https://example/a.jpg",
            updateStrategy = UpdateStrategy.ALWAYS_UPDATE,
            initialized = true,
        )

        val round = manga.toSManga().toDomainManga(sourceId = 7L)

        assertEquals(manga.copy(source = 7L), round)
    }

    @Test
    fun `copy from a blank legacy model keeps local metadata`() {
        val local = Manga.create().copy(
            title = "Local",
            author = "Me",
            genre = listOf("X"),
            thumbnailUrl = "u",
        )

        val merged = local.copyFrom(eu.kanade.tachiyomi.source.model.SManga.create())

        assertEquals("Local", merged.title)
        assertEquals("Me", merged.author)
        assertEquals(listOf("X"), merged.genre)
        assertEquals("u", merged.thumbnailUrl)
    }
}
