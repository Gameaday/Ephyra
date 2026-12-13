package ephyra.feature.manga

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import ephyra.core.common.preference.Preference
import ephyra.core.common.preference.TriState
import ephyra.core.download.DownloadCache
import ephyra.domain.base.BasePreferences
import ephyra.domain.category.interactor.GetCategories
import ephyra.domain.chapter.interactor.GetAvailableScanlators
import ephyra.domain.chapter.model.Chapter
import ephyra.domain.download.model.Download
import ephyra.domain.download.service.DownloadManager
import ephyra.domain.jellyfin.interactor.SyncJellyfin
import ephyra.domain.library.service.LibraryPreferences
import ephyra.domain.manga.interactor.GetDuplicateLibraryManga
import ephyra.domain.manga.interactor.GetExcludedScanlators
import ephyra.domain.manga.interactor.GetManga
import ephyra.domain.manga.interactor.GetMangaWithChapters
import ephyra.domain.manga.model.Manga
import ephyra.domain.manga.model.MangaUpdate
import ephyra.domain.manga.service.CoverCache
import ephyra.domain.reader.service.ReaderPreferences
import ephyra.domain.source.service.SourceManager
import ephyra.feature.manga.interactor.MangaChapterInteractor
import ephyra.feature.manga.interactor.MangaInfoInteractor
import ephyra.feature.manga.interactor.MangaTrackInteractor
import ephyra.presentation.core.ui.AppInfo
import ephyra.source.api.LegacySourceGateway
import ephyra.source.api.SourceGateway
import eu.kanade.tachiyomi.source.Source
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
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
class MangaViewModelTest {

    private val getManga: GetManga = mockk(relaxed = true)
    private val downloadManager: DownloadManager = mockk(relaxed = true)
    private val downloadCache: DownloadCache = mockk(relaxed = true)
    private val getMangaAndChapters: GetMangaWithChapters = mockk(relaxed = true)
    private val getDuplicateLibraryManga: GetDuplicateLibraryManga = mockk(relaxed = true)
    private val getAvailableScanlators: GetAvailableScanlators = mockk(relaxed = true)
    private val getExcludedScanlators: GetExcludedScanlators = mockk(relaxed = true)
    private val getCategories: GetCategories = mockk(relaxed = true)
    private val sourceManager: SourceManager = mockk(relaxed = true)
    private val mangaInfoInteractor: MangaInfoInteractor = mockk(relaxed = true)
    private val mangaChapterInteractor: MangaChapterInteractor = mockk(relaxed = true)
    private val mangaTrackInteractor: MangaTrackInteractor = mockk(relaxed = true)
    private val syncJellyfin: SyncJellyfin = mockk(relaxed = true)
    private val libraryPreferences: LibraryPreferences = mockk(relaxed = true)
    private val readerPreferences: ReaderPreferences = mockk(relaxed = true)
    private val basePreferences: BasePreferences = mockk(relaxed = true)
    private val coverCache: CoverCache = mockk(relaxed = true)
    private val appInfo: AppInfo = mockk(relaxed = true)

    private val testDispatcher = UnconfinedTestDispatcher()

    private val testManga: Manga = mockk(relaxed = true) {
        every { id } returns 1L
        every { source } returns 100L
        every { favorite } returns false
        every { sortDescending() } returns true
        every { sorting } returns Manga.CHAPTER_SORTING_NUMBER
        every { unreadFilterRaw } returns 0L
        every { downloadedFilterRaw } returns 0L
        every { bookmarkedFilterRaw } returns 0L
    }

    private val testSource: SourceGateway = LegacySourceGateway(
        mockk<Source>(relaxed = true) {
            every { id } returns 100L
        },
    )

    private val chapter1: Chapter = mockk(relaxed = true) {
        every { id } returns 10L
        every { mangaId } returns 1L
        every { chapterNumber } returns 2.0
    }
    private val chapter2: Chapter = mockk(relaxed = true) {
        every { id } returns 20L
        every { mangaId } returns 1L
        every { chapterNumber } returns 1.0
    }

    private lateinit var viewModel: MangaViewModel

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(testDispatcher)

        coEvery { getManga.subscribe(1L) } returns flowOf(testManga)
        every { sourceManager.isInitialized } returns MutableStateFlow(true)
        every { sourceManager.getOrStub(100L) } returns testSource
        coEvery { getMangaAndChapters.subscribe(1L, any()) } returns flowOf(testManga to listOf(chapter1, chapter2))
        every { getAvailableScanlators.subscribe(any()) } returns flowOf(emptySet())
        every { getExcludedScanlators.subscribe(any()) } returns flowOf(emptySet())
        every { mangaTrackInteractor.loggedInTrackersFlow() } returns flowOf(emptyList())
        every { downloadCache.changes } returns MutableSharedFlow<Unit>(replay = 1).apply { tryEmit(Unit) }
        every { downloadManager.queueState } returns MutableStateFlow<List<Download>>(emptyList())

        val startPref: Preference<LibraryPreferences.ChapterSwipeAction> = mockk(relaxed = true) {
            every { changes() } returns flowOf(LibraryPreferences.ChapterSwipeAction.ToggleRead)
        }
        val endPref: Preference<LibraryPreferences.ChapterSwipeAction> = mockk(relaxed = true) {
            every { changes() } returns flowOf(LibraryPreferences.ChapterSwipeAction.ToggleBookmark)
        }
        val defaultCategoryPref: Preference<Int> = mockk(relaxed = true) {
            coEvery { get() } returns 0
        }
        val downloadedOnlyPref: Preference<Boolean> = mockk(relaxed = true) {
            every { getSync() } returns false
            coEvery { get() } returns false
            every { changes() } returns flowOf(false)
        }
        every { libraryPreferences.swipeToStartAction() } returns startPref
        every { libraryPreferences.swipeToEndAction() } returns endPref
        every { libraryPreferences.defaultCategory() } returns defaultCategoryPref
        every { basePreferences.downloadedOnly() } returns downloadedOnlyPref

        viewModel = MangaViewModel(
            getManga = getManga,
            downloadManager = downloadManager,
            downloadCache = downloadCache,
            getMangaAndChapters = getMangaAndChapters,
            getDuplicateLibraryManga = getDuplicateLibraryManga,
            getAvailableScanlators = getAvailableScanlators,
            getExcludedScanlators = getExcludedScanlators,
            getCategories = getCategories,
            sourceManager = sourceManager,
            mangaInfoInteractor = mangaInfoInteractor,
            evictChapterCacheForManga = mockk(relaxed = true),
            mangaChapterInteractor = mangaChapterInteractor,
            mangaTrackInteractor = mangaTrackInteractor,
            syncJellyfin = syncJellyfin,
            libraryPreferences = libraryPreferences,
            readerPreferences = readerPreferences,
            basePreferences = basePreferences,
            coverCache = coverCache,
            appInfo = appInfo,
            ioDispatcher = testDispatcher,
        )
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `initial state is Loading and init transitions to Success`() = runTest {
        viewModel.state.test {
            assertEquals(MangaViewModel.State.Loading, awaitItem())

            viewModel.init(1L, false)

            val success = awaitItem() as MangaViewModel.State.Success
            assertEquals(testManga, success.manga)
            assertEquals(testSource, success.source)
            assertFalse(success.isAnySelected)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `SavedStateHandle with mangaId auto-initializes state to Success`() = runTest {
        val vm = MangaViewModel(
            savedStateHandle = SavedStateHandle(mapOf("mangaId" to 1L, "fromSource" to false)),
            getManga = getManga,
            downloadManager = downloadManager,
            downloadCache = downloadCache,
            getMangaAndChapters = getMangaAndChapters,
            getDuplicateLibraryManga = getDuplicateLibraryManga,
            getAvailableScanlators = getAvailableScanlators,
            getExcludedScanlators = getExcludedScanlators,
            getCategories = getCategories,
            sourceManager = sourceManager,
            mangaInfoInteractor = mangaInfoInteractor,
            evictChapterCacheForManga = mockk(relaxed = true),
            mangaChapterInteractor = mangaChapterInteractor,
            mangaTrackInteractor = mangaTrackInteractor,
            syncJellyfin = syncJellyfin,
            libraryPreferences = libraryPreferences,
            readerPreferences = readerPreferences,
            basePreferences = basePreferences,
            coverCache = coverCache,
            appInfo = appInfo,
            ioDispatcher = testDispatcher,
        )

        vm.state.test {
            val success = awaitItem() as MangaViewModel.State.Success
            assertEquals(testManga, success.manga)
            assertEquals(testSource, success.source)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `ToggleSelection and ClearSelection modify selectedChapterIds`() = runTest {
        viewModel.init(1L, false)

        viewModel.state.test {
            val success = awaitItem() as MangaViewModel.State.Success
            assertTrue(success.selectedChapterIds.isEmpty())

            val item = ChapterList.Item(chapter = chapter1.toUiItem())
            viewModel.onEvent(MangaScreenEvent.ToggleSelection(item, selected = true))

            val selectedState = awaitItem() as MangaViewModel.State.Success
            assertTrue(10L in selectedState.selectedChapterIds)
            assertTrue(selectedState.isAnySelected)

            viewModel.onEvent(MangaScreenEvent.ClearSelection)

            val clearedState = awaitItem() as MangaViewModel.State.Success
            assertTrue(clearedState.selectedChapterIds.isEmpty())
            assertFalse(clearedState.isAnySelected)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `Dialog events show and dismiss dialog in state`() = runTest {
        viewModel.init(1L, false)

        viewModel.state.test {
            val initial = awaitItem() as MangaViewModel.State.Success
            assertNull(initial.dialog)

            viewModel.onEvent(MangaScreenEvent.ShowSettingsDialog)

            val sheetState = awaitItem() as MangaViewModel.State.Success
            assertEquals(MangaViewModel.Dialog.SettingsSheet, sheetState.dialog)

            viewModel.onEvent(MangaScreenEvent.DismissDialog)

            val dismissedState = awaitItem() as MangaViewModel.State.Success
            assertNull(dismissedState.dialog)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `ShowShareRecommendationDialog populates ShareRecommendation dialog in state`() = runTest {
        viewModel.init(1L, false)

        viewModel.state.test {
            val initial = awaitItem() as MangaViewModel.State.Success
            assertNull(initial.dialog)

            viewModel.onEvent(MangaScreenEvent.ShowShareRecommendationDialog)

            val shareDialogState = awaitItem() as MangaViewModel.State.Success
            assertTrue(shareDialogState.dialog is MangaViewModel.Dialog.ShareRecommendation)
            val dialog = shareDialogState.dialog as MangaViewModel.Dialog.ShareRecommendation
            assertEquals(testManga.id, dialog.manga.id)
            assertEquals(testManga.title, dialog.manga.title)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `toggleFavorite calls mangaInfoInteractor updateFavorite`() = runTest {
        coEvery { mangaInfoInteractor.updateFavorite(1L, true) } returns true

        viewModel.init(1L, false)
        viewModel.toggleFavorite()

        coVerify { mangaInfoInteractor.updateFavorite(1L, true) }
        coVerify { mangaChapterInteractor.resetToDefaultSettings(testManga) }
    }

    @Test
    fun `toggleFavorite with explicit default category moves manga to that category`() = runTest {
        val cat1 = ephyra.domain.category.model.Category(id = 5L, name = "Reading", order = 1L, flags = 0L)
        coEvery { getCategories.await() } returns listOf(cat1)
        val defaultPref: Preference<Int> = mockk(relaxed = true) {
            coEvery { get() } returns 5
        }
        every { libraryPreferences.defaultCategory() } returns defaultPref
        coEvery { mangaInfoInteractor.updateFavorite(1L, true) } returns true

        viewModel.init(1L, false)
        viewModel.toggleFavorite()

        coVerify { mangaInfoInteractor.setMangaCategories(1L, listOf(5L)) }
        coVerify { mangaInfoInteractor.updateFavorite(1L, true) }
    }

    @Test
    fun `toggleFavorite with custom categories and no default category shows ChangeCategory dialog`() = runTest {
        val cat1 = ephyra.domain.category.model.Category(id = 5L, name = "Reading", order = 1L, flags = 0L)
        coEvery { getCategories.await() } returns listOf(cat1)
        val defaultPref: Preference<Int> = mockk(relaxed = true) {
            coEvery { get() } returns -1
        }
        every { libraryPreferences.defaultCategory() } returns defaultPref

        viewModel.init(1L, false)
        viewModel.toggleFavorite()

        val dialog = (viewModel.state.value as? MangaViewModel.State.Success)?.dialog
        assertTrue(dialog is MangaViewModel.Dialog.ChangeCategory)
    }

    @Test
    fun `ShowMigrateDialog maps the duplicate to current and the hearted manga to target`() = runTest {
        val duplicate: Manga = mockk(relaxed = true) {
            every { id } returns 2L
        }
        coEvery { getManga.await(2L) } returns duplicate

        viewModel.init(1L, false)
        viewModel.onEvent(MangaScreenEvent.ShowMigrateDialog(duplicate.toUiItem()))

        val dialog = (viewModel.state.value as? MangaViewModel.State.Success)?.dialog
        assertTrue(dialog is MangaViewModel.Dialog.Migrate)
        val migrate = dialog as MangaViewModel.Dialog.Migrate
        assertEquals(duplicate, migrate.current, "the duplicate library entry is migrated FROM")
        assertEquals(testManga, migrate.target, "the hearted alternative-source manga is migrated TO")
    }

    @Test
    fun `FetchAllFromSource triggers syncChaptersWithSource on mangaChapterInteractor`() = runTest {
        viewModel.init(1L, false)
        viewModel.onEvent(MangaScreenEvent.FetchAllFromSource(manualFetch = true))

        coVerify {
            mangaChapterInteractor.syncChaptersWithSource(
                chapters = any(),
                manga = any(),
                source = any(),
                manualFetch = true,
            )
        }
    }

    @Test
    fun `getNextUnreadChapter returns oldest unread chapter when nothing in progress`() = runTest {
        val ch1 = Chapter.create().copy(id = 10L, mangaId = 1L, chapterNumber = 1.0, read = false, lastPageRead = 0)
        val ch2 = Chapter.create().copy(id = 20L, mangaId = 1L, chapterNumber = 2.0, read = false, lastPageRead = 0)
        coEvery { getMangaAndChapters.subscribe(1L, any()) } returns flowOf(testManga to listOf(ch2, ch1))

        viewModel.state.test {
            assertEquals(MangaViewModel.State.Loading, awaitItem())
            viewModel.init(1L, false)
            var success: MangaViewModel.State.Success? = null
            while (success == null || success.chapterListItems.isEmpty()) {
                val item = awaitItem()
                if (item is MangaViewModel.State.Success) {
                    success = item
                }
            }
            assertEquals(ch1.id, viewModel.getNextUnreadChapter()?.id)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `getNextUnreadChapter prioritizes chapter currently in progress`() = runTest {
        val ch1 = Chapter.create().copy(id = 10L, mangaId = 1L, chapterNumber = 1.0, read = true, lastPageRead = 10)
        val ch2 = Chapter.create().copy(id = 20L, mangaId = 1L, chapterNumber = 2.0, read = false, lastPageRead = 5)
        val ch3 = Chapter.create().copy(id = 30L, mangaId = 1L, chapterNumber = 3.0, read = false, lastPageRead = 0)
        coEvery { getMangaAndChapters.subscribe(1L, any()) } returns flowOf(testManga to listOf(ch3, ch2, ch1))

        viewModel.state.test {
            assertEquals(MangaViewModel.State.Loading, awaitItem())
            viewModel.init(1L, false)
            var success: MangaViewModel.State.Success? = null
            while (success == null || success.chapterListItems.isEmpty()) {
                val item = awaitItem()
                if (item is MangaViewModel.State.Success) {
                    success = item
                }
            }
            assertEquals(ch2.id, viewModel.getNextUnreadChapter()?.id)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `chapter gap creates MissingCount items with unique negative IDs`() = runTest {
        val ch1 = Chapter.create().copy(id = 10L, mangaId = 1L, chapterNumber = 1.0)
        val ch5 = Chapter.create().copy(id = 50L, mangaId = 1L, chapterNumber = 5.0)
        val ch10 = Chapter.create().copy(id = 100L, mangaId = 1L, chapterNumber = 10.0)
        coEvery { getMangaAndChapters.subscribe(1L, any()) } returns flowOf(testManga to listOf(ch10, ch5, ch1))

        viewModel.state.test {
            assertEquals(MangaViewModel.State.Loading, awaitItem())
            viewModel.init(1L, false)
            var success: MangaViewModel.State.Success? = null
            while (success == null || success.chapterListItems.isEmpty()) {
                val item = awaitItem()
                if (item is MangaViewModel.State.Success) {
                    success = item
                }
            }
            val missingCountItems = success.chapterListItems.filterIsInstance<ChapterList.MissingCount>()
            assertEquals(2, missingCountItems.size)
            assertTrue(missingCountItems.all { it.id < 0 })
            assertEquals(missingCountItems.map { it.id }.toSet().size, missingCountItems.size)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `reading chapters out of order preserves natural chapter sort order on series page`() = runTest {
        val ch1 = Chapter.create().copy(id = 1L, mangaId = 1L, chapterNumber = 1.0, sourceOrder = 5, read = false)
        val ch2 = Chapter.create().copy(id = 2L, mangaId = 1L, chapterNumber = 2.0, sourceOrder = 4, read = false)
        val ch3 = Chapter.create().copy(id = 3L, mangaId = 1L, chapterNumber = 3.0, sourceOrder = 3, read = false)
        val ch4 = Chapter.create().copy(id = 4L, mangaId = 1L, chapterNumber = 4.0, sourceOrder = 2, read = false)
        val ch5 = Chapter.create().copy(
            id = 5L,
            mangaId = 1L,
            chapterNumber = 5.0,
            sourceOrder = 1,
            read = true,
            lastPageRead = 20,
        )
        val ch6 = Chapter.create().copy(id = 6L, mangaId = 1L, chapterNumber = 6.0, sourceOrder = 0, read = false)

        val mangaDesc = Manga.create().copy(
            id = 1L,
            source = 100L,
            chapterFlags = Manga.CHAPTER_SORT_DESC or Manga.CHAPTER_SORTING_NUMBER,
        )
        // Simulate SQLite query returning read chapter partitioned at the end from unread chapters
        val outOfOrderDbChapters = listOf(ch6, ch4, ch3, ch2, ch1, ch5)

        coEvery { getMangaAndChapters.subscribe(1L, any()) } returns flowOf(mangaDesc to outOfOrderDbChapters)

        viewModel.state.test {
            assertEquals(MangaViewModel.State.Loading, awaitItem())
            viewModel.init(1L, false)
            var success: MangaViewModel.State.Success? = null
            while (success == null || success.chapterListItems.isEmpty()) {
                val item = awaitItem()
                if (item is MangaViewModel.State.Success) {
                    success = item
                }
            }
            val chapterItems = success.chapterListItems.filterIsInstance<ChapterList.Item>()
            assertEquals(6, chapterItems.size)
            // Regardless of read status, chapters are ordered strictly by chapter number descending
            assertEquals(listOf(6L, 5L, 4L, 3L, 2L, 1L), chapterItems.map { it.chapter.id })
            assertFalse(success.filterActive)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `unread filter excludes read chapters and sets filterActive true`() = runTest {
        val ch1 = Chapter.create().copy(id = 1L, mangaId = 1L, chapterNumber = 1.0, read = false)
        val ch2 = Chapter.create().copy(id = 2L, mangaId = 1L, chapterNumber = 2.0, read = true)
        val ch3 = Chapter.create().copy(id = 3L, mangaId = 1L, chapterNumber = 3.0, read = false)

        val mangaWithFilter = Manga.create().copy(
            id = 1L,
            source = 100L,
            chapterFlags = Manga.CHAPTER_SORT_DESC or Manga.CHAPTER_SORTING_NUMBER or Manga.CHAPTER_SHOW_UNREAD,
        )

        coEvery { getMangaAndChapters.subscribe(1L, any()) } returns flowOf(mangaWithFilter to listOf(ch3, ch2, ch1))

        viewModel.state.test {
            assertEquals(MangaViewModel.State.Loading, awaitItem())
            viewModel.init(1L, false)
            var success: MangaViewModel.State.Success? = null
            while (success == null || success.chapterListItems.isEmpty()) {
                val item = awaitItem()
                if (item is MangaViewModel.State.Success) {
                    success = item
                }
            }
            val chapterItems = success.chapterListItems.filterIsInstance<ChapterList.Item>()
            assertEquals(2, chapterItems.size)
            assertEquals(listOf(3L, 1L), chapterItems.map { it.chapter.id })
            assertTrue(success.filterActive)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `MarkPreviousChapterRead marks earlier chapters in reading order not display order`() = runTest {
        val ch1 = Chapter.create().copy(id = 1L, mangaId = 1L, chapterNumber = 1.0, sourceOrder = 2L)
        val ch2 = Chapter.create().copy(id = 2L, mangaId = 1L, chapterNumber = 2.0, sourceOrder = 1L)
        val ch3 = Chapter.create().copy(id = 3L, mangaId = 1L, chapterNumber = 3.0, sourceOrder = 0L)

        // Displayed newest-first (the default chapter list order): ch3, ch2, ch1.
        coEvery { getMangaAndChapters.subscribe(1L, any()) } returns flowOf(testManga to listOf(ch3, ch2, ch1))

        viewModel.init(1L, false)

        // "Mark previous as read" on ch2 must mark ch1 — the chapter displayed *below* ch2
        // that comes before ch2 in chronological reading order.
        viewModel.onEvent(MangaScreenEvent.MarkPreviousChapterRead(ch2.toUiItem()))
        coVerify { mangaChapterInteractor.markChaptersRead(listOf(ch1), true) }
    }

    @Test
    fun `MarkPreviousChapterRead marks earlier chapters in ascending order`() = runTest {
        val ascendingManga: Manga = mockk(relaxed = true) {
            every { id } returns 1L
            every { source } returns 100L
            every { sortDescending() } returns false
            every { sorting } returns Manga.CHAPTER_SORTING_NUMBER
            every { unreadFilterRaw } returns 0L
            every { downloadedFilterRaw } returns 0L
            every { bookmarkedFilterRaw } returns 0L
        }
        val ch1 = Chapter.create().copy(id = 1L, mangaId = 1L, chapterNumber = 1.0, sourceOrder = 2L)
        val ch2 = Chapter.create().copy(id = 2L, mangaId = 1L, chapterNumber = 2.0, sourceOrder = 1L)
        val ch3 = Chapter.create().copy(id = 3L, mangaId = 1L, chapterNumber = 3.0, sourceOrder = 0L)

        // Displayed oldest-first: ch1, ch2, ch3.
        coEvery { getMangaAndChapters.subscribe(1L, any()) } returns flowOf(ascendingManga to listOf(ch1, ch2, ch3))

        viewModel.init(1L, false)

        // "Mark previous as read" on ch2 in ascending sort must mark ch1 (the chapter displayed above it).
        viewModel.onEvent(MangaScreenEvent.MarkPreviousChapterRead(ch2.toUiItem()))
        coVerify { mangaChapterInteractor.markChaptersRead(listOf(ch1), true) }
    }

    @Test
    fun `MarkPreviousChapterRead on the earliest chapter marks nothing`() = runTest {
        val ch1 = Chapter.create().copy(id = 1L, mangaId = 1L, chapterNumber = 1.0, sourceOrder = 1L)
        val ch2 = Chapter.create().copy(id = 2L, mangaId = 1L, chapterNumber = 2.0, sourceOrder = 0L)

        coEvery { getMangaAndChapters.subscribe(1L, any()) } returns flowOf(testManga to listOf(ch2, ch1))

        viewModel.init(1L, false)

        viewModel.onEvent(MangaScreenEvent.MarkPreviousChapterRead(ch1.toUiItem()))
        coVerify(exactly = 0) { mangaChapterInteractor.markChaptersRead(any(), any()) }
    }

    @Test
    fun `bookmark swipe toggles off on the second press without waiting for a re-emit`() = runTest {
        val chaptersFlow = MutableStateFlow(testManga to listOf(chapter1, chapter2))
        coEvery { getMangaAndChapters.subscribe(1L, any()) } returns chaptersFlow

        viewModel.init(1L, false)
        advanceUntilIdle()

        fun itemFor(id: Long): ChapterList.Item =
            (viewModel.state.value as MangaViewModel.State.Success)
                .chapterListItems.filterIsInstance<ChapterList.Item>()
                .first { it.chapter.id == id }

        viewModel.onEvent(
            MangaScreenEvent.ChapterSwipe(
                itemFor(10L),
                LibraryPreferences.ChapterSwipeAction.ToggleBookmark,
            ),
        )
        coVerify { mangaChapterInteractor.bookmarkChapters(any(), true) }
        assertTrue(itemFor(10L).chapter.bookmark)

        // No flow re-emit: the optimistic state update must carry the toggle.
        viewModel.onEvent(
            MangaScreenEvent.ChapterSwipe(
                itemFor(10L),
                LibraryPreferences.ChapterSwipeAction.ToggleBookmark,
            ),
        )
        coVerify { mangaChapterInteractor.bookmarkChapters(any(), false) }
        assertFalse(itemFor(10L).chapter.bookmark)
    }

    @Test
    fun `BookmarkChapters event reflects the write immediately`() = runTest {
        val chaptersFlow = MutableStateFlow(testManga to listOf(chapter1, chapter2))
        coEvery { getMangaAndChapters.subscribe(1L, any()) } returns chaptersFlow

        viewModel.init(1L, false)
        advanceUntilIdle()

        fun itemFor(id: Long): ChapterList.Item =
            (viewModel.state.value as MangaViewModel.State.Success)
                .chapterListItems.filterIsInstance<ChapterList.Item>()
                .first { it.chapter.id == id }

        viewModel.onEvent(MangaScreenEvent.BookmarkChapters(listOf(chapter1.toUiItem()), true))
        coVerify { mangaChapterInteractor.bookmarkChapters(any(), true) }
        assertTrue(itemFor(10L).chapter.bookmark)

        viewModel.onEvent(MangaScreenEvent.BookmarkChapters(listOf(chapter1.toUiItem()), false))
        coVerify { mangaChapterInteractor.bookmarkChapters(any(), false) }
        assertFalse(itemFor(10L).chapter.bookmark)
    }

    @Test
    fun `ToggleAllSelection selects every visible chapter and InvertSelection clears them`() = runTest {
        viewModel.init(1L, false)
        advanceUntilIdle()

        viewModel.state.test {
            val initial = awaitItem() as MangaViewModel.State.Success
            assertTrue(initial.chapterListItems.filterIsInstance<ChapterList.Item>().isNotEmpty())

            viewModel.onEvent(MangaScreenEvent.ToggleAllSelection(selected = true))
            val allSelected = awaitItem() as MangaViewModel.State.Success
            assertTrue(allSelected.isAnySelected)
            assertTrue(allSelected.chapterListItems.filterIsInstance<ChapterList.Item>().all { it.selected })

            viewModel.onEvent(MangaScreenEvent.InvertSelection)
            val inverted = awaitItem() as MangaViewModel.State.Success
            assertFalse(inverted.isAnySelected)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `track, cover, edit-metadata and set-fetch-interval dialogs set the matching dialog`() = runTest {
        viewModel.init(1L, false)
        advanceUntilIdle()

        viewModel.onEvent(MangaScreenEvent.ShowTrackDialog)
        assertTrue((viewModel.state.value as MangaViewModel.State.Success).dialog is MangaViewModel.Dialog.TrackSheet)

        viewModel.onEvent(MangaScreenEvent.ShowCoverDialog)
        assertTrue((viewModel.state.value as MangaViewModel.State.Success).dialog is MangaViewModel.Dialog.FullCover)

        viewModel.onEvent(MangaScreenEvent.ShowEditMetadataDialog)
        assertTrue((viewModel.state.value as MangaViewModel.State.Success).dialog is MangaViewModel.Dialog.EditMetadata)

        viewModel.onEvent(MangaScreenEvent.ShowSetFetchIntervalDialog)
        assertTrue(
            (viewModel.state.value as MangaViewModel.State.Success).dialog is MangaViewModel.Dialog.SetFetchInterval,
        )
    }

    @Test
    fun `ShowDeleteChapterDialog opens the delete confirmation with the given chapters`() = runTest {
        viewModel.init(1L, false)
        advanceUntilIdle()

        viewModel.onEvent(MangaScreenEvent.ShowDeleteChapterDialog(listOf(chapter1.toUiItem())))
        val dialog = (viewModel.state.value as MangaViewModel.State.Success).dialog
        assertTrue(dialog is MangaViewModel.Dialog.DeleteChapters)
    }

    @Test
    fun `MarkChaptersRead marks the resolved chapters read`() = runTest {
        viewModel.init(1L, false)
        advanceUntilIdle()

        viewModel.onEvent(MangaScreenEvent.MarkChaptersRead(listOf(chapter1.toUiItem()), read = true))
        coVerify { mangaChapterInteractor.markChaptersRead(listOf(chapter1), true) }
    }

    @Test
    @Test
    fun `filter, display, sorting and default-settings events delegate to mangaChapterInteractor`() = runTest {
        viewModel.init(1L, false)
        advanceUntilIdle()

        viewModel.onEvent(MangaScreenEvent.SetUnreadFilter(TriState.ENABLED_IS))
        viewModel.onEvent(MangaScreenEvent.SetDownloadedFilter(TriState.ENABLED_IS))
        viewModel.onEvent(MangaScreenEvent.SetBookmarkedFilter(TriState.ENABLED_NOT))
        viewModel.onEvent(MangaScreenEvent.SetDisplayMode(1L))
        viewModel.onEvent(MangaScreenEvent.SetSorting(2L))
        viewModel.onEvent(MangaScreenEvent.SetCurrentSettingsAsDefault(applyToExisting = true))
        viewModel.onEvent(MangaScreenEvent.ResetToDefaultSettings)
        advanceUntilIdle()

        coVerify { mangaChapterInteractor.setUnreadFilter(testManga, TriState.ENABLED_IS) }
        coVerify { mangaChapterInteractor.setDownloadedFilter(testManga, TriState.ENABLED_IS) }
        coVerify { mangaChapterInteractor.setBookmarkedFilter(testManga, TriState.ENABLED_NOT) }
        coVerify { mangaChapterInteractor.setDisplayMode(testManga, 1L) }
        coVerify { mangaChapterInteractor.setSorting(testManga, 2L) }
        coVerify { mangaChapterInteractor.setCurrentSettingsAsDefault(testManga, true) }
        coVerify { mangaChapterInteractor.resetToDefaultSettings(testManga) }
    }

    @Test
    fun `SetExcludedScanlators persists and reflects the new set in state`() = runTest {
        viewModel.init(1L, false)
        advanceUntilIdle()

        viewModel.onEvent(MangaScreenEvent.SetExcludedScanlators(setOf("Official", "Fan")))
        advanceUntilIdle()

        coVerify { mangaInfoInteractor.setExcludedScanlators(1L, setOf("Official", "Fan")) }
        val state = viewModel.state.value as MangaViewModel.State.Success
        assertEquals(setOf("Official", "Fan"), state.excludedScanlators)
    }

    @Test
    fun `EditTitle writes the new title and mirrors it to Jellyfin`() = runTest {
        viewModel.init(1L, false)
        advanceUntilIdle()

        viewModel.onEvent(MangaScreenEvent.EditTitle("New Title"))
        advanceUntilIdle()

        coVerify { mangaInfoInteractor.updateManga(MangaUpdate(id = 1L, title = "New Title")) }
        coVerify { mangaInfoInteractor.pushMetadataToJellyfinIfLinked(testManga) }
    }

    @Test
    fun `RefreshFromAuthority and UnlinkAuthority delegate to mangaInfoInteractor`() = runTest {
        viewModel.init(1L, false)
        advanceUntilIdle()

        viewModel.onEvent(MangaScreenEvent.RefreshFromAuthority)
        viewModel.onEvent(MangaScreenEvent.UnlinkAuthority)
        advanceUntilIdle()

        coVerify { mangaInfoInteractor.refreshFromAuthority(testManga) }
        coVerify { mangaInfoInteractor.unlinkAuthority(testManga) }
    }

    @Test
    fun `ChapterSwipe ToggleRead marks the chapter read`() = runTest {
        viewModel.init(1L, false)
        advanceUntilIdle()

        val item = (viewModel.state.value as MangaViewModel.State.Success)
            .chapterListItems.filterIsInstance<ChapterList.Item>()
            .first { it.chapter.id == 10L }
        viewModel.onEvent(
            MangaScreenEvent.ChapterSwipe(item, LibraryPreferences.ChapterSwipeAction.ToggleRead),
        )
        coVerify { mangaChapterInteractor.markChaptersRead(listOf(chapter1), true) }
    }
    fun `DeleteChapters delegates to the interactor with the resolved chapters`() = runTest {
        viewModel.init(1L, false)
        advanceUntilIdle()

        @Test
        fun `edit events map to the matching MangaUpdate`() = runTest {
            viewModel.init(1L, false)
            advanceUntilIdle()

            viewModel.onEvent(MangaScreenEvent.EditAuthor("Author"))
            viewModel.onEvent(MangaScreenEvent.EditStatus(2L))
            viewModel.onEvent(MangaScreenEvent.EditGenres(listOf("Action")))
            viewModel.onEvent(MangaScreenEvent.ToggleLockedField(4L))
            viewModel.onEvent(MangaScreenEvent.SetLockedFields(7L))
            viewModel.onEvent(MangaScreenEvent.SetMetadataSource(9L, "https://m"))
            advanceUntilIdle()

            coVerify { mangaInfoInteractor.updateManga(MangaUpdate(id = 1L, author = "Author")) }
            coVerify { mangaInfoInteractor.updateManga(MangaUpdate(id = 1L, status = 2L)) }
            coVerify { mangaInfoInteractor.updateManga(MangaUpdate(id = 1L, genre = listOf("Action"))) }
            coVerify { mangaInfoInteractor.updateManga(MangaUpdate(id = 1L, lockedFields = 4L)) }
            coVerify { mangaInfoInteractor.updateManga(MangaUpdate(id = 1L, lockedFields = 7L)) }
            coVerify {
                mangaInfoInteractor.updateManga(
                    MangaUpdate(id = 1L, metadataSource = 9L, metadataUrl = "https://m"),
                )
            }
        }
        viewModel.onEvent(MangaScreenEvent.DeleteChapters(listOf(chapter1.toUiItem())))
        verify { mangaChapterInteractor.deleteChapters(listOf(chapter1), testManga, testSource) }
    }
}
