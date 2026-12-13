package ephyra.feature.manga

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import ephyra.core.common.di.IoDispatcher
import ephyra.core.common.i18n.stringResource
import ephyra.core.common.preference.CheckboxState
import ephyra.core.common.preference.TriState
import ephyra.core.common.preference.mapAsCheckboxState
import ephyra.core.common.util.addOrRemove
import ephyra.core.common.util.insertSeparators
import ephyra.core.common.util.system.logcat
import ephyra.core.download.DownloadCache
import ephyra.domain.category.interactor.GetCategories
import ephyra.domain.category.model.Category
import ephyra.domain.chapter.interactor.GetAvailableScanlators
import ephyra.domain.chapter.model.Chapter
import ephyra.domain.chapter.service.applyFilters
import ephyra.domain.chapter.service.getChapterSort
import ephyra.domain.download.model.Download
import ephyra.domain.download.service.DownloadManager
import ephyra.domain.jellyfin.interactor.SyncJellyfin
import ephyra.domain.library.service.LibraryPreferences
import ephyra.domain.manga.interactor.GetDuplicateLibraryManga
import ephyra.domain.manga.interactor.GetExcludedScanlators
import ephyra.domain.manga.interactor.GetMangaWithChapters
import ephyra.domain.manga.model.Manga
import ephyra.domain.manga.model.MangaUpdate
import ephyra.domain.manga.model.MangaWithChapterCount
import ephyra.domain.manga.model.applyFilter
import ephyra.domain.manga.model.chaptersFiltered
import ephyra.domain.manga.model.downloadedFilter
import ephyra.domain.reader.service.ReaderPreferences
import ephyra.domain.source.service.SourceManager
import ephyra.feature.manga.presentation.components.ChapterDownloadAction
import ephyra.presentation.core.udf.BaseUdfViewModel
import ephyra.presentation.core.ui.AppInfo
import ephyra.presentation.core.util.asState
import ephyra.presentation.core.util.manga.DownloadAction
import ephyra.presentation.core.util.manga.removeCovers
import ephyra.presentation.core.util.system.asHttpSource
import ephyra.presentation.core.util.system.asLegacySource
import ephyra.presentation.core.util.system.getNameForMangaInfo
import ephyra.presentation.core.util.system.isLocalOrStub
import ephyra.presentation.core.util.system.lang
import ephyra.presentation.core.util.system.name
import ephyra.presentation.core.util.system.toast
import ephyra.source.api.SourceGateway
import ephyra.source.bridge.toSManga
import ephyra.source.local.isLocal
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import java.time.Instant
import javax.inject.Inject

@HiltViewModel
class MangaViewModel @Inject constructor(
    val savedStateHandle: SavedStateHandle = SavedStateHandle(),
    private val getManga: ephyra.domain.manga.interactor.GetManga,
    private val downloadManager: DownloadManager,
    private val downloadCache: DownloadCache,
    private val getMangaAndChapters: GetMangaWithChapters,
    private val getDuplicateLibraryManga: GetDuplicateLibraryManga,
    private val getAvailableScanlators: GetAvailableScanlators,
    private val getExcludedScanlators: GetExcludedScanlators,
    private val getCategories: GetCategories,
    val sourceManager: SourceManager,
    private val mangaInfoInteractor: ephyra.feature.manga.interactor.MangaInfoInteractor,
    private val evictChapterCacheForManga: ephyra.domain.chapter.interactor.EvictChapterCacheForManga,
    private val mangaChapterInteractor: ephyra.feature.manga.interactor.MangaChapterInteractor,
    private val mangaTrackInteractor: ephyra.feature.manga.interactor.MangaTrackInteractor,
    private val syncJellyfin: ephyra.domain.jellyfin.interactor.SyncJellyfin,
    val libraryPreferences: LibraryPreferences,
    val readerPreferences: ReaderPreferences,
    val basePreferences: ephyra.domain.base.BasePreferences,
    val coverCache: ephyra.domain.manga.service.CoverCache,
    val appInfo: AppInfo,
    // Injectable so a test can drive this on its own scheduler. `launchIO` is `Dispatchers.IO`,
    // a real thread pool that `Dispatchers.setMain` and `advanceUntilIdle()` cannot reach.
    // Production is unchanged: `@IoDispatcher` binds `Dispatchers.IO`.
    // See `InjectableViewModelDispatcherTest`.
    @IoDispatcher
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : BaseUdfViewModel<MangaViewModel.State, MangaScreenEvent, MangaScreenEffect>(State.Loading) {

    private val successState: State.Success?
        get() = state.value as? State.Success

    val manga: Manga?
        get() = successState?.manga

    val source: SourceGateway?
        get() = successState?.source

    private val skipRead by readerPreferences.skipRead().asState(viewModelScope)
    private val skipFiltered by readerPreferences.skipFiltered().asState(viewModelScope)
    private val skipDupe by readerPreferences.skipDupe().asState(viewModelScope)

    private var initializedMangaId: Long? = null

    /** Domain chapters by id, owned by the state (the adapter's map). */
    private val domainChapters: Map<Long, Chapter>
        get() = (state.value as? State.Success)?.domainChapters ?: emptyMap()

    /** Resolves a UI chapter snapshot back to its domain row for navigation. */
    fun domainChapter(id: Long): Chapter? = domainChapters[id]

    /**
     * Sets the bookmark flag on the given chapters and reflects it in state immediately.
     *
     * The Room flow re-emits after the write, but a fast second toggle can arrive before it
     * does; without this the row's [ChapterUiItem.bookmark] snapshot is stale and the toggle
     * keeps sending the same target value (the reported "second press does nothing").
     */
    private fun setChaptersBookmark(ids: Set<Long>, bookmarked: Boolean) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            mangaChapterInteractor.bookmarkChapters(ids.mapNotNull { domainChapters[it] }, bookmarked)
            updateState { state ->
                val success = state as? State.Success ?: return@updateState state
                success.copy(
                    domainChapters = success.domainChapters.mapValues { (id, chapter) ->
                        if (id in ids) chapter.copy(bookmark = bookmarked) else chapter
                    },
                    chapterListItems = success.chapterListItems.map { item ->
                        if (item is ChapterList.Item && item.chapter.id in ids) {
                            item.copy(chapter = item.chapter.copy(bookmark = bookmarked))
                        } else {
                            item
                        }
                    },
                )
            }
        }
    }

    init {
        val navMangaId: Long? = savedStateHandle.get<Long>("mangaId")
            ?: savedStateHandle.get<String>("mangaId")?.toLongOrNull()
        val navFromSource: Boolean = savedStateHandle.get<Boolean>("fromSource")
            ?: savedStateHandle.get<String>("fromSource")?.toBooleanStrictOrNull()
            ?: false
        if (navMangaId != null && navMangaId > 0L) {
            init(navMangaId, navFromSource)
        }
    }

    fun init(mangaId: Long, isFromSource: Boolean) {
        if (initializedMangaId == mangaId) return
        initializedMangaId = mangaId
        savedStateHandle["mangaId"] = mangaId
        savedStateHandle["fromSource"] = isFromSource

        viewModelScope.launch {
            getManga.subscribe(mangaId)
                .catch { e ->
                    logcat(LogPriority.ERROR, e) { "Failed to subscribe to manga $mangaId" }
                }
                .distinctUntilChanged()
                .collect { manga ->
                    updateState { state ->
                        when (state) {
                            is State.Loading -> State.Success(
                                manga = manga,
                                mangaUi = manga.toUiItem(),
                                source = sourceManager.getOrStub(manga.source),
                                isAnySelected = false,
                                chapterListItems = emptyList(),
                                isFromSource = isFromSource,
                            )
                            is State.Success -> state.copy(
                                manga = manga,
                                mangaUi = manga.toUiItem(),
                                isFromSource = isFromSource,
                            )
                        }
                    }
                }
        }

        viewModelScope.launch {
            sourceManager.isInitialized.first { it }
            updateState { state ->
                val success = state as? State.Success ?: return@updateState state
                success.copy(source = sourceManager.getOrStub(success.manga.source))
            }
        }

        if (isFromSource) {
            viewModelScope.launch(ioDispatcher) {
                sourceManager.isInitialized.first { it }
                // Reuse the manga already delivered by the subscribe flow when it has
                // emitted; fall back to a one-shot read so behaviour is unchanged if it has not.
                val manga = (state.value as? State.Success)?.manga
                    ?: getManga.await(mangaId)
                    ?: return@launch
                val src = sourceManager.getOrStub(manga.source)
                runCatching {
                    mangaChapterInteractor.syncChaptersWithSource(
                        chapters = emptyList(),
                        manga = manga,
                        source = src,
                        manualFetch = false,
                    )
                }.onFailure { e ->
                    logcat(LogPriority.ERROR, e) { "Failed to auto-fetch manga from source" }
                }
            }
        }

        viewModelScope.launch {
            val scanlatorsFlow = combine(
                getAvailableScanlators.subscribe(mangaId),
                getExcludedScanlators.subscribe(mangaId),
            ) { available, excluded -> available to excluded }

            val preferencesFlow = combine(
                basePreferences.downloadedOnly().changes(),
                libraryPreferences.swipeToEndAction().changes(),
                libraryPreferences.swipeToStartAction().changes(),
            ) { downloadedOnly, end, start -> Triple(downloadedOnly, end, start) }

            combine(
                getMangaAndChapters.subscribe(mangaId, applyScanlatorFilter = true),
                scanlatorsFlow,
                downloadCache.changes,
                downloadManager.queueState,
                preferencesFlow,
            ) { (manga, chapters), (availableScanlators, excludedScanlators), _, queue, (_, swipeEnd, swipeStart) ->
                val filteredAndSortedChapters = chapters.applyFilters(manga, downloadManager, basePreferences)
                updateState { state ->
                    val success = state as? State.Success ?: return@updateState state
                    success.copy(
                        manga = manga,
                        mangaUi = manga.toUiItem(),
                        chapters = chapters,
                        domainChapters = chapters.associateBy { it.id },
                        chapterListItems = filteredAndSortedChapters.toChapterListItems(
                            manga,
                            queue,
                            success.selectedChapterIds,
                        ),
                        filterActive = manga.chaptersFiltered(basePreferences),
                        scanlatorFilterActive = excludedScanlators.isNotEmpty(),
                        availableScanlators = availableScanlators,
                        excludedScanlators = excludedScanlators,
                        chapterSwipeStartAction = swipeStart,
                        chapterSwipeEndAction = swipeEnd,
                    )
                }
            }.collect {}
        }

        viewModelScope.launch {
            mangaTrackInteractor.loggedInTrackersFlow()
                .map { it.isNotEmpty() }
                .distinctUntilChanged()
                .collect { hasLoggedIn ->
                    updateState { state ->
                        when (state) {
                            is State.Loading -> state
                            is State.Success -> state.copy(hasLoggedInTrackers = hasLoggedIn)
                        }
                    }
                }
        }
    }

    fun toggleFavorite() = toggleFavoriteInternal(checkDuplicate = true)

    /**
     * Toggles the favorite state. When adding to the library, optionally checks for
     * duplicates first and shows the duplicate-manga dialog instead of silently adding.
     */
    private fun toggleFavoriteInternal(checkDuplicate: Boolean) {
        val manga = manga ?: return
        viewModelScope.launch {
            if (checkDuplicate && !manga.favorite) {
                val duplicates = getDuplicateLibraryManga(manga)
                if (duplicates.isNotEmpty()) {
                    updateState { state ->
                        val success = state as? State.Success ?: return@updateState state
                        success.copy(dialog = Dialog.DuplicateManga(duplicates.map { it.toUiItem() }))
                    }
                    return@launch
                }
            }
            if (!manga.favorite) {
                val categories = getCategories.await().filterNot { it.isSystemCategory }
                val defaultCategoryId = libraryPreferences.defaultCategory().get()
                val defaultCategory = categories.find { it.id == defaultCategoryId.toLong() }
                when {
                    defaultCategory != null -> {
                        mangaInfoInteractor.setMangaCategories(manga.id, listOf(defaultCategory.id))
                        setFavorite(manga, true)
                    }
                    defaultCategoryId == 0 || categories.isEmpty() -> {
                        mangaInfoInteractor.setMangaCategories(manga.id, emptyList())
                        setFavorite(manga, true)
                    }
                    else -> {
                        val preselectedIds = getCategories.await(manga.id).mapTo(HashSet()) { it.id }
                        updateState { state ->
                            val success = state as? State.Success ?: return@updateState state
                            success.copy(
                                dialog = Dialog.ChangeCategory(
                                    manga.toUiItem(),
                                    categories.mapAsCheckboxState { it.id in preselectedIds },
                                ),
                            )
                        }
                    }
                }
            } else {
                setFavorite(manga, false)
            }
        }
    }

    private suspend fun setFavorite(manga: Manga, favorite: Boolean) {
        if (mangaInfoInteractor.updateFavorite(manga.id, favorite)) {
            mangaInfoInteractor.markJellyfinFavoriteIfLinked(manga, favorite)
            if (favorite) {
                mangaChapterInteractor.resetToDefaultSettings(manga)
                source?.let { src -> mangaTrackInteractor.bindEnhancedTrackers(manga, src) }
                mangaInfoInteractor.syncLibraryAdditionToTrackers(manga)
            } else {
                coverCache.deleteFromCache(manga, false)
                // Retention rule 4: pages of a series that left the library are
                // orphaned; evict now rather than waiting for byte-pressure LRU.
                evictChapterCacheForManga.evict(manga.id)
            }
        }
    }

    /** Adds the manga to the selected categories (creating a library entry when needed). */
    private fun moveMangaToCategoriesAndAddToLibrary(target: Manga, categories: List<Long>) {
        viewModelScope.launch {
            mangaInfoInteractor.setMangaCategories(target.id, categories)
            if (!target.favorite) {
                setFavorite(target, true)
            }
            updateState { state ->
                val success = state as? State.Success ?: return@updateState state
                success.copy(dialog = null)
            }
        }
    }

    fun fetchAllFromSource(manualFetch: Boolean = true) {
        viewModelScope.launch(ioDispatcher) {
            sourceManager.isInitialized.first { it }
            val success = successState ?: return@launch
            val manga = success.manga
            val source = sourceManager.getOrStub(manga.source)
            if (source.isLocalOrStub()) {
                return@launch
            }
            runCatching {
                mangaChapterInteractor.syncChaptersWithSource(
                    chapters = success.chapters,
                    manga = manga,
                    source = source,
                    manualFetch = manualFetch,
                )
            }.onFailure { e ->
                logcat(LogPriority.ERROR, e) { "Failed to fetch chapters from source" }
                if (manualFetch) {
                    emitEffect(
                        MangaScreenEffect.ShowToast(
                            e.message ?: "Failed to fetch chapters from source '${source.name}'",
                        ),
                    )
                }
            }
        }
    }

    /** Runs [block] with the current success-state manga on the IO dispatcher, if available. */
    private fun withSuccessManga(block: suspend (Manga) -> Unit) {
        val success = successState ?: return
        viewModelScope.launch(ioDispatcher) {
            block(success.manga)
        }
    }

    /** Applies a metadata edit and mirrors it to Jellyfin when linked. */
    private fun editManga(update: (Manga) -> MangaUpdate) {
        val manga = manga ?: return
        viewModelScope.launch(ioDispatcher) {
            mangaInfoInteractor.updateManga(update(manga))
            mangaInfoInteractor.pushMetadataToJellyfinIfLinked(manga)
        }
    }

    private fun onChapterSwipe(
        item: ChapterList.Item,
        swipeAction: LibraryPreferences.ChapterSwipeAction,
    ) {
        val success = successState ?: return
        viewModelScope.launch(ioDispatcher) {
            when (swipeAction) {
                LibraryPreferences.ChapterSwipeAction.ToggleRead -> {
                    mangaChapterInteractor.markChaptersRead(
                        chapters = listOfNotNull(domainChapters[item.chapter.id]),
                        read = !item.chapter.read,
                    )
                }
                LibraryPreferences.ChapterSwipeAction.ToggleBookmark -> {
                    setChaptersBookmark(setOf(item.chapter.id), !item.chapter.bookmark)
                }
                LibraryPreferences.ChapterSwipeAction.Download -> {
                    when (item.downloadState) {
                        ChapterDownloadState.DOWNLOADED -> {
                            // Deleting downloaded chapters is destructive; route through the
                            // confirmation dialog instead of deleting immediately.
                            onEvent(
                                MangaScreenEvent.ShowDeleteChapterDialog(
                                    chapters = listOf(item.chapter),
                                ),
                            )
                        }
                        ChapterDownloadState.NOT_DOWNLOADED, ChapterDownloadState.ERROR -> {
                            mangaChapterInteractor.downloadChapters(
                                chapters = listOfNotNull(domainChapters[item.chapter.id]),
                                manga = success.manga,
                            )
                        }
                        ChapterDownloadState.QUEUE, ChapterDownloadState.DOWNLOADING -> {}
                    }
                }
                LibraryPreferences.ChapterSwipeAction.Disabled -> {}
            }
        }
    }

    override fun onEvent(event: MangaScreenEvent) {
        when (event) {
            is MangaScreenEvent.ToggleSelection -> {
                updateSelection { selected, _ ->
                    if (event.selected) selected.adding(event.item.id) else selected.removing(event.item.id)
                }
            }
            is MangaScreenEvent.ToggleAllSelection -> {
                updateSelection { selected, success ->
                    val visibleIds = success.chapterListItems.filterIsInstance<ChapterList.Item>().mapNotNull {
                        it.chapter.id
                    }
                    if (event.selected) {
                        selected.addingAll(visibleIds)
                    } else {
                        selected.removingAll(visibleIds)
                    }
                }
            }
            is MangaScreenEvent.ClearSelection -> {
                updateSelection { _, _ -> persistentSetOf() }
            }
            is MangaScreenEvent.InvertSelection -> {
                updateSelection { selected, success ->
                    val visibleIds = success.chapterListItems.filterIsInstance<ChapterList.Item>().mapNotNull {
                        it.chapter.id
                    }.toSet()
                    val inverted = visibleIds.filter { it !in selected }
                    persistentSetOf<Long>().addingAll(inverted)
                }
            }
            MangaScreenEvent.DismissDialog -> {
                updateState { state ->
                    val success = state as? State.Success ?: return@updateState state
                    success.copy(dialog = null)
                }
            }
            MangaScreenEvent.ShowSettingsDialog -> {
                updateState { state ->
                    val success = state as? State.Success ?: return@updateState state
                    success.copy(dialog = Dialog.SettingsSheet)
                }
            }
            MangaScreenEvent.ShowTrackDialog -> {
                updateState { state ->
                    val success = state as? State.Success ?: return@updateState state
                    success.copy(dialog = Dialog.TrackSheet)
                }
            }
            MangaScreenEvent.ShowCoverDialog -> {
                updateState { state ->
                    val success = state as? State.Success ?: return@updateState state
                    success.copy(dialog = Dialog.FullCover)
                }
            }
            MangaScreenEvent.ShowEditMetadataDialog -> {
                updateState { state ->
                    val success = state as? State.Success ?: return@updateState state
                    success.copy(dialog = Dialog.EditMetadata)
                }
            }
            is MangaScreenEvent.ShowDeleteChapterDialog -> {
                updateState { state ->
                    val success = state as? State.Success ?: return@updateState state
                    success.copy(dialog = Dialog.DeleteChapters(event.chapters))
                }
            }
            is MangaScreenEvent.ShowMigrateDialog -> {
                viewModelScope.launch(ioDispatcher) {
                    val duplicate = getManga.await(event.duplicate.id) ?: return@launch
                    updateState { state ->
                        val success = state as? State.Success ?: return@updateState state
                        // `current` is the library entry migrated FROM (unfavourited on replace);
                        // `target` is the alternative-source manga being hearted (favourited).
                        // These were swapped, so heart-migrate did nothing visible: the old
                        // entry was "re-favourited" and the new manga never entered the library
                        // (owner report, 2026-11-30).
                        success.copy(dialog = Dialog.Migrate(current = duplicate, target = success.manga))
                    }
                }
            }
            MangaScreenEvent.ShowChangeCategoryDialog -> {
                viewModelScope.launch(ioDispatcher) {
                    val manga = manga ?: return@launch
                    val categories = getCategories.await()
                    val selection = categories.map { category ->
                        CheckboxState.State.None(category) as CheckboxState<Category>
                    }
                    updateState { state ->
                        val success = state as? State.Success ?: return@updateState state
                        success.copy(dialog = Dialog.ChangeCategory(manga.toUiItem(), selection))
                    }
                }
            }
            MangaScreenEvent.ShowSetFetchIntervalDialog -> {
                updateState { state ->
                    val success = state as? State.Success ?: return@updateState state
                    success.copy(dialog = Dialog.SetFetchInterval(success.mangaUi))
                }
            }
            is MangaScreenEvent.SetFetchInterval -> {
                viewModelScope.launch(ioDispatcher) {
                    val manga = successState?.manga ?: return@launch
                    val updatedManga = manga.copy(fetchInterval = -event.interval)
                    mangaInfoInteractor.updateFetchInterval(updatedManga)
                    updateState { state ->
                        val success = state as? State.Success ?: return@updateState state
                        success.copy(
                            manga = updatedManga,
                            mangaUi = updatedManga.toUiItem(),
                            dialog = null,
                        )
                    }
                }
            }
            MangaScreenEvent.ShowShareRecommendationDialog -> {
                viewModelScope.launch {
                    val success = state.value as? State.Success ?: return@launch
                    val chapterItems = success.chapterListItems.filterIsInstance<ChapterList.Item>()
                    val readCount = chapterItems.count { it.chapter.read }
                    val totalCount = chapterItems.size
                    val tracks = runCatching {
                        mangaTrackInteractor.getTracks(success.manga.id)
                    }.getOrDefault(emptyList())
                    val trackingScore = tracks.firstOrNull { it.score > 0.0 }?.score
                    // success.source is a gateway; the old raw `as? HttpSource` never matched, so the
                    // share-recommendation dialog always shipped without a url. Unwrap through the
                    // adapter instead.
                    val url = success.source.asHttpSource()?.let {
                        runCatching { it.getMangaUrl(success.manga.toSManga()) }.getOrNull()
                    }
                    updateState { state ->
                        val current = state as? State.Success ?: return@updateState state
                        current.copy(
                            dialog = Dialog.ShareRecommendation(
                                manga = current.mangaUi,
                                readChapters = readCount,
                                totalChapters = totalCount,
                                score = trackingScore,
                                url = url,
                            ),
                        )
                    }
                }
            }
            is MangaScreenEvent.FetchAllFromSource -> {
                fetchAllFromSource(event.manualFetch)
            }
            is MangaScreenEvent.ToggleFavorite -> {
                toggleFavoriteInternal(event.checkDuplicate)
            }
            is MangaScreenEvent.MoveMangaToCategoriesAndAddToLibrary -> {
                successState?.manga?.let { moveMangaToCategoriesAndAddToLibrary(it, event.categories) }
            }
            is MangaScreenEvent.ChapterSwipe -> {
                onChapterSwipe(event.chapterItem, event.swipeAction)
            }
            is MangaScreenEvent.RunChapterDownloadActions -> {
                runChapterDownloadActions(event.items, event.action)
            }
            is MangaScreenEvent.RunDownloadAction -> {
                runDownloadAction(event.action)
            }
            is MangaScreenEvent.MarkPreviousChapterRead -> {
                domainChapters[event.pointer.id]?.let { markPreviousChapterRead(it) }
            }
            is MangaScreenEvent.MarkChaptersRead -> {
                viewModelScope.launch(ioDispatcher) {
                    mangaChapterInteractor.markChaptersRead(
                        event.chapters.mapNotNull { domainChapters[it.id] },
                        event.read,
                    )
                }
            }
            is MangaScreenEvent.BookmarkChapters -> {
                setChaptersBookmark(event.chapters.map { it.id }.toSet(), event.bookmarked)
            }
            is MangaScreenEvent.DeleteChapters -> {
                deleteChapters(event.chapters.mapNotNull { domainChapters[it.id] })
            }
            is MangaScreenEvent.SetUnreadFilter -> {
                withSuccessManga { mangaChapterInteractor.setUnreadFilter(it, event.state) }
            }
            is MangaScreenEvent.SetDownloadedFilter -> {
                withSuccessManga { mangaChapterInteractor.setDownloadedFilter(it, event.state) }
            }
            is MangaScreenEvent.SetBookmarkedFilter -> {
                withSuccessManga { mangaChapterInteractor.setBookmarkedFilter(it, event.state) }
            }
            is MangaScreenEvent.SetDisplayMode -> {
                withSuccessManga { mangaChapterInteractor.setDisplayMode(it, event.mode) }
            }
            is MangaScreenEvent.SetSorting -> {
                withSuccessManga { mangaChapterInteractor.setSorting(it, event.sort) }
            }
            is MangaScreenEvent.SetCurrentSettingsAsDefault -> {
                withSuccessManga { mangaChapterInteractor.setCurrentSettingsAsDefault(it, event.applyToExisting) }
            }
            MangaScreenEvent.ResetToDefaultSettings -> {
                withSuccessManga { mangaChapterInteractor.resetToDefaultSettings(it) }
            }
            is MangaScreenEvent.EditTitle -> {
                editManga { MangaUpdate(id = it.id, title = event.value) }
            }
            is MangaScreenEvent.EditAuthor -> {
                editManga { MangaUpdate(id = it.id, author = event.value) }
            }
            is MangaScreenEvent.EditArtist -> {
                editManga { MangaUpdate(id = it.id, artist = event.value) }
            }
            is MangaScreenEvent.EditDescription -> {
                editManga { MangaUpdate(id = it.id, description = event.value) }
            }
            is MangaScreenEvent.EditStatus -> {
                editManga { MangaUpdate(id = it.id, status = event.value) }
            }
            is MangaScreenEvent.EditGenres -> {
                editManga { MangaUpdate(id = it.id, genre = event.value) }
            }
            is MangaScreenEvent.ToggleLockedField -> {
                editManga { MangaUpdate(id = it.id, lockedFields = it.lockedFields xor event.field) }
            }
            is MangaScreenEvent.SetLockedFields -> {
                editManga { MangaUpdate(id = it.id, lockedFields = event.mask) }
            }
            is MangaScreenEvent.SetMetadataSource -> {
                editManga { MangaUpdate(id = it.id, metadataSource = event.sourceId, metadataUrl = event.mangaUrl) }
            }
            is MangaScreenEvent.SetExcludedScanlators -> {
                setExcludedScanlators(event.excludedScanlators)
            }
            MangaScreenEvent.RefreshFromAuthority -> {
                withSuccessManga { mangaInfoInteractor.refreshFromAuthority(it) }
            }
            MangaScreenEvent.UnlinkAuthority -> {
                withSuccessManga { mangaInfoInteractor.unlinkAuthority(it) }
            }
            MangaScreenEvent.ResolveCanonicalId -> {
                // Full-library canonical matching is an explicit library action; resolving a
                // single manga is deferred until MatchUnlinkedManga exposes a per-manga API.
            }
        }
    }

    private fun runChapterDownloadActions(
        items: List<ChapterList.Item>,
        action: ChapterDownloadAction,
    ) {
        if (items.isEmpty()) return
        val success = successState ?: return
        val chapters = items.mapNotNull { domainChapters[it.chapter.id] }
        when (action) {
            ChapterDownloadAction.START -> {
                mangaChapterInteractor.downloadChapters(chapters, success.manga)
            }
            ChapterDownloadAction.START_NOW -> {
                viewModelScope.launch(ioDispatcher) {
                    mangaChapterInteractor.downloadChapters(chapters, success.manga)
                    downloadManager.startDownloadNow(chapters.first().id)
                }
            }
            ChapterDownloadAction.CANCEL -> {
                viewModelScope.launch(ioDispatcher) {
                    val queued = chapters.mapNotNull { downloadManager.getQueuedDownloadOrNull(it.id) }
                    downloadManager.cancelQueuedDownloads(queued)
                }
            }
            ChapterDownloadAction.DELETE -> {
                // Route through the confirmation dialog before deleting downloaded chapters.
                onEvent(MangaScreenEvent.ShowDeleteChapterDialog(items.map { it.chapter }))
            }
        }
    }

    private fun runDownloadAction(action: DownloadAction) {
        val success = successState ?: return
        viewModelScope.launch(ioDispatcher) {
            val items = success.chapterListItems.filterIsInstance<ChapterList.Item>()
            when (action) {
                DownloadAction.NEXT_1_CHAPTER -> downloadNextChapters(items, success.manga, 1)
                DownloadAction.NEXT_5_CHAPTERS -> downloadNextChapters(items, success.manga, 5)
                DownloadAction.NEXT_10_CHAPTERS -> downloadNextChapters(items, success.manga, 10)
                DownloadAction.NEXT_25_CHAPTERS -> downloadNextChapters(items, success.manga, 25)
                DownloadAction.UNREAD_CHAPTERS -> downloadNextChapters(items, success.manga, null)
                DownloadAction.BOOKMARKED_CHAPTERS -> {
                    val chapters = items
                        .filter { it.chapter.bookmark && it.downloadState == ChapterDownloadState.NOT_DOWNLOADED }
                        .mapNotNull { domainChapters[it.chapter.id] }
                    mangaChapterInteractor.downloadChapters(chapters, success.manga)
                }
                DownloadAction.SYNC_TO_JELLYFIN, DownloadAction.SYNC_ALL_TO_JELLYFIN -> {
                    syncChaptersToJellyfin(
                        success.manga,
                        items.mapNotNull { domainChapters[it.chapter.id] },
                        SyncJellyfin.SyncAction.SYNC_ALL_TO_JELLYFIN,
                    )
                }
                DownloadAction.SYNC_READ_TO_JELLYFIN -> {
                    syncChaptersToJellyfin(
                        success.manga,
                        items.mapNotNull { domainChapters[it.chapter.id] }.filter { it.read },
                        SyncJellyfin.SyncAction.SYNC_READ_TO_JELLYFIN,
                    )
                }
            }
        }
    }

    private suspend fun downloadNextChapters(
        items: List<ChapterList.Item>,
        manga: Manga,
        count: Int?,
    ) {
        val chapters = items
            .filter { !it.chapter.read && it.downloadState == ChapterDownloadState.NOT_DOWNLOADED }
            .let { if (count == null) it else it.take(count) }
            .mapNotNull { domainChapters[it.chapter.id] }
        mangaChapterInteractor.downloadChapters(chapters, manga)
    }

    private suspend fun syncChaptersToJellyfin(
        manga: Manga,
        chapters: List<Chapter>,
        syncAction: SyncJellyfin.SyncAction,
    ) {
        val downloadStates = chapters.associate { chapter ->
            chapter.id to downloadManager.isChapterDownloaded(
                chapterName = chapter.name,
                chapterScanlator = chapter.scanlator,
                chapterUrl = chapter.url,
                mangaTitle = manga.title,
                sourceId = manga.source,
            )
        }
        syncJellyfin.syncToJellyfin(manga, chapters, downloadStates, syncAction)
    }

    /**
     * Marks every chapter that precedes [pointer] in reading order as read.
     * In descending sort order (newest first, default), the previous chapters are displayed
     * below the selected chapter. In ascending sort order (oldest first), the previous chapters
     * are displayed above the selected chapter.
     */
    private fun markPreviousChapterRead(pointer: Chapter) {
        val success = successState ?: return
        val items = success.chapterListItems.filterIsInstance<ChapterList.Item>()
        val chapters = items.mapNotNull { domainChapters[it.chapter.id] }
        val prevChapters = if (success.manga.sortDescending()) chapters.asReversed() else chapters
        val pointerPos = prevChapters.indexOfFirst { it.id == pointer.id }
        if (pointerPos != -1) {
            val toMark = prevChapters.take(pointerPos)
            if (toMark.isNotEmpty()) {
                viewModelScope.launch(ioDispatcher) {
                    mangaChapterInteractor.markChaptersRead(toMark, true)
                }
            }
        }
    }

    private fun deleteChapters(chapters: List<Chapter>) {
        val success = successState ?: return
        mangaChapterInteractor.deleteChapters(chapters, success.manga, success.source)
    }

    private fun setExcludedScanlators(excludedScanlators: Set<String>) {
        viewModelScope.launch(ioDispatcher) {
            val success = successState ?: return@launch
            mangaInfoInteractor.setExcludedScanlators(success.manga.id, excludedScanlators)
            updateState { state ->
                val current = state as? State.Success ?: return@updateState state
                current.copy(excludedScanlators = excludedScanlators)
            }
        }
    }

    private fun updateSelection(transform: (PersistentSet<Long>, State.Success) -> PersistentSet<Long>) {
        updateState { state ->
            val success = state as? State.Success ?: return@updateState state
            val newSelection = transform(success.selectedChapterIds, success)
            success.copy(
                selectedChapterIds = newSelection,
                isAnySelected = newSelection.isNotEmpty(),
                chapterListItems = success.chapterListItems.map { item ->
                    if (item is ChapterList.Item) {
                        item.copy(selected = item.id in newSelection)
                    } else {
                        item
                    }
                },
            )
        }
    }

    private fun List<Chapter>.toChapterListItems(
        manga: Manga,
        queue: List<Download>,
        selectedIds: PersistentSet<Long>,
    ): List<ChapterList> {
        val items = map { chapter ->
            val download = queue.find { it.chapter.id == chapter.id }
            ChapterList.Item(
                chapter = chapter.toUiItem(),
                downloadState = (
                    download?.status ?: if (
                        downloadManager.isChapterDownloaded(
                            chapter.name,
                            chapter.scanlator,
                            chapter.url,
                            manga.title,
                            manga.source,
                        )
                    ) {
                        Download.State.DOWNLOADED
                    } else {
                        Download.State.NOT_DOWNLOADED
                    }
                    ).toUiState(),
                downloadProgress = download?.progress ?: 0,
                selected = chapter.id in selectedIds,
            )
        }

        return items.insertSeparators { before, after ->
            // Detect gaps in chapter numbering and insert a missing count indicator
            if (before != null && after != null) {
                val beforeNum = before.chapter.chapterNumber
                val afterNum = after.chapter.chapterNumber
                if (beforeNum > 0 && afterNum > 0) {
                    val diff = (beforeNum - afterNum).toInt() - 1
                    if (diff > 0) {
                        val uniqueId = -(
                            (before.chapter.id * 31L + after.chapter.id).let {
                                if (it == Long.MIN_VALUE) 1L else kotlin.math.abs(it)
                            }.coerceAtLeast(1L)
                            )
                        ChapterList.MissingCount(id = uniqueId, count = diff)
                    } else {
                        null
                    }
                } else {
                    null
                }
            } else {
                null
            }
        }
    }

    fun getNextUnreadChapter(): Chapter? {
        val success = successState ?: return null
        return success.chapterListItems.filterIsInstance<ChapterList.Item>().getNextUnread(success.manga)
    }

    private fun List<ChapterList.Item>.getNextUnread(manga: Manga): Chapter? {
        // 1. Prioritize chapter currently in-progress (started reading but not finished)
        val inProgress = if (manga.sortDescending()) {
            findLast { !it.chapter.read && it.chapter.lastPageRead > 0 }
        } else {
            find { !it.chapter.read && it.chapter.lastPageRead > 0 }
        }
        if (inProgress != null) {
            return domainChapters[inProgress.chapter.id]
        }

        // 2. Otherwise start from the oldest unread chapter in reading order
        return (
            if (manga.sortDescending()) {
                findLast { !it.chapter.read }
            } else {
                find { !it.chapter.read }
            }
            )?.let { domainChapters[it.chapter.id] }
    }

    @Immutable
    sealed class State {
        @Immutable
        data object Loading : State()

        @Immutable
        data class Success(
            val manga: Manga,
            val mangaUi: MangaUiItem,
            val source: SourceGateway,
            val chapters: List<Chapter> = emptyList(),
            val domainChapters: Map<Long, Chapter> = emptyMap(),
            val chapterListItems: List<ChapterList> = emptyList(),
            val selectedChapterIds: PersistentSet<Long> = persistentSetOf(),
            val isAnySelected: Boolean = false,
            val filterActive: Boolean = false,
            val scanlatorFilterActive: Boolean = false,
            val availableScanlators: Set<String> = emptySet(),
            val excludedScanlators: Set<String> = emptySet(),
            val isRefreshingData: Boolean = false,
            val isJellyfinLinked: Boolean = false,
            val isUpdateIntervalEnabled: Boolean = false,
            val trackingCount: Int = 0,
            val metadataSourceName: String? = null,
            val jellyfinServerUrl: String? = null,
            val imagesInDescription: Boolean = false,
            val isFromSource: Boolean = false,
            val chapterSwipeStartAction: LibraryPreferences.ChapterSwipeAction =
                LibraryPreferences.ChapterSwipeAction.ToggleRead,
            val chapterSwipeEndAction: LibraryPreferences.ChapterSwipeAction =
                LibraryPreferences.ChapterSwipeAction.ToggleBookmark,
            val dialog: Dialog? = null,
            val hasLoggedInTrackers: Boolean = false,
        ) : State()
    }

    @Immutable
    sealed interface Dialog {
        @Immutable
        data object SettingsSheet : Dialog

        @Immutable
        data object TrackSheet : Dialog

        @Immutable
        data object FullCover : Dialog

        @Immutable
        data object EditMetadata : Dialog

        @Immutable
        data class ChangeCategory(
            val manga: MangaUiItem,
            val initialSelection: List<CheckboxState<Category>>,
        ) : Dialog

        @Immutable
        data class DuplicateManga(val duplicates: List<DuplicateMangaUiItem>) : Dialog

        @Immutable
        data class DeleteChapters(val chapters: List<ChapterUiItem>) : Dialog

        @Immutable
        data class Migrate(val current: Manga, val target: Manga) : Dialog

        @Immutable
        data class SetFetchInterval(val manga: MangaUiItem) : Dialog

        @Immutable
        data class ShareRecommendation(
            val manga: MangaUiItem,
            val readChapters: Int,
            val totalChapters: Int,
            val score: Double?,
            val url: String?,
        ) : Dialog
    }
}

@Immutable
sealed class ChapterList {
    abstract val id: Long

    @Immutable
    data class Item(
        val chapter: ChapterUiItem,
        val downloadState: ChapterDownloadState = ChapterDownloadState.NOT_DOWNLOADED,
        val downloadProgress: Int = 0,
        val selected: Boolean = false,
    ) : ChapterList() {
        override val id: Long = chapter.id
    }

    @Immutable
    data class MissingCount(
        override val id: Long,
        val count: Int,
    ) : ChapterList()
}
