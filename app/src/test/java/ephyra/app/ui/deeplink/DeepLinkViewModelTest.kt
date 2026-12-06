package ephyra.app.ui.deeplink

import app.cash.turbine.test
import ephyra.domain.chapter.interactor.SyncChaptersWithSource
import ephyra.domain.chapter.model.Chapter
import ephyra.domain.chapter.repository.ChapterRepository
import ephyra.domain.manga.interactor.NetworkToLocalManga
import ephyra.domain.source.model.StubSourceInfo
import ephyra.domain.source.service.SourceManager
import ephyra.source.api.LegacySourceGateway
import ephyra.source.api.SourceGateway
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.ResolvableSource
import eu.kanade.tachiyomi.source.online.UriType
import io.mockk.coEvery
import io.mockk.every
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
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DeepLinkViewModelTest {

    private var testCatalogueSources: List<SourceGateway> = emptyList()

    private val fakeSourceManager = object : SourceManager {
        override val isInitialized: StateFlow<Boolean> = MutableStateFlow(true)
        override val catalogueSourceFlow: Flow<List<SourceGateway>> = flowOf(emptyList())
        override fun get(sourceKey: Long): SourceGateway? = null
        override fun getOrStub(sourceKey: Long): SourceGateway = mockk(relaxed = true)
        override fun getOnlineSources(): List<SourceGateway> = emptyList()
        override fun getCatalogueSources(): List<SourceGateway> = testCatalogueSources
        override fun getStubSources(): List<StubSourceInfo> = emptyList()
    }

    private val networkToLocalManga: NetworkToLocalManga = mockk(relaxed = true)
    private val chapterRepository: ChapterRepository = mockk(relaxed = true)
    private val syncChaptersWithSource: SyncChaptersWithSource = mockk(relaxed = true)

    private val testDispatcher = UnconfinedTestDispatcher()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        testCatalogueSources = emptyList()
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel() = DeepLinkViewModel(
        sourceManager = fakeSourceManager,
        networkToLocalManga = networkToLocalManga,
        chapterRepository = chapterRepository,
        syncChaptersWithSource = syncChaptersWithSource,
    )

    @Test
    fun `when query has no resolvable source, transitions to NoResults and emits NavigateToGlobalSearch`() = runTest {
        testCatalogueSources = emptyList()

        val viewModel = createViewModel()

        viewModel.effects.test {
            viewModel.init("https://unknown.com/manga/123")
            val effect = awaitItem()
            assertTrue(effect is DeepLinkViewModel.Effect.NavigateToGlobalSearch)
            assertEquals(
                "https://unknown.com/manga/123",
                (effect as DeepLinkViewModel.Effect.NavigateToGlobalSearch).query,
            )
        }

        assertEquals(DeepLinkViewModel.State.NoResults, viewModel.state.value)
    }

    // The SourceGateway migration moved the view model behind the gateway boundary: it sees a
    // SourceGateway, and resolvability is reached by wrapping the legacy source in a
    // LegacySourceGateway so the screen adapters can unwrap it. Details flow through the
    // gateway getDetails contract, not through the legacy getManga path this test used to stub.
    private interface TestResolvableSource : Source, ResolvableSource

    private fun resolvableGateway(uri: String, uriType: UriType): LegacySourceGateway {
        val mockSource: TestResolvableSource = mockk(relaxed = true)
        every { mockSource.id } returns 1L
        every { mockSource.name } returns "Test Source"
        every { mockSource.getUriType(uri) } returns uriType
        coEvery { mockSource.getMangaDetails(any()) } returns SManga.create().apply {
            url = uri
            title = "Test Manga"
        }
        return LegacySourceGateway(mockSource)
    }

    @Test
    fun `when query matches manga uri, transitions to Result and emits NavigateToMangaDetails`() = runTest {
        val uri = "https://source.com/manga/42"
        testCatalogueSources = listOf(resolvableGateway(uri, UriType.Manga))

        val viewModel = createViewModel()

        var details: DeepLinkViewModel.Effect.NavigateToMangaDetails? = null
        viewModel.effects.test {
            viewModel.init(uri)
            val effect = awaitItem()
            details = effect as DeepLinkViewModel.Effect.NavigateToMangaDetails
        }

        val state = viewModel.state.value as DeepLinkViewModel.State.Result
        assertEquals(uri, state.manga.url)
        assertEquals(state.manga.id, details?.mangaId)
    }

    @Test
    fun `when query matches chapter uri, transitions to Result and emits OpenReader`() = runTest {
        val uri = "https://source.com/chapter/100"
        testCatalogueSources = listOf(resolvableGateway(uri, UriType.Chapter))

        val mockChapter: Chapter = mockk(relaxed = true) {
            every { id } returns 999L
            every { url } returns uri
        }
        coEvery { chapterRepository.getChapterByUrlAndMangaId(any(), any()) } returns mockChapter

        val viewModel = createViewModel()

        var reader: DeepLinkViewModel.Effect.OpenReader? = null
        viewModel.effects.test {
            viewModel.init(uri)
            val effect = awaitItem()
            reader = effect as DeepLinkViewModel.Effect.OpenReader
        }

        val state = viewModel.state.value as DeepLinkViewModel.State.Result
        assertEquals(999L, state.chapterId)
        assertEquals(state.manga.id, reader?.mangaId)
        assertEquals(999L, reader?.chapterId)
    }
}
