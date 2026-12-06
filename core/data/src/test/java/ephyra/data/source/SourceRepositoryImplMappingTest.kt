package ephyra.data.source

import ephyra.data.room.daos.MangaDao
import ephyra.domain.manga.interactor.NetworkToLocalManga
import ephyra.domain.source.service.SourceManager
import ephyra.source.api.LegacySourceGateway
import ephyra.source.api.SourceGateway
import ephyra.source.bridge.LegacyStubSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.online.HttpSource
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pins how [SourceRepositoryImpl] maps [SourceGateway] values onto the domain [ephyra.domain.source.model.Source].
 *
 * The first mapping parsed the descriptor's stable string id ("legacy:123") as a number — every
 * legacy source collapsed to id -1 — and put the gateway kind name in the language field, so
 * every source claimed a fake language no enabled-language set contains and the Sources tab
 * (language-filtered) came up empty. Legacy identity and language must come from the delegate
 * until the data cutover, and online-ness must include legacy HttpSource delegates, which are
 * what every shipped source is today.
 */
class SourceRepositoryImplMappingTest {

    private fun repositoryWith(catalogue: List<SourceGateway>): SourceRepositoryImpl {
        val sourceManager = mockk<SourceManager>()
        every { sourceManager.catalogueSourceFlow } returns flowOf(catalogue)
        return SourceRepositoryImpl(
            sourceManager = sourceManager,
            mangaDao = mockk(relaxed = true),
            networkToLocalManga = mockk(relaxed = true),
        )
    }

    @Test
    fun `getSources maps a legacy gateway to the delegate id, language, and name`() = runTest {
        val delegate = mockk<Source> {
            every { id } returns 42L
            every { lang } returns "en"
            every { name } returns "Test Source"
        }
        val sources = repositoryWith(listOf(LegacySourceGateway(delegate))).getSources().first()

        assertEquals(1, sources.size)
        with(sources[0]) {
            assertEquals(42L, id)
            assertEquals("en", lang)
            assertEquals("Test Source", name)
            assertFalse(isStub)
        }
    }

    @Test
    fun `getSources flags a stub delegate as stub while keeping its id`() = runTest {
        val delegate = LegacyStubSource(id = 7L, lang = "en", name = "Missing")
        val sources = repositoryWith(listOf(LegacySourceGateway(delegate))).getSources().first()

        assertEquals(1, sources.size)
        with(sources[0]) {
            assertEquals(7L, id)
            assertTrue(isStub)
        }
    }

    @Test
    fun `getOnlineSources includes a legacy gateway wrapping an HttpSource`() = runTest {
        val onlineDelegate = mockk<HttpSource>(relaxed = true) {
            every { id } returns 9L
            every { lang } returns "en"
            every { name } returns "Online"
        }
        val offline = LegacySourceGateway(LegacyStubSource(id = 8L, lang = "en", name = "Missing"))
        val sources = repositoryWith(
            listOf(LegacySourceGateway(onlineDelegate), offline),
        ).getOnlineSources().first()

        assertEquals(listOf(9L), sources.map { it.id })
    }
}
