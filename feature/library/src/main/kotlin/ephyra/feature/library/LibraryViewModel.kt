package ephyra.feature.library

import androidx.compose.runtime.Immutable
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastFilter
import androidx.compose.ui.util.fastMap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import ephyra.core.common.di.IoDispatcher
import ephyra.core.common.preference.CheckboxState
import ephyra.core.common.preference.TriState
import ephyra.core.common.util.lang.compareToWithCollator
import ephyra.core.download.DownloadCache
import ephyra.core.download.util.getNextUnread
import ephyra.domain.base.BasePreferences
import ephyra.domain.category.interactor.GetCategories
import ephyra.domain.category.interactor.SetMangaCategories
import ephyra.domain.category.model.Category
import ephyra.domain.chapter.interactor.SetReadStatus
import ephyra.domain.chapter.model.Chapter
import ephyra.domain.chapter.repository.ChapterRepository
import ephyra.domain.content.model.ContentType
import ephyra.domain.download.service.DownloadManager
import ephyra.domain.history.interactor.GetNextChapters
import ephyra.domain.library.model.LibraryDisplayMode
import ephyra.domain.library.model.LibraryManga
import ephyra.domain.library.model.LibrarySort
import ephyra.domain.library.model.sort
import ephyra.domain.library.service.LibraryPreferences
import ephyra.domain.library.service.LibraryUpdateScheduler
import ephyra.domain.manga.interactor.GetLibraryManga
import ephyra.domain.manga.interactor.UpdateManga
import ephyra.domain.manga.model.Manga
import ephyra.domain.manga.model.MangaStatus
import ephyra.domain.manga.model.MangaUpdate
import ephyra.domain.manga.model.SourceStatus
import ephyra.domain.manga.model.applyFilter
import ephyra.domain.manga.service.CoverCache
import ephyra.domain.source.service.SourceManager
import ephyra.domain.track.interactor.GetTracksPerManga
import ephyra.domain.track.model.Track
import ephyra.domain.track.service.TrackerManager
import ephyra.feature.library.presentation.components.LibraryFilterType
import ephyra.feature.library.presentation.components.LibraryToolbarTitle
import ephyra.presentation.core.components.SEARCH_DEBOUNCE_MILLIS
import ephyra.presentation.core.udf.BaseUdfViewModel
import ephyra.presentation.core.util.PreferenceMutableState
import ephyra.presentation.core.util.asState
import ephyra.presentation.core.util.manga.DownloadAction
import ephyra.presentation.core.util.manga.removeCovers
import ephyra.presentation.core.util.system.getNameForMangaInfo
import ephyra.presentation.core.util.system.lang
import ephyra.presentation.core.util.system.legacyId
import ephyra.source.local.LocalSource
import ephyra.source.local.isLocal
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.collections.immutable.toPersistentSet
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import kotlin.random.Random

private inline fun <T> PersistentSet<T>.mutate(action: (MutableSet<T>) -> Unit): PersistentSet<T> {
    val builder = this.builder()
    action(builder)
    return builder.build()
}

/**
 * The library screen's state.
 *
 * **On the spinner at first paint.** `isLoading` clears when the five‑way `combine` in [init]
 * emits, and `combine` emits nothing until every source has produced a value. The sources were
 * each checked for first‑emission cost, because a slow one here is a spinner on every return to
 * the tab:
 *
 *  - `getCategories.subscribe()` — Room flow, emits on the first query.
 *  - `getFavoritesFlow()` — `SELECT * FROM libraryView`. The view joins `mangas`, `chapters`,
 *    `excluded_scanlators`, `history` and `mangas_categories`, so Room invalidates it on a write to
 *    **any** of those — including every history upsert during reading. That is a real cost the
 *    combine's shape cannot remove, and it is the reason a snapshot is cached below.
 *  - the tracks/sort preferences — DataStore flows.
 *  - the search query — the one source that *did* add fixed latency; it no longer does.
 *
 * The tab is not slow because the combine is malformed, and it is not slow because a source is
 * slow. It is slow because the back stack is cleared on every tab switch, so this ViewModel is
 * destroyed and rebuilt each time and must query before it can paint. [snapshotCache] makes that
 * rebuild non‑blank: see [LibrarySnapshotCache].
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val getLibraryManga: GetLibraryManga,
    private val getCategories: GetCategories,
    private val getTracksPerManga: GetTracksPerManga,
    private val getNextChapters: GetNextChapters,
    private val chapterRepository: ChapterRepository,
    private val setReadStatus: SetReadStatus,
    private val updateManga: UpdateManga,
    private val evictChapterCacheForManga: ephyra.domain.chapter.interactor.EvictChapterCacheForManga,
    private val setMangaCategories: SetMangaCategories,
    private val preferences: BasePreferences,
    private val libraryPreferences: LibraryPreferences,
    private val coverCache: CoverCache,
    private val sourceManager: SourceManager,
    private val downloadManager: DownloadManager,
    private val downloadCache: DownloadCache,
    private val trackerManager: TrackerManager,
    private val libraryUpdateScheduler: LibraryUpdateScheduler,
    // Injectable so a test can drive this on its own scheduler. `launchIO`/`withIOContext` are
    // `Dispatchers.IO`, a real thread pool that `Dispatchers.setMain` and `advanceUntilIdle()`
    // cannot reach, so a test could only race it or sleep. Production is unchanged:
    // `@IoDispatcher` binds `Dispatchers.IO`. See `InjectableViewModelDispatcherTest`.
    @IoDispatcher
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /**
     * Where the last snapshot is kept between ViewModel instances.
     *
     * Not defaulted: Hilt provides the `@Singleton` instance, and a default here would quietly
     * give each ViewModel its own cache, which is the one thing this must not do.
     */
    private val snapshotCache: LibrarySnapshotCache,
) : BaseUdfViewModel<LibraryViewModel.State, LibraryScreenEvent, LibraryScreenEffect>(State()) {

    override fun onEvent(event: LibraryScreenEvent) {
        when (event) {
            is LibraryScreenEvent.Search -> search(event.query)
            is LibraryScreenEvent.UpdateActiveCategoryIndex -> updateActiveCategoryIndex(event.index)
            is LibraryScreenEvent.ToggleSelection -> toggleSelection(event.category, event.item)
            is LibraryScreenEvent.ToggleRangeSelection -> toggleRangeSelection(event.category, event.item)
            is LibraryScreenEvent.SelectAll -> selectAll()
            is LibraryScreenEvent.InvertSelection -> invertSelection()
            is LibraryScreenEvent.ClearSelection -> clearSelection()
            is LibraryScreenEvent.PerformDownloadAction -> performDownloadAction(event.action)
            is LibraryScreenEvent.MarkReadSelection -> markReadSelection(event.read)
            is LibraryScreenEvent.RemoveMangas -> removeMangas(
                event.mangas.mapNotNull { state.value.libraryData.domainById[it.id] },
                event.deleteFromLibrary,
                event.deleteChapters,
            )
            is LibraryScreenEvent.SetMangaCategories -> setMangaCategories(
                event.mangaList.mapNotNull { state.value.libraryData.domainById[it.id] },
                event.addCategories,
                event.removeCategories,
            )
            is LibraryScreenEvent.ShowSettingsDialog -> showSettingsDialog()
            is LibraryScreenEvent.ToggleFilter -> toggleFilter(event.filterType)
            is LibraryScreenEvent.EnableHealthFilter -> enableHealthFilter()
            is LibraryScreenEvent.OpenChangeCategoryDialog -> openChangeCategoryDialog()
            is LibraryScreenEvent.OpenDeleteMangaDialog -> openDeleteMangaDialog()
            is LibraryScreenEvent.CloseDialog -> closeDialog()

            // Sealed UDF: previously public ViewModel methods → events
            is LibraryScreenEvent.RefreshLibrary -> refreshLibrary(event.category)
            is LibraryScreenEvent.GetRandomManga -> getRandomManga()
        }
    }

    init {
        // Paint the last snapshot before anything else, so a recreated ViewModel never opens on a
        // spinner for a list the user was just looking at. The combine below replaces it with a
        // fresh query; see LibrarySnapshotCache for why the ViewModel is recreated at all.
        val cached = snapshotCache.current
        if (cached != null) {
            updateState { it.copy(libraryData = cached, isLoading = false) }
        }

        // Read active category index asynchronously to avoid blocking the main thread.
        // The combine block below will re-emit with the correct index once loaded.
        viewModelScope.launch(ioDispatcher) {
            val index = libraryPreferences.lastUsedCategory().get()
            updateState {
                it.copy(
                    activeCategoryIndex = index,
                    // Only now is [activeCategoryIndex] the persisted value rather than the default.
                    // The pager uses this to decide when it may follow the index and when it may
                    // persist it: before this is true, page 0 is just the un-loaded default and
                    // echoing it back would overwrite the category the user last used.
                    isActiveCategoryIndexLoaded = true,
                )
            }
        }

        viewModelScope.launch(ioDispatcher) {
            combine(
                // Debounce only *typing*. `debounce` delays the first element too, so with a
                // fixed timeout the initial null query — the state on every construction,
                // including every return to this tab — sat for SEARCH_DEBOUNCE_MILLIS before
                // `combine` could emit and clear the loading spinner. Returning 0 for the null
                // query emits it immediately; only a real keystroke is worth waiting for.
                state
                    .map { it.searchQuery }
                    .distinctUntilChanged()
                    .debounce { query -> if (query == null) 0L else SEARCH_DEBOUNCE_MILLIS },
                getCategories.subscribe(),
                getFavoritesFlow(),
                combine(
                    combine(
                        getTracksPerManga.subscribe(),
                        getTrackingFiltersFlow(),
                        ::Pair,
                    ),
                    getLibrarySortPreferencesFlow(),
                ) { (tracksMap, trackingFilters), sortPreferences ->
                    LibraryInputs(tracksMap, trackingFilters, sortPreferences)
                },
                getLibraryItemPreferencesFlow(),
            ) { searchQuery, categories, favorites, inputs, itemPreferences ->
                val showSystemCategory = favorites.items.any { it.categories.contains(0) }
                val filteredFavorites = favorites.items
                    .applyFilters(inputs.tracksMap, inputs.trackingFilters, itemPreferences)
                    .let { if (searchQuery == null) it else it.filter { m -> m.matches(searchQuery) } }

                LibraryData(
                    isInitialized = true,
                    showSystemCategory = showSystemCategory,
                    categories = categories.toPersistentList(),
                    favorites = filteredFavorites.toPersistentList(),
                    domainById = favorites.domainById,
                    tracksMap = inputs.tracksMap.mapValues { it.value.toPersistentList() }.toPersistentMap(),
                    loggedInTrackerIds = inputs.trackingFilters.keys.toPersistentSet(),
                    sortPreferences = inputs.sortPreferences,
                )
            }
                .distinctUntilChanged()
                .collectLatest { libraryData ->
                    snapshotCache.store(libraryData)
                    updateState { state ->
                        state.copy(libraryData = libraryData)
                    }
                }
        }

        viewModelScope.launch(ioDispatcher) {
            state
                .dropWhile { !it.libraryData.isInitialized }
                .map { it.libraryData }
                .distinctUntilChanged()
                .map { data ->
                    data.favorites
                        .applyGrouping(data.categories, data.showSystemCategory)
                        .applySort(
                            data.favoritesById,
                            data.tracksMap,
                            data.loggedInTrackerIds,
                            data.sortPreferences,
                        )
                        .mapValues { it.value.toPersistentList() }
                        .toPersistentMap()
                }
                .collectLatest {
                    updateState { state ->
                        state.copy(
                            isLoading = false,
                            groupedFavorites = it,
                        )
                    }
                }
        }

        combine(
            libraryPreferences.categoryTabs().changes(),
            libraryPreferences.categoryNumberOfItems().changes(),
            libraryPreferences.showContinueReadingButton().changes(),
        ) { a, b, c -> arrayOf(a, b, c) }
            .onEach { (showCategoryTabs, showMangaCount, showMangaContinueButton) ->
                updateState { state ->
                    state.copy(
                        showCategoryTabs = showCategoryTabs,
                        showMangaCount = showMangaCount,
                        showMangaContinueButton = showMangaContinueButton,
                    )
                }
            }
            .launchIn(viewModelScope)

        combine(
            getLibraryItemPreferencesFlow(),
            getTrackingFiltersFlow(),
        ) { prefs, trackFilters ->
            val hasActive = prefs.filterDownloaded != TriState.DISABLED ||
                prefs.filterUnread != TriState.DISABLED ||
                prefs.filterStarted != TriState.DISABLED ||
                prefs.filterBookmarked != TriState.DISABLED ||
                prefs.filterCompleted != TriState.DISABLED ||
                prefs.filterIntervalCustom != TriState.DISABLED ||
                prefs.filterSourceHealthDead != TriState.DISABLED ||
                prefs.filterContentTypeManga != TriState.DISABLED ||
                trackFilters.values.any { it != TriState.DISABLED }
            hasActive to prefs
        }
            .distinctUntilChanged()
            .onEach { (hasActive, prefs) ->
                updateState { state ->
                    state.copy(
                        hasActiveFilters = hasActive,
                        filterDownloaded = prefs.filterDownloaded,
                        filterUnread = prefs.filterUnread,
                        filterStarted = prefs.filterStarted,
                        filterBookmarked = prefs.filterBookmarked,
                        filterCompleted = prefs.filterCompleted,
                        filterSourceHealthDead = prefs.filterSourceHealthDead,
                    )
                }
            }
            .launchIn(viewModelScope)
    }

    private fun List<LibraryItem>.applyFilters(
        trackMap: Map<Long, List<Track>>,
        trackingFilter: Map<Long, TriState>,
        preferences: ItemPreferences,
    ): List<LibraryItem> {
        val downloadedOnly = preferences.globalFilterDownloaded
        val skipOutsideReleasePeriod = preferences.skipOutsideReleasePeriod
        val filterDownloaded = if (downloadedOnly) TriState.ENABLED_IS else preferences.filterDownloaded
        val filterUnread = preferences.filterUnread
        val filterStarted = preferences.filterStarted
        val filterBookmarked = preferences.filterBookmarked
        val filterCompleted = preferences.filterCompleted
        val filterIntervalCustom = preferences.filterIntervalCustom
        val filterSourceHealthDead = preferences.filterSourceHealthDead
        val filterContentTypeManga = preferences.filterContentTypeManga

        val isNotLoggedInAnyTrack = trackingFilter.isEmpty()

        val excludedTracks = trackingFilter.mapNotNullTo(HashSet()) {
            if (it.value == TriState.ENABLED_NOT) it.key else null
        }
        val includedTracks = trackingFilter.mapNotNullTo(HashSet()) {
            if (it.value == TriState.ENABLED_IS) it.key else null
        }
        val trackFiltersIsIgnored = includedTracks.isEmpty() && excludedTracks.isEmpty()

        val filterFnDownloaded: (LibraryItem) -> Boolean = {
            applyFilter(filterDownloaded) {
                it.source == LocalSource.ID || it.downloadCount > 0
            }
        }

        val filterFnUnread: (LibraryItem) -> Boolean = {
            applyFilter(filterUnread) { it.unreadCount > 0 }
        }

        val filterFnStarted: (LibraryItem) -> Boolean = {
            applyFilter(filterStarted) { it.hasStarted }
        }

        val filterFnBookmarked: (LibraryItem) -> Boolean = {
            applyFilter(filterBookmarked) { it.hasBookmarks }
        }

        val filterFnCompleted: (LibraryItem) -> Boolean = {
            applyFilter(filterCompleted) {
                MangaStatus.fromValue(it.status) is MangaStatus.Completed
            }
        }

        val filterFnIntervalCustom: (LibraryItem) -> Boolean = {
            if (skipOutsideReleasePeriod) {
                applyFilter(filterIntervalCustom) { it.fetchInterval < 0 }
            } else {
                true
            }
        }

        val filterFnTracking: (LibraryItem) -> Boolean = tracking@{ item ->
            if (isNotLoggedInAnyTrack || trackFiltersIsIgnored) return@tracking true

            val mangaTracks = trackMap[item.id].orEmpty()

            val isExcluded = excludedTracks.isNotEmpty() && mangaTracks.fastAny { it.trackerId in excludedTracks }
            val isIncluded = includedTracks.isEmpty() || mangaTracks.fastAny { it.trackerId in includedTracks }

            !isExcluded && isIncluded
        }

        val filterFnSourceHealthUnhealthy: (LibraryItem) -> Boolean = {
            applyFilter(filterSourceHealthDead) {
                val status = SourceStatus.fromValue(it.sourceStatus)
                status == SourceStatus.DEAD || status == SourceStatus.DEGRADED
            }
        }

        val filterFnContentTypeManga: (LibraryItem) -> Boolean = {
            applyFilter(filterContentTypeManga) {
                it.contentType == ContentType.MANGA
            }
        }

        return fastFilter {
            filterFnDownloaded(it) &&
                filterFnUnread(it) &&
                filterFnStarted(it) &&
                filterFnBookmarked(it) &&
                filterFnCompleted(it) &&
                filterFnIntervalCustom(it) &&
                filterFnTracking(it) &&
                filterFnSourceHealthUnhealthy(it) &&
                filterFnContentTypeManga(it)
        }
    }

    private fun List<LibraryItem>.applyGrouping(
        categories: List<Category>,
        showSystemCategory: Boolean,
    ): Map<Category, List</* LibraryItem */ Long>> {
        val groupCache = mutableMapOf</* Category */ Long, MutableList</* LibraryItem */ Long>>()
        forEach { item ->
            item.categories.forEach { categoryId ->
                groupCache.getOrPut(categoryId) { mutableListOf() }.add(item.id)
            }
        }
        val targetCategories = if (showSystemCategory) {
            val systemCat = categories.find { it.isSystemCategory }
                ?: Category.createSystemCategory()
            listOf(systemCat) + categories.filterNot { it.isSystemCategory }
        } else {
            categories.filterNot { it.isSystemCategory }
        }
        return targetCategories.associateWith { groupCache[it.id] ?: emptyList() }
    }

    private fun Map<Category, List</* LibraryItem */ Long>>.applySort(
        favoritesById: Map<Long, LibraryItem>,
        trackMap: Map<Long, List<Track>>,
        loggedInTrackerIds: Set<Long>,
        sortPreferences: LibrarySortPreferences,
    ): Map<Category, List</* LibraryItem */ Long>> {
        val sortAlphabetically: (LibraryItem, LibraryItem) -> Int = { manga1, manga2 ->
            // No .lowercase() needed: collator is configured with Collator.PRIMARY strength,
            // which ignores case (case is tertiary strength per Java Collator spec).
            manga1.title.compareToWithCollator(manga2.title)
        }

        val defaultTrackerScoreSortValue = -1.0
        val trackerScores by lazy {
            val trackerMap = trackerManager.getAll(loggedInTrackerIds).associateBy { e -> e.id }
            trackMap.mapValues { entry ->
                when {
                    entry.value.isEmpty() -> null
                    else ->
                        entry.value
                            .mapNotNull { trackerMap[it.trackerId]?.get10PointScore(it) }
                            .average()
                }
            }
        }

        fun LibrarySort.comparator(): Comparator<LibraryItem> = Comparator { manga1, manga2 ->
            when (this.type) {
                LibrarySort.Type.Alphabetical -> {
                    sortAlphabetically(manga1, manga2)
                }

                LibrarySort.Type.LastRead -> {
                    manga1.lastRead.compareTo(manga2.lastRead)
                }

                LibrarySort.Type.LastUpdate -> {
                    manga1.lastUpdate.compareTo(manga2.lastUpdate)
                }

                LibrarySort.Type.UnreadCount -> when {
                    // Ensure unread content comes first
                    manga1.unreadCount == manga2.unreadCount -> 0
                    manga1.unreadCount == 0L -> if (this.isAscending) 1 else -1
                    manga2.unreadCount == 0L -> if (this.isAscending) -1 else 1
                    else -> manga1.unreadCount.compareTo(manga2.unreadCount)
                }

                LibrarySort.Type.TotalChapters -> {
                    manga1.totalChapters.compareTo(manga2.totalChapters)
                }

                LibrarySort.Type.LatestChapter -> {
                    manga1.latestUpload.compareTo(manga2.latestUpload)
                }

                LibrarySort.Type.ChapterFetchDate -> {
                    manga1.chapterFetchedAt.compareTo(manga2.chapterFetchedAt)
                }

                LibrarySort.Type.DateAdded -> {
                    manga1.dateAdded.compareTo(manga2.dateAdded)
                }

                LibrarySort.Type.TrackerMean -> {
                    val item1Score = trackerScores[manga1.id] ?: defaultTrackerScoreSortValue
                    val item2Score = trackerScores[manga2.id] ?: defaultTrackerScoreSortValue
                    item1Score.compareTo(item2Score)
                }

                // Random is applied by shuffling the id list above, seeded so the order is stable
                // across recompositions. Reaching here means a new sort type was added without a
                // comparator, so fall back to alphabetical rather than throwing: a crash in a
                // sort is strictly worse than an imperfect one.
                LibrarySort.Type.Random -> {
                    sortAlphabetically(manga1, manga2)
                }
            }
        }

        return mapValues { (key, value) ->
            val sort = sortModeFor(key, sortPreferences)

            if (sort.type == LibrarySort.Type.Random) {
                // Seeded from the reactive seed carried in [LibraryData], not a direct `getSync()`
                // read. The previous direct read happened outside the flow, so picking Random wrote a
                // new seed that nothing ever re-emitted on: the grid kept the old order and tapping
                // Random did nothing.
                return@mapValues value.shuffled(Random(sortPreferences.randomSortSeed))
            }

            val manga = value.mapNotNull { favoritesById[it] }

            val comparator = sort.comparator()
                .let { if (sort.isAscending) it else it.reversed() }
                .thenComparator(sortAlphabetically)

            manga.sortedWith(comparator).map { it.id }
        }
    }

    /**
     * The sort that applies to [category], given the observed [sortPreferences].
     *
     * When per-category display settings are on, a real category owns its sort in its own flags.
     * Otherwise every category follows the global sort -- which is also what the Default tab uses,
     * since it has no database row to carry flags.
     *
     * This is the single owner of that rule. The grid and the sort dialog both resolve through it, so
     * the highlighted option cannot disagree with the order actually rendered. When the dialog read
     * `category.sort` directly, the Default tab showed "Alphabetical, descending" as selected
     * regardless of the stored sort, because its flags are always 0.
     */
    private fun sortModeFor(category: Category?, sortPreferences: LibrarySortPreferences): LibrarySort =
        if (sortPreferences.categorizedDisplay && category != null && !category.isSystemCategory) {
            category.sort
        } else {
            sortPreferences.sortMode
        }

    private fun getLibraryItemPreferencesFlow(): Flow<ItemPreferences> {
        return combine(
            libraryPreferences.downloadBadge().changes(),
            libraryPreferences.unreadBadge().changes(),
            libraryPreferences.localBadge().changes(),
            libraryPreferences.languageBadge().changes(),
            libraryPreferences.autoUpdateMangaRestrictions().changes(),

            preferences.downloadedOnly().changes(),
            libraryPreferences.filterDownloaded().changes(),
            libraryPreferences.filterUnread().changes(),
            libraryPreferences.filterStarted().changes(),
            libraryPreferences.filterBookmarked().changes(),
            libraryPreferences.filterCompleted().changes(),
            libraryPreferences.filterIntervalCustom().changes(),
            libraryPreferences.filterSourceHealthDead().changes(),
            libraryPreferences.filterContentTypeManga().changes(),
        ) {
            ItemPreferences(
                downloadBadge = it[0] as Boolean,
                unreadBadge = it[1] as Boolean,
                localBadge = it[2] as Boolean,
                languageBadge = it[3] as Boolean,
                skipOutsideReleasePeriod = LibraryPreferences.MANGA_OUTSIDE_RELEASE_PERIOD in (it[4] as Set<*>),
                globalFilterDownloaded = it[5] as Boolean,
                filterDownloaded = it[6] as TriState,
                filterUnread = it[7] as TriState,
                filterStarted = it[8] as TriState,
                filterBookmarked = it[9] as TriState,
                filterCompleted = it[10] as TriState,
                filterIntervalCustom = it[11] as TriState,
                filterSourceHealthDead = it[12] as TriState,
                filterContentTypeManga = it[13] as TriState,
            )
        }
    }

    /** The favorites flow's result: the UI items plus the domain map the selection actions need. */
    private data class FavoritesResult(
        val items: List<LibraryItem>,
        val domainById: Map<Long, Manga>,
    )

    private fun getFavoritesFlow(): Flow<FavoritesResult> {
        return combine(
            getLibraryManga.subscribe(),
            getLibraryItemPreferencesFlow(),
            downloadCache.changes,
        ) { libraryManga, preferences, _ ->
            // Build a source→language map once per emission instead of once per manga, so a library
            // with 1 000 manga from 10 sources makes 10 getOrStub calls instead of 1 000.
            val sourceLangMap = if (preferences.languageBadge) {
                libraryManga.mapTo(HashSet()) { it.manga.source }
                    .associateWith { sourceManager.getOrStub(it).lang }
            } else {
                emptyMap()
            }

            // downloadCount is needed for the download badge and for the "downloaded" filter.
            // Pre-computing it here (once per manga) avoids a redundant per-item lookup inside
            // applyFilters(), which is called on every filter-pass for every item.
            val needDownloadCount = preferences.downloadBadge ||
                preferences.filterDownloaded != TriState.DISABLED ||
                preferences.globalFilterDownloaded

            FavoritesResult(
                items = libraryManga.map { manga ->
                    val source = sourceManager.getOrStub(manga.manga.source)
                    LibraryItem(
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
                        downloadCount = if (needDownloadCount) {
                            downloadManager.getDownloadCount(manga.manga).toLong()
                        } else {
                            0
                        },
                        unreadCount = if (preferences.unreadBadge) {
                            manga.unreadCount
                        } else {
                            0
                        },
                        isLocal = if (preferences.localBadge) {
                            manga.manga.isLocal()
                        } else {
                            false
                        },
                        sourceLanguage = sourceLangMap[manga.manga.source] ?: "",
                        sourceId = source.legacyId ?: 0L,
                        sourceName = source.getNameForMangaInfo(),
                    )
                },
                domainById = libraryManga.associate { it.id to it.manga },
            )
        }
    }

    /**
     * Flow of tracking filter preferences
     *
     * @return map of track id with the filter value
     */
    private fun getTrackingFiltersFlow(): Flow<Map<Long, TriState>> {
        return trackerManager.loggedInTrackersFlow().flatMapLatest { loggedInTrackers ->
            if (loggedInTrackers.isEmpty()) {
                flowOf(emptyMap())
            } else {
                val filterFlows = loggedInTrackers.map { tracker ->
                    libraryPreferences.filterTracking(tracker.id.toInt()).changes().map { tracker.id to it }
                }
                combine(filterFlows) { it.toMap() }
            }
        }
    }

    /**
     * Flow of the sort inputs the grid ordering depends on.
     *
     * All three are observed, and each one has to be: [LibrarySort.randomSortSeed] because re-tapping
     * Random writes a new seed, and `categorizedDisplaySettings` because it decides whose sort wins.
     * Reading any of them straight from the preference instead leaves it invisible to
     * `distinctUntilChanged`, which is exactly how the sort came to be unresponsive in the first
     * place.
     */
    private fun getLibrarySortPreferencesFlow(): Flow<LibrarySortPreferences> = combine(
        libraryPreferences.sortingMode().changes(),
        libraryPreferences.randomSortSeed().changes(),
        libraryPreferences.categorizedDisplaySettings().changes(),
    ) { sortMode, randomSortSeed, categorizedDisplay ->
        LibrarySortPreferences(sortMode, randomSortSeed, categorizedDisplay)
    }

    /**
     * Returns the common categories for the given list of manga.
     *
     * @param mangas the list of manga.
     */
    private suspend fun getCommonCategories(mangas: List<Manga>): Collection<Category> {
        if (mangas.isEmpty()) return emptyList()
        val mangaCategories = mangas.map { getCategories.await(it.id) }
        val result = mangaCategories.first().toMutableSet()
        for (i in 1 until mangaCategories.size) {
            result.retainAll(mangaCategories[i].toSet())
        }
        return result
    }

    suspend fun getNextUnreadChapter(item: LibraryItem): Chapter? {
        val manga = state.value.libraryData.domainById[item.id] ?: return null
        return chapterRepository.getChapterByMangaId(
            manga.id,
            applyScanlatorFilter = true,
        ).getNextUnread(manga, downloadManager, preferences)
    }

    /**
     * Returns the mix (non-common) categories for the given list of manga.
     *
     * @param mangas the list of manga.
     */
    private suspend fun getMixCategories(mangas: List<Manga>): Collection<Category> {
        if (mangas.isEmpty()) return emptyList()
        val mangaCategories = mangas.map { getCategories.await(it.id).toSet() }
        val common = mangaCategories.first().toMutableSet()
        for (i in 1 until mangaCategories.size) {
            common.retainAll(mangaCategories[i])
        }
        val uniqueCategories = mangaCategories.flatMapTo(HashSet()) { it }
        uniqueCategories.removeAll(common)
        return uniqueCategories
    }

    /**
     * Returns common and mix category sets for [mangas] in a single DB pass.
     * Avoids fetching per-manga categories twice when both are needed together.
     */
    private suspend fun getCommonAndMixCategories(
        mangas: List<Manga>,
    ): Pair<Collection<Category>, Collection<Category>> {
        if (mangas.isEmpty()) return Pair(emptyList(), emptyList())
        val mangaCategories = mangas.map { getCategories.await(it.id).toSet() }
        val common = mangaCategories.first().toMutableSet()
        for (i in 1 until mangaCategories.size) {
            common.retainAll(mangaCategories[i])
        }
        val uniqueCategories = mangaCategories.flatMapTo(HashSet()) { it }
        uniqueCategories.removeAll(common)
        return Pair(common, uniqueCategories)
    }

    /**
     * Queues the amount specified of unread chapters from the list of selected manga
     */
    private fun performDownloadAction(action: DownloadAction) {
        when (action) {
            DownloadAction.NEXT_1_CHAPTER -> downloadNextChapters(1)
            DownloadAction.NEXT_5_CHAPTERS -> downloadNextChapters(5)
            DownloadAction.NEXT_10_CHAPTERS -> downloadNextChapters(10)
            DownloadAction.NEXT_25_CHAPTERS -> downloadNextChapters(25)
            DownloadAction.UNREAD_CHAPTERS -> downloadNextChapters(null)
            DownloadAction.BOOKMARKED_CHAPTERS -> downloadBookmarkedChapters()
            // Jellyfin sync actions are handled at the manga screen level,
            // not the library level — no-op here for safety
            DownloadAction.SYNC_TO_JELLYFIN,
            DownloadAction.SYNC_READ_TO_JELLYFIN,
            DownloadAction.SYNC_ALL_TO_JELLYFIN,
            -> {
                /* no-op at library level */
            }
        }
        clearSelection()
    }

    private fun downloadNextChapters(amount: Int?) {
        val mangas = state.value.selectedManga
        viewModelScope.launch(ioDispatcher) {
            withContext(NonCancellable) {
                // Wait for the DownloadCache disk-snapshot to be ready before querying it so
                // that a chapter already on disk is never mistakenly re-downloaded on a cold start.
                downloadManager.awaitCacheReady()
                mangas.forEach { manga ->
                    val chapters = getNextChapters.await(manga.id)
                        .filterNot { chapter ->
                            downloadManager.getQueuedDownloadOrNull(chapter.id) != null ||
                                downloadManager.isChapterDownloaded(
                                    chapter.name,
                                    chapter.scanlator,
                                    chapter.url,
                                    manga.title,
                                    manga.source,
                                )
                        }
                        .let { if (amount != null) it.take(amount) else it }

                    downloadManager.downloadChapters(manga, chapters)
                }
            }
        }
    }

    private fun downloadBookmarkedChapters() {
        val mangas = state.value.selectedManga
        viewModelScope.launch(ioDispatcher) {
            withContext(NonCancellable) {
                // Wait for the DownloadCache disk-snapshot to be ready before querying it so
                // that a chapter already on disk is never mistakenly re-downloaded on a cold start.
                downloadManager.awaitCacheReady()
                mangas.forEach { manga ->
                    val chapters = chapterRepository.getBookmarkedChaptersByMangaId(manga.id)
                        .filterNot { chapter ->
                            downloadManager.getQueuedDownloadOrNull(chapter.id) != null ||
                                downloadManager.isChapterDownloaded(
                                    chapter.name,
                                    chapter.scanlator,
                                    chapter.url,
                                    manga.title,
                                    manga.source,
                                )
                        }
                    downloadManager.downloadChapters(manga, chapters)
                }
            }
        }
    }

    /**
     * Marks mangas' chapters read status.
     */
    private fun markReadSelection(read: Boolean) {
        val selection = state.value.selectedManga
        viewModelScope.launch(ioDispatcher) {
            withContext(NonCancellable) {
                selection.forEach { manga ->
                    setReadStatus.await(
                        manga = manga,
                        read = read,
                    )
                }
            }
        }
        clearSelection()
    }

    /**
     * Remove the selected manga.
     *
     * @param mangas the list of manga to delete.
     * @param deleteFromLibrary whether to delete manga from library.
     * @param deleteChapters whether to delete downloaded chapters.
     */
    private fun removeMangas(mangas: List<Manga>, deleteFromLibrary: Boolean, deleteChapters: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            withContext(NonCancellable) {
                if (deleteFromLibrary) {
                    val toDelete = mangas.map {
                        it.removeCovers(coverCache)
                        MangaUpdate(
                            favorite = false,
                            id = it.id,
                        )
                    }
                    updateManga.awaitAll(toDelete)
                    // Retention rule 4: evict orphaned chapter pages immediately.
                    mangas.forEach { evictChapterCacheForManga.evict(it.id) }
                }

                if (deleteChapters) {
                    mangas.forEach { manga ->
                        val sourceGateway = sourceManager.get(manga.source)
                        if (sourceGateway != null) {
                            downloadManager.deleteManga(manga, sourceGateway)
                        }
                    }
                }
            }
        }
    }

    /**
     * Bulk update categories of manga using old and new common categories.
     *
     * @param mangaList the list of manga to move.
     * @param addCategories the categories to add for all mangas.
     * @param removeCategories the categories to remove in all mangas.
     */
    private fun setMangaCategories(mangaList: List<Manga>, addCategories: List<Long>, removeCategories: List<Long>) {
        viewModelScope.launch(ioDispatcher) {
            withContext(NonCancellable) {
                val removeCategorySet = removeCategories.toHashSet()
                mangaList.forEach { manga ->
                    val categoryIds = getCategories.await(manga.id)
                        .filterNot { it.id in removeCategorySet }
                        .mapTo(mutableListOf()) { it.id }
                        .apply { addAll(addCategories) }

                    setMangaCategories.await(manga.id, categoryIds)
                }
            }
        }
    }

    fun getDisplayMode(): PreferenceMutableState<LibraryDisplayMode> {
        return libraryPreferences.displayMode().asState(viewModelScope)
    }

    fun getColumnsForOrientation(isLandscape: Boolean): PreferenceMutableState<Int> {
        return (if (isLandscape) libraryPreferences.landscapeColumns() else libraryPreferences.portraitColumns())
            .asState(viewModelScope)
    }

    fun getRandomLibraryItemForCurrentCategory(): LibraryItem? {
        val state = state.value
        return state.getItemsForCategoryId(state.activeCategory?.id).randomOrNull()
    }

    private fun showSettingsDialog() {
        updateState { it.copy(dialog = Dialog.SettingsSheet) }
    }

    private fun enableHealthFilter() {
        libraryPreferences.filterSourceHealthDead().set(TriState.ENABLED_IS)
    }

    private fun toggleFilter(filterType: LibraryFilterType) {
        viewModelScope.launch(ioDispatcher) {
            val pref = when (filterType) {
                LibraryFilterType.Unread -> libraryPreferences.filterUnread()
                LibraryFilterType.Downloaded -> libraryPreferences.filterDownloaded()
                LibraryFilterType.Started -> libraryPreferences.filterStarted()
                LibraryFilterType.Bookmarked -> libraryPreferences.filterBookmarked()
                LibraryFilterType.Completed -> libraryPreferences.filterCompleted()
                LibraryFilterType.SourceHealthDead -> libraryPreferences.filterSourceHealthDead()
            }
            pref.set(pref.get().next())
        }
    }

    private fun clearSelection() {
        updateState { it.copy(selection = persistentSetOf(), lastSelectionCategory = null) }
    }

    private fun toggleSelection(category: Category, item: LibraryItem) {
        updateState { state ->
            val newSelection = state.selection.mutate { set ->
                if (!set.remove(item.id)) set.add(item.id)
            }
            state.copy(
                selection = newSelection,
                lastSelectionCategory = category.id.takeIf { newSelection.isNotEmpty() },
            )
        }
    }

    /**
     * Selects all mangas between and including the given manga and the last pressed manga from the
     * same category as the given manga
     */
    private fun toggleRangeSelection(category: Category, item: LibraryItem) {
        updateState { state ->
            val newSelection = state.selection.mutate { list ->
                val lastSelected = list.lastOrNull()
                if (state.lastSelectionCategory != category.id) {
                    list.add(item.id)
                    return@mutate
                }

                val items = state.getItemsForCategoryId(category.id).fastMap { it.id }
                val lastMangaIndex = items.indexOf(lastSelected)
                val curMangaIndex = items.indexOf(item.id)

                val selectionRange = when {
                    lastMangaIndex < curMangaIndex -> lastMangaIndex..curMangaIndex
                    curMangaIndex < lastMangaIndex -> curMangaIndex..lastMangaIndex
                    // We shouldn't reach this point
                    else -> return@mutate
                }
                selectionRange.mapNotNull { items[it] }.let(list::addAll)
            }
            state.copy(selection = newSelection, lastSelectionCategory = category.id)
        }
    }

    private fun selectAll() {
        updateState { state ->
            val newSelection = state.selection.mutate { list ->
                state.getItemsForCategoryId(state.activeCategory?.id).map { it.id }.let(list::addAll)
            }
            state.copy(selection = newSelection, lastSelectionCategory = null)
        }
    }

    private fun invertSelection() {
        updateState { state ->
            val newSelection = state.selection.mutate { list ->
                val itemIds = state.getItemsForCategoryId(state.activeCategory?.id).fastMap { it.id }
                val (toRemove, toAdd) = itemIds.partition { it in list }
                list.removeAll(toRemove)
                list.addAll(toAdd)
            }
            state.copy(selection = newSelection, lastSelectionCategory = null)
        }
    }

    private fun search(query: String?) {
        updateState { it.copy(searchQuery = query) }
    }

    private fun updateActiveCategoryIndex(index: Int) {
        updateState { state ->
            state.copy(activeCategoryIndex = index)
        }
        val newIndex = state.value.coercedActiveCategoryIndex
        libraryPreferences.lastUsedCategory().set(newIndex)
    }

    private fun openChangeCategoryDialog() {
        viewModelScope.launch(ioDispatcher) {
            // Create a copy of selected manga
            val mangaList = state.value.selectedItems

            // Hide the default category because it has a different behavior than the ones from db.
            val categories = state.value.displayedCategories.filter { it.id != 0L }

            // Get common and mix categories in a single DB pass (avoids querying per-manga categories twice).
            val (common, mix) = getCommonAndMixCategories(state.value.selectedManga)
            val preselected = categories
                .map {
                    when (it) {
                        in common -> CheckboxState.State.Checked(it)
                        in mix -> CheckboxState.TriState.Exclude(it)
                        else -> CheckboxState.State.None(it)
                    }
                }
                .toImmutableList()
            updateState { it.copy(dialog = Dialog.ChangeCategory(mangaList, preselected)) }
        }
    }

    private fun openDeleteMangaDialog() {
        updateState { it.copy(dialog = Dialog.DeleteManga(state.value.selectedItems)) }
    }

    private fun closeDialog() {
        updateState { it.copy(dialog = null) }
    }

    /** UDF handler for [LibraryScreenEvent.RefreshLibrary]. */
    private fun refreshLibrary(category: Category?) {
        val started = libraryUpdateScheduler.startNow(category)
        val effect = when {
            !started -> LibraryScreenEffect.ShowSnackbar(
                ephyra.app.core.common.R.string.update_already_running,
            )
            category != null -> LibraryScreenEffect.ShowSnackbar(
                ephyra.app.core.common.R.string.updating_category,
                category.name,
            )
            else -> LibraryScreenEffect.ShowSnackbar(
                ephyra.app.core.common.R.string.updating_library,
            )
        }
        emitEffect(effect)
    }

    /** UDF handler for [LibraryScreenEvent.GetRandomManga]. */
    private fun getRandomManga() {
        val item = getRandomLibraryItemForCurrentCategory()
        if (item != null) {
            emitEffect(LibraryScreenEffect.NavigateToManga(item.id))
        }
    }

    sealed interface Dialog {
        data object SettingsSheet : Dialog
        data class ChangeCategory(
            val manga: List<LibraryItem>,
            val initialSelection: ImmutableList<CheckboxState<Category>>,
        ) : Dialog

        data class DeleteManga(val manga: List<LibraryItem>) : Dialog
    }

    @Immutable
    private data class ItemPreferences(
        val downloadBadge: Boolean,
        val unreadBadge: Boolean,
        val localBadge: Boolean,
        val languageBadge: Boolean,
        val skipOutsideReleasePeriod: Boolean,

        val globalFilterDownloaded: Boolean,
        val filterDownloaded: TriState,
        val filterUnread: TriState,
        val filterStarted: TriState,
        val filterBookmarked: TriState,
        val filterCompleted: TriState,
        val filterIntervalCustom: TriState,
        val filterSourceHealthDead: TriState,
        val filterContentTypeManga: TriState,
    )

    /**
     * The sort inputs observed by the library grid.
     *
     * Held as one immutable value so it can be combined into [LibraryData] as a single flow item.
     */
    @Immutable
    data class LibrarySortPreferences(
        val sortMode: LibrarySort,
        val randomSortSeed: Int,
        val categorizedDisplay: Boolean,
    )

    /**
     * Groups the flow inputs that share a combine slot.
     *
     * `kotlinx.coroutines.flow.combine` has overloads for up to five flows. The library needs six,
     * so the track data and the sort inputs are combined into one holder rather than the call
     * silently falling back to the `Array<Any?>` overload, which cannot destructure its arguments.
     */
    private data class LibraryInputs(
        val tracksMap: Map<Long, List<Track>>,
        val trackingFilters: Map<Long, TriState>,
        val sortPreferences: LibrarySortPreferences,
    )

    @Immutable
    data class LibraryData(
        val isInitialized: Boolean = false,
        val showSystemCategory: Boolean = false,
        val categories: PersistentList<Category> = persistentListOf(),
        val favorites: PersistentList<LibraryItem> = persistentListOf(),
        val tracksMap: PersistentMap<Long, PersistentList<Track>> = persistentMapOf(),
        val loggedInTrackerIds: PersistentSet<Long> = persistentSetOf(),
        // Carried here rather than read directly from the preference inside `applySort` so that
        // changing the sort produces a new LibraryData. The re-sort pipeline is keyed on this
        // object's equality, so a sort read outside the flow was invisible to `distinctUntilChanged`
        // and the grid never re-ordered until the library contents happened to change.
        val sortPreferences: LibrarySortPreferences = LibrarySortPreferences(
            sortMode = LibrarySort.default,
            randomSortSeed = 0,
            categorizedDisplay = false,
        ),
        // Domain manga by id, for the selection actions that need the domain model.
        val domainById: Map<Long, Manga> = emptyMap(),
    ) {
        val favoritesById by lazy { favorites.associateBy { it.id } }
    }

    @Immutable
    data class State(
        val isInitialized: Boolean = false,
        val isLoading: Boolean = true,
        val searchQuery: String? = null,
        val selection: PersistentSet<Long> = persistentSetOf(),
        val lastSelectionCategory: Long? = null,
        val hasActiveFilters: Boolean = false,
        val showCategoryTabs: Boolean = false,
        val showMangaCount: Boolean = false,
        val showMangaContinueButton: Boolean = false,
        val dialog: Dialog? = null,
        val libraryData: LibraryData = LibraryData(),
        val filterDownloaded: TriState = TriState.DISABLED,
        val filterUnread: TriState = TriState.DISABLED,
        val filterStarted: TriState = TriState.DISABLED,
        val filterBookmarked: TriState = TriState.DISABLED,
        val filterCompleted: TriState = TriState.DISABLED,
        val filterSourceHealthDead: TriState = TriState.DISABLED,
        private val activeCategoryIndex: Int = 0,
        val isActiveCategoryIndexLoaded: Boolean = false,
        private val groupedFavorites: PersistentMap<Category, PersistentList<Long>> = persistentMapOf(),
    ) {
        val displayedCategories: PersistentList<Category> = groupedFavorites.keys.toPersistentList()

        val coercedActiveCategoryIndex = activeCategoryIndex.coerceIn(
            minimumValue = 0,
            maximumValue = displayedCategories.lastIndex.coerceAtLeast(0),
        )

        val activeCategory: Category? = displayedCategories.getOrNull(coercedActiveCategoryIndex)

        /**
         * The sort currently applied to [category].
         *
         * Mirrors the rule `applySort` uses, so the sort dialog highlights the option that produced
         * the order on screen. Reading `category.sort` instead showed "Alphabetical, descending" for
         * the Default tab whatever the user had chosen, because that tab is synthesized with flags 0.
         */
        fun sortFor(category: Category?): LibrarySort =
            if (libraryData.sortPreferences.categorizedDisplay &&
                category != null &&
                !category.isSystemCategory
            ) {
                category.sort
            } else {
                libraryData.sortPreferences.sortMode
            }

        val isLibraryEmpty = libraryData.favorites.isEmpty()

        val selectionMode = selection.isNotEmpty()

        /** Count of manga with DEAD source status across the entire library. */
        val deadSourceCount: Int by lazy {
            libraryData.favorites.count {
                SourceStatus.fromValue(it.sourceStatus) == SourceStatus.DEAD
            }
        }

        /** Count of manga with DEGRADED source status across the entire library. */
        val degradedSourceCount: Int by lazy {
            libraryData.favorites.count {
                SourceStatus.fromValue(it.sourceStatus) == SourceStatus.DEGRADED
            }
        }

        val selectedManga by lazy { selection.mapNotNull { libraryData.domainById[it] } }

        /** The selected rows as UI items, for the screen's affordances. */
        val selectedItems by lazy { selection.mapNotNull { libraryData.favoritesById[it] } }

        fun getItemsForCategoryId(categoryId: Long?): PersistentList<LibraryItem> {
            if (categoryId == null) return persistentListOf()
            val category = displayedCategories.find { it.id == categoryId } ?: return persistentListOf()
            return getItemsForCategory(category)
        }

        fun getItemsForCategory(category: Category): PersistentList<LibraryItem> {
            return groupedFavorites[category].orEmpty().mapNotNull { libraryData.favoritesById[it] }.toPersistentList()
        }

        fun getItemCountForCategory(category: Category): Int? {
            return if (showMangaCount || !searchQuery.isNullOrEmpty()) groupedFavorites[category]?.size else null
        }

        fun getToolbarTitle(
            defaultTitle: String,
            defaultCategoryTitle: String,
            page: Int,
        ): LibraryToolbarTitle {
            val category = displayedCategories.getOrNull(page) ?: return LibraryToolbarTitle(defaultTitle)
            val categoryName = category.let {
                if (it.isSystemCategory) defaultCategoryTitle else it.name
            }
            val title = if (showCategoryTabs) defaultTitle else categoryName
            val count = when {
                !showMangaCount -> null
                !showCategoryTabs -> getItemCountForCategory(category)
                // Whole library count
                else -> libraryData.favorites.size
            }
            return LibraryToolbarTitle(title, count)
        }
    }
}
