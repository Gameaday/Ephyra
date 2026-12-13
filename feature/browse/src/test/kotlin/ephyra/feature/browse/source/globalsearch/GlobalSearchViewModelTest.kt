package ephyra.feature.browse.source.globalsearch

import app.cash.turbine.test
import ephyra.core.common.preference.Preference
import ephyra.domain.extension.service.ExtensionManager
import ephyra.domain.library.model.LibraryManga
import ephyra.domain.manga.interactor.GetLibraryManga
import ephyra.domain.manga.interactor.GetManga
import ephyra.domain.manga.interactor.NetworkToLocalManga
import ephyra.domain.manga.model.Manga
import ephyra.domain.source.model.StubSourceInfo
import ephyra.domain.source.service.SourceManager
import ephyra.domain.source.service.SourcePreferences
import ephyra.source.api.LegacySourceGateway
import ephyra.source.api.SourceGateway
import eu.kanade.tachiyomi.source.CatalogueSource
import io.mockk.every
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GlobalSearchViewModelTest {

    private val sourcePreferences: SourcePreferences = mockk(relaxed = true)
    private val fakeSourceManager = FakeSourceManager()
    private val extensionManager: ExtensionManager = mockk(relaxed = true)
    private val networkToLocalManga: NetworkToLocalManga = mockk(relaxed = true)
    private val getManga: GetManga = mockk(relaxed = true)
    private val searchCache: GlobalSearchCache = mockk(relaxed = true)
    private val recentSearches: RecentSearches = mockk(relaxed = true)
    private val getLibraryManga: GetLibraryManga = mockk(relaxed = true)
    private val unifiedSearchEngine: ephyra.domain.manga.interactor.UnifiedSearchEngine = mockk(relaxed = true)

    private val testDispatcher = UnconfinedTestDispatcher()

    private val enabledLanguagesPref: Preference<Set<String>> = mockk(relaxed = true) {
        every { getSync() } returns setOf("en")
    }
    private val disabledSourcesPref: Preference<Set<String>> = mockk(relaxed = true) {
        every { getSync() } returns emptySet()
    }
    private val pinnedSourcesPref: Preference<Set<String>> = mockk(relaxed = true) {
        every { getSync() } returns emptySet()
    }
    private val filterStatePref: Preference<Boolean> = mockk(relaxed = true) {
        every { changes() } returns flowOf(false)
    }

    // Use a MutableStateFlow for the library flow so it never completes (real getLibraryManga.subscribe() is infinite)
    private val libraryFlow = MutableStateFlow(emptyList<LibraryManga>())

    private lateinit var viewModel: GlobalSearchViewModel

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(testDispatcher)

        every { sourcePreferences.enabledLanguages() } returns enabledLanguagesPref
        every { sourcePreferences.disabledSources() } returns disabledSourcesPref
        every { sourcePreferences.pinnedSources() } returns pinnedSourcesPref
        every { sourcePreferences.globalSearchFilterState() } returns filterStatePref
        every { getLibraryManga.subscribe() } returns libraryFlow
        every { recentSearches.get() } returns listOf("One Piece", "Naruto")

        viewModel = GlobalSearchViewModel(
            sourcePreferences = sourcePreferences,
            sourceManager = fakeSourceManager,
            extensionManager = extensionManager,
            networkToLocalManga = networkToLocalManga,
            getManga = getManga,
            searchCache = searchCache,
            recentSearches = recentSearches,
            getLibraryManga = getLibraryManga,
            unifiedSearchEngine = unifiedSearchEngine,
            ioDispatcher = testDispatcher,
        )
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `initial state has empty query and All filter`() = runTest {
        viewModel.state.test {
            val initial = awaitItem()
            assertNull(initial.searchQuery)
            // Default must be All: pinning-only-by-default left users with no pinned
            // sources with an empty result set on every search.
            assertEquals(SourceFilter.All, initial.sourceFilter)
            assertFalse(initial.onlyShowHasResults)
        }
    }

    @Test
    fun `UpdateSearchQuery event modifies state`() = runTest {
        viewModel.state.test {
            val initial = awaitItem()
            assertNull(initial.searchQuery)

            viewModel.onEvent(SearchScreenEvent.UpdateSearchQuery("Bleach"))

            val updated = awaitItem()
            assertEquals("Bleach", updated.searchQuery)
        }
    }

    @Test
    fun `SetSourceFilter event toggles sourceFilter in state`() = runTest {
        viewModel.state.test {
            val initial = awaitItem()
            assertEquals(SourceFilter.All, initial.sourceFilter)

            viewModel.onEvent(SearchScreenEvent.SetSourceFilter(SourceFilter.PinnedOnly))

            val narrowed = awaitItem()
            assertEquals(SourceFilter.PinnedOnly, narrowed.sourceFilter)

            viewModel.onEvent(SearchScreenEvent.SetSourceFilter(SourceFilter.All))

            val widened = awaitItem()
            assertEquals(SourceFilter.All, widened.sourceFilter)
        }
    }

    @Test
    fun `libraryMatches surfaces library manga matching the query`() = runTest {
        val libraryManga = LibraryManga(
            manga = manga(title = "Berserk"),
            categories = emptyList(),
            totalChapters = 0L,
            readCount = 0L,
            bookmarkCount = 0L,
            latestUpload = 0L,
            chapterFetchedAt = 0L,
            lastRead = 0L,
        )
        libraryFlow.value = listOf(libraryManga)

        viewModel.libraryMatches.test {
            // Query is blank -> no library matches (section is hidden).
            assertTrue(awaitItem().isEmpty())

            viewModel.onEvent(SearchScreenEvent.UpdateSearchQuery("Berserk"))

            val matches = awaitItem()
            assertEquals(1, matches.size)
            assertEquals("Berserk", matches.first().title)
        }
    }

    @Test
    fun `a result manga present in the library is published into resultMangaUpdates`() = runTest {
        val result = Manga.create().copy(id = 0L, source = 7L, url = "/series/1", title = "Series")
        val stored = result.copy(id = 99L, favorite = true)
        every { getManga.subscribe("/series/1", 7L) } returns flowOf(stored)
        coEvery { unifiedSearchEngine.searchSource(any(), any()) } returns listOf(result)
        every { searchCache.get(any()) } returns null

        // Relaxed + explicit identity answers: the gateway descriptor reads more than id/name.
        fakeSourceManager.catalogueSourceList = listOf(
            LegacySourceGateway(
                mockk(relaxed = true) {
                    every { id } returns 7L
                    every { name } returns "Fake"
                    every { lang } returns "en"
                },
            ),
        )

        viewModel.onEvent(SearchScreenEvent.UpdateSearchQuery("Series"))
        viewModel.onEvent(SearchScreenEvent.Search)

        assertEquals(stored, viewModel.state.value.resultMangaUpdates[7L to "/series/1"])
    }

    private class FakeSourceManager : SourceManager {
        var catalogueSourceList: List<SourceGateway> = emptyList()

        override val isInitialized: StateFlow<Boolean> = MutableStateFlow(true)
        override val catalogueSourceFlow: Flow<List<SourceGateway>> = flowOf(emptyList())
        override fun get(sourceKey: Long): SourceGateway? = null
        override fun getOrStub(sourceKey: Long): SourceGateway = mockk(relaxed = true)
        override fun getOnlineSources(): List<SourceGateway> = emptyList()
        override fun getCatalogueSources(): List<SourceGateway> = catalogueSourceList
        override fun getStubSources(): List<StubSourceInfo> = emptyList()
    }
}
