package ephyra.feature.library

import app.cash.turbine.test
import ephyra.core.common.preference.Preference
import ephyra.core.common.preference.TriState
import ephyra.core.download.DownloadCache
import ephyra.domain.base.BasePreferences
import ephyra.domain.category.interactor.GetCategories
import ephyra.domain.category.interactor.SetMangaCategories
import ephyra.domain.category.model.Category
import ephyra.domain.chapter.interactor.EvictChapterCacheForManga
import ephyra.domain.chapter.interactor.SetReadStatus
import ephyra.domain.chapter.repository.ChapterRepository
import ephyra.domain.download.service.DownloadManager
import ephyra.domain.history.interactor.GetNextChapters
import ephyra.domain.library.model.LibraryManga
import ephyra.domain.library.model.LibrarySort
import ephyra.domain.library.model.sort
import ephyra.domain.library.service.LibraryPreferences
import ephyra.domain.library.service.LibraryUpdateScheduler
import ephyra.domain.manga.interactor.GetLibraryManga
import ephyra.domain.manga.interactor.UpdateManga
import ephyra.domain.manga.model.Manga
import ephyra.domain.manga.model.MangaUpdate
import ephyra.domain.manga.service.CoverCache
import ephyra.domain.source.service.SourceManager
import ephyra.domain.track.interactor.GetTracksPerManga
import ephyra.domain.track.service.TrackerManager
import ephyra.feature.library.presentation.components.LibraryFilterType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {

    private val getLibraryManga: GetLibraryManga = mockk(relaxed = true)
    private val getCategories: GetCategories = mockk(relaxed = true)
    private val getTracksPerManga: GetTracksPerManga = mockk(relaxed = true)
    private val getNextChapters: GetNextChapters = mockk(relaxed = true)
    private val chapterRepository: ChapterRepository = mockk(relaxed = true)
    private val setReadStatus: SetReadStatus = mockk(relaxed = true)
    private val updateManga: UpdateManga = mockk(relaxed = true)
    private val evictChapterCacheForManga: EvictChapterCacheForManga = mockk(relaxed = true)
    private val setMangaCategories: SetMangaCategories = mockk(relaxed = true)
    private val preferences: BasePreferences = mockk(relaxed = true)
    private val libraryPreferences: LibraryPreferences = mockk(relaxed = true)
    private val coverCache: CoverCache = mockk(relaxed = true)
    private val sourceManager: SourceManager = mockk(relaxed = true)
    private val downloadManager: DownloadManager = mockk(relaxed = true)
    private val downloadCache: DownloadCache = mockk(relaxed = true)
    private val trackerManager: TrackerManager = mockk(relaxed = true)
    private val libraryUpdateScheduler: LibraryUpdateScheduler = mockk(relaxed = true)

    private val unreadPref: Preference<TriState> = mockk(relaxed = true)
    private val downloadedPref: Preference<TriState> = mockk(relaxed = true)
    private val startedPref: Preference<TriState> = mockk(relaxed = true)
    private val bookmarkedPref: Preference<TriState> = mockk(relaxed = true)
    private val completedPref: Preference<TriState> = mockk(relaxed = true)
    private val sourceHealthPref: Preference<TriState> = mockk(relaxed = true)

    private val testDispatcher = UnconfinedTestDispatcher()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(testDispatcher)

        // Mock default flows required by LibraryViewModel.init
        coEvery { libraryPreferences.lastUsedCategory().get() } returns 0
        every { getCategories.subscribe() } returns flowOf(emptyList())
        every { getLibraryManga.subscribe() } returns flowOf(emptyList())
        every { getTracksPerManga.subscribe() } returns flowOf(emptyMap())
        every { trackerManager.loggedInTrackersFlow() } returns flowOf(emptyList())
        every { downloadCache.changes } returns
            kotlinx.coroutines.flow.MutableSharedFlow<Unit>(replay = 1).apply { tryEmit(Unit) }

        // Badge & restriction preferences
        every { libraryPreferences.downloadBadge().changes() } returns flowOf(false)
        every { libraryPreferences.unreadBadge().changes() } returns flowOf(false)
        every { libraryPreferences.localBadge().changes() } returns flowOf(false)
        every { libraryPreferences.languageBadge().changes() } returns flowOf(false)
        every { libraryPreferences.autoUpdateMangaRestrictions().changes() } returns flowOf(emptySet())
        every { preferences.downloadedOnly().changes() } returns flowOf(false)

        // Filter preferences
        every { libraryPreferences.filterDownloaded() } returns downloadedPref
        every { libraryPreferences.filterUnread() } returns unreadPref
        every { libraryPreferences.filterStarted() } returns startedPref
        every { libraryPreferences.filterBookmarked() } returns bookmarkedPref
        every { libraryPreferences.filterCompleted() } returns completedPref
        every { libraryPreferences.filterIntervalCustom().changes() } returns flowOf(TriState.DISABLED)
        every { libraryPreferences.filterSourceHealthDead() } returns sourceHealthPref
        every { libraryPreferences.filterContentTypeManga().changes() } returns flowOf(TriState.DISABLED)

        every { downloadedPref.changes() } returns flowOf(TriState.DISABLED)
        every { unreadPref.changes() } returns flowOf(TriState.DISABLED)
        every { startedPref.changes() } returns flowOf(TriState.DISABLED)
        every { bookmarkedPref.changes() } returns flowOf(TriState.DISABLED)
        every { completedPref.changes() } returns flowOf(TriState.DISABLED)
        every { sourceHealthPref.changes() } returns flowOf(TriState.DISABLED)

        coEvery { downloadedPref.get() } returns TriState.DISABLED
        coEvery { unreadPref.get() } returns TriState.DISABLED
        coEvery { startedPref.get() } returns TriState.DISABLED
        coEvery { bookmarkedPref.get() } returns TriState.DISABLED
        coEvery { completedPref.get() } returns TriState.DISABLED
        coEvery { sourceHealthPref.get() } returns TriState.DISABLED

        // Display mode preferences
        every { libraryPreferences.categoryTabs().changes() } returns flowOf(false)
        every { libraryPreferences.categoryNumberOfItems().changes() } returns flowOf(false)
        every { libraryPreferences.showContinueReadingButton().changes() } returns flowOf(false)

        // Sort preferences. `libraryPreferences` is relaxed, so these need explicit flows for the
        // combine to emit at all; the sort assertions below replace them with mutable ones.
        every { libraryPreferences.sortingMode().changes() } returns flowOf(LibrarySort.default)
        every { libraryPreferences.randomSortSeed().changes() } returns flowOf(0)
        every { libraryPreferences.categorizedDisplaySettings().changes() } returns flowOf(false)
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(
        snapshotCache: LibrarySnapshotCache = LibrarySnapshotCache(),
    ): LibraryViewModel {
        return LibraryViewModel(
            getLibraryManga = getLibraryManga,
            getCategories = getCategories,
            getTracksPerManga = getTracksPerManga,
            getNextChapters = getNextChapters,
            chapterRepository = chapterRepository,
            setReadStatus = setReadStatus,
            updateManga = updateManga,
            evictChapterCacheForManga = evictChapterCacheForManga,
            setMangaCategories = setMangaCategories,
            preferences = preferences,
            libraryPreferences = libraryPreferences,
            coverCache = coverCache,
            sourceManager = sourceManager,
            downloadManager = downloadManager,
            downloadCache = downloadCache,
            trackerManager = trackerManager,
            ioDispatcher = testDispatcher,
            libraryUpdateScheduler = libraryUpdateScheduler,
            snapshotCache = snapshotCache,
        )
    }

    @Test
    fun `ToggleFilter toggles TriState on matching preference`() = runTest {
        val viewModel = createViewModel()

        viewModel.onEvent(LibraryScreenEvent.ToggleFilter(LibraryFilterType.Unread))
        io.mockk.coVerify(timeout = 2000) { unreadPref.set(TriState.ENABLED_IS) }

        viewModel.onEvent(LibraryScreenEvent.ToggleFilter(LibraryFilterType.Downloaded))
        io.mockk.coVerify(timeout = 2000) { downloadedPref.set(TriState.ENABLED_IS) }

        viewModel.onEvent(LibraryScreenEvent.ToggleFilter(LibraryFilterType.SourceHealthDead))
        io.mockk.coVerify(timeout = 2000) { sourceHealthPref.set(TriState.ENABLED_IS) }
    }

    @Test
    fun `EnableHealthFilter sets source health dead filter to ENABLED_IS`() = runTest {
        val viewModel = createViewModel()

        viewModel.onEvent(LibraryScreenEvent.EnableHealthFilter)
        io.mockk.coVerify(timeout = 2000) { sourceHealthPref.set(TriState.ENABLED_IS) }
    }

    @Test
    fun `Search event updates searchQuery in state`() = runTest {
        val viewModel = createViewModel()

        viewModel.state.test {
            val initial = awaitItem()
            assertNull(initial.searchQuery)

            viewModel.onEvent(LibraryScreenEvent.Search("Berserk"))
            val updated = awaitItem()
            assertEquals("Berserk", updated.searchQuery)
        }
    }

    /**
     * The first paint must not wait on the search debounce.
     *
     * `debounce` delays the *first* element as well as later ones, so with a fixed timeout the
     * initial null query held the `combine` — and therefore `isLoading` — for the full debounce
     * window on every ViewModel construction, including every return to the library tab.
     *
     * Asserted on virtual time rather than wall clock: with `UnconfinedTestDispatcher` a
     * fixed 300ms debounce would never emit unless the test advanced the scheduler, so a state
     * that is already loaded without advancing time proves the initial query passed through
     * immediately.
     */
    @Test
    fun `the initial state is loaded without waiting out the search debounce`() = runTest {
        val viewModel = createViewModel()

        val state = viewModel.state.value

        assertTrue(
            state.isLoading.not(),
            "first paint must not be gated on the search debounce",
        )
        assertTrue(state.libraryData.isInitialized)
    }

    /**
     * A recreated ViewModel paints the previous snapshot instead of a spinner.
     *
     * The tab clears the back stack on every switch, so this ViewModel is destroyed and rebuilt each
     * time the user returns. Without a snapshot the rebuild starts at `isLoading = true` and shows
     * the spinner over a list the user was just looking at - the reported "spinny wheel on swipe
     * back". The snapshot must therefore be readable *before* the query resolves, which is why the
     * assertion is on the state as constructed rather than after advancing the scheduler.
     */
    @Test
    fun `a recreated ViewModel paints the cached snapshot immediately`() = runTest {
        val cache = LibrarySnapshotCache()

        val first = createViewModel(cache)
        val loaded = first.state.value.libraryData
        assertTrue(loaded.isInitialized, "the fixture should produce an initialized library")

        val second = createViewModel(cache)
        val state = second.state.value

        assertTrue(
            state.isLoading.not(),
            "a ViewModel built with a cached snapshot must not open on a spinner",
        )
        assertTrue(
            state.libraryData.isInitialized,
            "the cached snapshot must be painted before the query resolves",
        )
        assertEquals(
            loaded.favorites.map { it.id }.toSet(),
            state.libraryData.favorites.map { it.id }.toSet(),
            "the painted snapshot must be the previous library, not an empty placeholder",
        )
    }

    /** An uninitialized emission must not poison the cache for the next ViewModel. */
    @Test
    fun `the cache ignores an uninitialized snapshot`() = runTest {
        val cache = LibrarySnapshotCache()

        cache.store(LibraryViewModel.LibraryData())
        assertNull(cache.current, "an uninitialized LibraryData must not be stored")
    }

    @Test
    fun `Dialog events open and close settings dialog in state`() = runTest {
        val viewModel = createViewModel()

        viewModel.state.test {
            val initial = awaitItem()
            assertNull(initial.dialog)

            viewModel.onEvent(LibraryScreenEvent.ShowSettingsDialog)
            val dialogState = awaitItem()
            assertEquals(LibraryViewModel.Dialog.SettingsSheet, dialogState.dialog)

            viewModel.onEvent(LibraryScreenEvent.CloseDialog)
            val closedState = awaitItem()
            assertNull(closedState.dialog)
        }
    }

    @Test
    fun `Uncategorized manga with category 0 is grouped into system category`() = runTest {
        val testManga: Manga = mockk(relaxed = true) {
            every { id } returns 42L
            every { source } returns 100L
            every { favorite } returns true
        }
        val libraryManga = LibraryManga(
            manga = testManga,
            categories = listOf(0L),
            totalChapters = 10,
            readCount = 0,
            bookmarkCount = 0,
            latestUpload = 0,
            chapterFetchedAt = 0,
            lastRead = 0,
        )
        every { getLibraryManga.subscribe() } returns flowOf(listOf(libraryManga))
        every { getCategories.subscribe() } returns flowOf(emptyList())

        val viewModel = createViewModel()

        viewModel.state.test {
            var current = awaitItem()
            while (!current.libraryData.isInitialized || current.displayedCategories.isEmpty()) {
                current = awaitItem()
            }

            assertTrue(current.libraryData.showSystemCategory)
            assertEquals(1, current.displayedCategories.size)
            assertEquals(Category.UNCATEGORIZED_ID, current.displayedCategories.first().id)
            val itemsInSystemCategory = current.getItemsForCategory(current.displayedCategories.first())
            assertEquals(1, itemsInSystemCategory.size)
            assertEquals(42L, itemsInSystemCategory.first().id)
        }
    }

    /**
     * Regression test for "sort does not work on the library screen".
     *
     * The re-sort pipeline is keyed on `LibraryData` equality. The sort was previously read straight
     * from the preference inside `applySort`, so it lived outside the flow: `distinctUntilChanged()`
     * saw an unchanged `LibraryData` and discarded the emission, and the grid kept the old order
     * until the library contents happened to change. This drives the sort through the state flow and
     * asserts the visible order actually moves.
     */
    @Test
    fun `changing the sort mode reorders the library`() = runTest(testDispatcher) {
        val dateAddedDescending = LibrarySort(LibrarySort.Type.DateAdded, LibrarySort.Direction.Descending)
        val sortFlow = MutableStateFlow(dateAddedDescending)
        every { libraryPreferences.sortingMode().changes() } returns sortFlow

        // "Bravo" was added most recently, "Alpha" least recently.
        val bravo = libraryManga(id = 1L, title = "Bravo", dateAdded = 200L)
        val alpha = libraryManga(id = 2L, title = "Alpha", dateAdded = 100L)
        every { getLibraryManga.subscribe() } returns flowOf(listOf(alpha, bravo))
        every { getCategories.subscribe() } returns flowOf(emptyList())

        val viewModel = createViewModel()

        viewModel.state.test {
            // Descending by date added puts the newest first.
            awaitStateWithIds(listOf(1L, 2L), sort = dateAddedDescending)

            // Now sort by title ascending: "Alpha" must move ahead of "Bravo".
            val alphabeticalAscending = LibrarySort(
                LibrarySort.Type.Alphabetical,
                LibrarySort.Direction.Ascending,
            )
            sortFlow.value = alphabeticalAscending

            awaitStateWithIds(listOf(2L, 1L), sort = alphabeticalAscending)
        }
    }

    /**
     * Re-tapping Random writes a new seed. That seed was read outside the flow, so the shuffle never
     * reached the grid and the control appeared dead.
     *
     * The grid order is deterministic -- `applySort` shuffles the grouped ids with
     * `Random(randomSortSeed)` -- so this computes the exact order for each seed instead of sampling
     * emissions. The previous form accepted the *first* emission tagged with the new seed, which can
     * still carry the previous `groupedFavorites` (two independent writers update the state, see
     * [awaitStateWithIds]); when that stale emission was the one observed for every candidate seed the
     * test failed even though the shuffle worked (2026-11-06 CI run). Awaiting the computed order also
     * drains past the stale emission, so the wait is an assertion, not a race.
     */
    @Test
    fun `a new random seed reshuffles the library`() = runTest(testDispatcher) {
        val seedFlow = MutableStateFlow(0)
        every {
            libraryPreferences.sortingMode().changes()
        } returns flowOf(LibrarySort(LibrarySort.Type.Random, LibrarySort.Direction.Ascending))
        every { libraryPreferences.randomSortSeed().changes() } returns seedFlow

        val items = (1L..6L).map { libraryManga(id = it, title = "Title $it", dateAdded = it) }
        every { getLibraryManga.subscribe() } returns flowOf(items)
        every { getCategories.subscribe() } returns flowOf(emptyList())

        // `applySort` groups the ids in favorites order, then shuffles with Random(seed).
        fun orderFor(seed: Int): List<Long> = listOf(1L, 2L, 3L, 4L, 5L, 6L).shuffled(Random(seed))

        // Pick a seed whose order provably differs from seed 0's, so the assertion cannot pass on a
        // stale emission alone.
        val before = orderFor(0)
        val newSeed = (1..10).first { orderFor(it) != before }

        val viewModel = createViewModel()

        viewModel.state.test {
            awaitStateWithIds(before, seed = 0)

            seedFlow.value = newSeed
            awaitStateWithIds(orderFor(newSeed), seed = newSeed)
        }
    }

    /**
     * Drains state emissions until the grid publishes [expected] in display order, returning that
     * emission.
     *
     * `groupedFavorites` and `libraryData` are written by two independent `collectLatest` writers, so an
     * emission can carry a freshly-replaced `libraryData` beside a `groupedFavorites` still holding the
     * previous ordering. The first matching emission therefore proves nothing; this waits for the
     * ordering itself, and fails with what it actually saw if it never arrives.
     *
     * Waiting for a *value* rather than a count is what makes this an assertion rather than a sleep:
     * with the sort read outside the flow the grid never re-orders, and this exhausts and throws.
     *
     * Returns the [LibraryViewModel.State] rather than just the ids so callers can assert on the same
     * emission instead of asking Turbine for a value that has already been consumed.
     */
    private suspend fun app.cash.turbine.ReceiveTurbine<LibraryViewModel.State>.awaitStateWithIds(
        expected: List<Long>,
        sort: LibrarySort? = null,
        seed: Int? = null,
    ): LibraryViewModel.State {
        var last: List<Long> = emptyList()
        repeat(200) {
            val state = awaitItem()
            if (sort != null && state.libraryData.sortPreferences.sortMode != sort) return@repeat
            if (seed != null && state.libraryData.sortPreferences.randomSortSeed != seed) return@repeat
            val category = state.displayedCategories.firstOrNull() ?: return@repeat
            last = state.getItemsForCategory(category).map { it.id }
            if (last == expected) return state
        }
        error("expected the library in order $expected but the last observed order was $last")
    }

    private fun LibraryViewModel.State.displayedIds(): List<Long> =
        displayedCategories.firstOrNull()?.let { getItemsForCategory(it).map { item -> item.id } }
            ?: emptyList()

    /**
     * The sort dialog must highlight the sort that produced the order on screen.
     *
     * It used to derive the highlighted option from `category.sort`. The Default tab is synthesized
     * with flags 0, so that always read "Alphabetical, descending" no matter what the user picked --
     * the grid would have re-ordered while the dialog insisted it had not.
     */
    @Test
    fun `the Default tab reports the stored sort rather than its zero flags`() = runTest(testDispatcher) {
        val chosen = LibrarySort(LibrarySort.Type.DateAdded, LibrarySort.Direction.Ascending)
        every { libraryPreferences.sortingMode().changes() } returns MutableStateFlow(chosen)

        val items = listOf(
            libraryManga(id = 1L, title = "Bravo", dateAdded = 200L),
            libraryManga(id = 2L, title = "Alpha", dateAdded = 100L),
        )
        every { getLibraryManga.subscribe() } returns flowOf(items)
        every { getCategories.subscribe() } returns flowOf(emptyList())

        val viewModel = createViewModel()

        viewModel.state.test {
            // DateAdded ascending puts the older entry first: Bravo was added at 200, Alpha at 100.
            val current = awaitStateWithIds(listOf(2L, 1L), sort = chosen)

            val defaultTab = current.displayedCategories.first()
            assertTrue(defaultTab.isSystemCategory, "expected the Default tab, got ${defaultTab.name}")

            // The dialog resolves through `sortFor`, so it agrees with the rendered order...
            assertEquals(chosen, current.sortFor(defaultTab))
            // ...whereas decoding the tab's flags still yields Alphabetical/Descending -- the stale
            // value the dialog used to highlight, because the Default tab is always built with
            // flags 0. Asserting it explicitly pins the exact regression rather than just "not equal".
            assertEquals(
                LibrarySort(LibrarySort.Type.Alphabetical, LibrarySort.Direction.Descending),
                defaultTab.sort,
            )
        }
    }

    private fun libraryManga(id: Long, title: String, dateAdded: Long): LibraryManga {
        val manga: Manga = mockk(relaxed = true) {
            every { this@mockk.id } returns id
            every { source } returns 100L
            every { favorite } returns true
            every { this@mockk.title } returns title
            every { this@mockk.dateAdded } returns dateAdded
        }
        return LibraryManga(
            manga = manga,
            categories = listOf(0L),
            totalChapters = 10,
            readCount = 0,
            bookmarkCount = 0,
            latestUpload = 0,
            chapterFetchedAt = 0,
            lastRead = 0,
        )
    }

    // ── Selection ────────────────────────────────────────────────────────────
    // The selection set drives the contextual action bar, so a wrong membership rule
    // shows up as "it selected the wrong things".

    private fun loadedViewModel(vararg items: LibraryManga): LibraryViewModel {
        every { getLibraryManga.subscribe() } returns flowOf(items.toList())
        return createViewModel()
    }

    private suspend fun awaitInitialized(viewModel: LibraryViewModel) {
        viewModel.state.test {
            var current = awaitItem()
            while (!current.libraryData.isInitialized || current.displayedCategories.isEmpty()) {
                current = awaitItem()
            }
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun category() = Category.createSystemCategory()

    private fun item(manga: LibraryManga) = LibraryItem(
        id = manga.id,
        title = manga.manga.title,
        subtitle = manga.manga.author,
        coverUrl = manga.manga.thumbnailUrl,
        isFavorite = manga.manga.favorite,
        genres = manga.manga.genre,
        canonicalId = manga.manga.canonicalId,
        coverLastModified = manga.manga.coverLastModified,
        sourceStatus = manga.manga.sourceStatus,
        source = manga.manga.source,
        author = manga.manga.author,
        artist = manga.manga.artist,
        description = manga.manga.description,
        status = manga.manga.status,
        fetchInterval = manga.manga.fetchInterval,
        contentType = manga.manga.contentType,
        categories = manga.categories,
        lastRead = manga.lastRead,
        lastUpdate = manga.manga.lastUpdate,
        totalChapters = manga.totalChapters,
        latestUpload = manga.latestUpload,
        chapterFetchedAt = manga.chapterFetchedAt,
        dateAdded = manga.manga.dateAdded,
        hasStarted = manga.hasStarted,
        hasBookmarks = manga.hasBookmarks,
    )

    /** Toggling the same manga twice must leave it unselected, not selected twice. */
    @Test
    fun `toggleSelection is its own inverse`() = runTest(testDispatcher) {
        val manga = libraryManga(id = 1L, title = "A", dateAdded = 0)
        val viewModel = loadedViewModel(manga)
        awaitInitialized(viewModel)

        viewModel.onEvent(LibraryScreenEvent.ToggleSelection(category(), item(manga)))
        assertTrue(
            viewModel.state.value.selectedManga.any { it.id == 1L },
            "the first toggle must select",
        )

        viewModel.onEvent(LibraryScreenEvent.ToggleSelection(category(), item(manga)))
        assertTrue(
            viewModel.state.value.selectedManga.none { it.id == 1L },
            "the second toggle must deselect, not toggle a duplicate in",
        )
    }

    /**
     * Range selection must fill the span *in list order*, not selection order.
     *
     * Selecting page 5 then page 2 has to select 2..5. Using tap order would select only
     * the two endpoints and leave the middle unselected, which is the whole point of a
     * range gesture.
     */
    @Test
    fun `range selection fills between the anchors regardless of tap order`() = runTest(testDispatcher) {
        val items = (1L..5L).map { libraryManga(id = it, title = "M$it", dateAdded = it) }
        val viewModel = loadedViewModel(*items.toTypedArray())
        awaitInitialized(viewModel)

        viewModel.onEvent(LibraryScreenEvent.ToggleSelection(category(), item(items[4])))
        viewModel.onEvent(LibraryScreenEvent.ToggleRangeSelection(category(), item(items[1])))

        assertEquals(
            setOf(2L, 3L, 4L, 5L),
            viewModel.state.value.selectedManga.map { it.id }.toSet(),
            "range must cover both anchors and everything between, in list order",
        )
    }

    /** Select All must select the visible category and nothing outside it. */
    @Test
    fun `select all covers the active category`() = runTest(testDispatcher) {
        val items = (1L..3L).map { libraryManga(id = it, title = "M$it", dateAdded = it) }
        val viewModel = loadedViewModel(*items.toTypedArray())
        awaitInitialized(viewModel)

        viewModel.onEvent(LibraryScreenEvent.SelectAll)

        assertEquals(setOf(1L, 2L, 3L), viewModel.state.value.selectedManga.map { it.id }.toSet())
    }

    /** Inverting an empty selection selects everything; inverting a full one empties it. */
    @Test
    fun `invert selection is a true complement`() = runTest(testDispatcher) {
        val items = (1L..4L).map { libraryManga(id = it, title = "M$it", dateAdded = it) }
        val viewModel = loadedViewModel(*items.toTypedArray())
        awaitInitialized(viewModel)

        viewModel.onEvent(LibraryScreenEvent.InvertSelection)
        assertEquals(setOf(1L, 2L, 3L, 4L), viewModel.state.value.selectedManga.map { it.id }.toSet())

        viewModel.onEvent(LibraryScreenEvent.InvertSelection)
        assertTrue(
            viewModel.state.value.selectedManga.isEmpty(),
            "inverting a full selection must empty it",
        )
    }

    /** Clearing selection must not touch the library itself. */
    @Test
    fun `clear selection empties the set and leaves the library intact`() = runTest(testDispatcher) {
        val items = (1L..2L).map { libraryManga(id = it, title = "M$it", dateAdded = it) }
        val viewModel = loadedViewModel(*items.toTypedArray())
        awaitInitialized(viewModel)

        viewModel.onEvent(LibraryScreenEvent.ToggleSelection(category(), item(items[0])))
        viewModel.onEvent(LibraryScreenEvent.ClearSelection)

        assertTrue(viewModel.state.value.selectedManga.isEmpty())
        assertEquals(
            2,
            viewModel.state.value.libraryData.favorites.size,
            "clearing a selection must not remove anything from the library",
        )
    }

    /**
     * Removing from the library must mark the manga unfavourite *and* evict its chapter cache.
     *
     * Both halves matter: leaving the cover bytes behind is the leak, and leaving the manga
     * a favourite means it reappears on the next query.
     */
    @Test
    fun `removing from the library unfavourites and evicts chapter bytes`() = runTest(testDispatcher) {
        val items = (1L..2L).map { libraryManga(id = it, title = "M$it", dateAdded = it) }
        val viewModel = loadedViewModel(*items.toTypedArray())
        awaitInitialized(viewModel)

        viewModel.onEvent(
            LibraryScreenEvent.RemoveMangas(
                mangas = items.map { it.manga },
                deleteFromLibrary = true,
                deleteChapters = false,
            ),
        )
        testDispatcher.scheduler.advanceUntilIdle()

        coVerify(exactly = 1) { updateManga.awaitAll(mangaUpdates = any()) }
        coVerify(exactly = 2) { evictChapterCacheForManga.evict(any()) }
    }

    /** Deleting chapters must NOT unfavourite the manga — the two flags are independent. */
    @Test
    fun `deleting chapters alone keeps the manga in the library`() = runTest(testDispatcher) {
        val items = listOf(libraryManga(id = 1L, title = "M1", dateAdded = 1))
        val viewModel = loadedViewModel(*items.toTypedArray())
        awaitInitialized(viewModel)

        viewModel.onEvent(
            LibraryScreenEvent.RemoveMangas(
                mangas = items.map { it.manga },
                deleteFromLibrary = false,
                deleteChapters = true,
            ),
        )
        testDispatcher.scheduler.advanceUntilIdle()

        coVerify(exactly = 0) { updateManga.awaitAll(mangaUpdates = any()) }
    }
}
