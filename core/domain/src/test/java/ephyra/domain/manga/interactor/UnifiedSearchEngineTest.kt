package ephyra.domain.manga.interactor

import app.cash.turbine.test
import ephyra.domain.manga.model.Manga
import ephyra.source.api.SourceContentItem
import ephyra.source.api.SourceDescriptor
import ephyra.source.api.SourceGateway
import ephyra.source.api.SourceId
import ephyra.source.api.SourceKind
import ephyra.source.api.SourcePage
import ephyra.source.api.SourceResult
import ephyra.source.api.SourceSearchRequest
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class UnifiedSearchEngineTest {

    private val networkToLocalManga: NetworkToLocalManga = mockk(relaxed = true)
    private val getFavoritesByCanonicalId: GetFavoritesByCanonicalId = mockk(relaxed = true)

    private val engine = UnifiedSearchEngine(
        networkToLocalManga = networkToLocalManga,
        getFavoritesByCanonicalId = getFavoritesByCanonicalId,
    )

    @Test
    fun `searchSource returns persisted domain mangas on successful query`() = runTest {
        val source: SourceGateway = mockk(relaxed = true) {
            coEvery { search(SourceSearchRequest(query = "Berserk")) } returns SourceResult.Success(
                SourcePage(
                    items = listOf(
                        SourceContentItem(
                            sourceId = SourceId("legacy:1"),
                            url = "/manga/berserk",
                            title = "Berserk",
                        ),
                    ),
                ),
            )
        }
        val persistedManga = Manga.create().copy(id = 1L, url = "/manga/berserk", title = "Berserk")
        coEvery { networkToLocalManga(any<List<Manga>>()) } returns listOf(persistedManga)

        val results = engine.searchSource(source, "Berserk")
        assertEquals(1, results.size)
        assertEquals("Berserk", results.first().title)
    }

    @Test
    fun `matchSource fast paths on Tier 1 Canonical ID match with 1_0 confidence`() = runTest {
        val source: SourceGateway = mockk(relaxed = true) {
            every { descriptor } returns SourceDescriptor(
                id = SourceId("legacy:99"),
                displayName = "Source 99",
                kind = SourceKind.LEGACY_COMPATIBILITY,
                revision = 1L,
                capabilities = emptySet(),
                legacyId = 99L,
            )
        }
        val originManga = Manga.create().copy(
            id = 10L,
            source = 1L,
            title = "Attack on Titan",
            canonicalId = "al:30001",
        )
        val canonicalMatched = Manga.create().copy(
            id = 20L,
            source = 99L,
            title = "Attack on Titan (Source 99)",
            canonicalId = "al:30001",
        )
        coEvery { getFavoritesByCanonicalId.await("al:30001", 10L) } returns listOf(canonicalMatched)

        val match = engine.matchSource(source, originManga, deepSearchMode = false)
        assertEquals(canonicalMatched, match?.manga)
        assertEquals(1.0, match?.matchConfidence)
        assertTrue(match?.isCanonicalMatch == true)
    }

    @Test
    fun `fanOutSearchFlow streams results progressively`() = runTest {
        val source1: SourceGateway = mockk(relaxed = true) {
            coEvery { search(SourceSearchRequest(query = "Naruto")) } returns SourceResult.Success(
                SourcePage(emptyList()),
            )
        }
        val source2: SourceGateway = mockk(relaxed = true) {
            coEvery { search(SourceSearchRequest(query = "Naruto")) } returns SourceResult.Success(
                SourcePage(emptyList()),
            )
        }
        coEvery { networkToLocalManga(any<List<Manga>>()) } returns emptyList()

        engine.fanOutSearchFlow(listOf(source1, source2), "Naruto").test {
            val item1 = awaitItem()
            val item2 = awaitItem()
            assertTrue(item1 is FanOutSearchResult.Success)
            assertTrue(item2 is FanOutSearchResult.Success)
            awaitComplete()
        }
    }
}
