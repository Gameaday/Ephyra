package ephyra.feature.updates

import androidx.compose.runtime.Immutable
import androidx.compose.ui.util.fastFilter
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import ephyra.core.common.di.IoDispatcher
import ephyra.core.common.preference.TriState
import ephyra.core.common.util.addOrRemove
import ephyra.core.common.util.insertSeparators
import ephyra.core.common.util.lang.launchNonCancellable
import ephyra.core.common.util.lang.toLocalDate
import ephyra.core.common.util.system.logcat
import ephyra.core.download.DownloadCache
import ephyra.domain.chapter.interactor.GetChapter
import ephyra.domain.chapter.interactor.SetReadStatus
import ephyra.domain.chapter.interactor.UpdateChapter
import ephyra.domain.chapter.model.ChapterUpdate
import ephyra.domain.download.model.Download
import ephyra.domain.download.service.DownloadManager
import ephyra.domain.library.service.LibraryPreferences
import ephyra.domain.library.service.LibraryUpdateScheduler
import ephyra.domain.manga.interactor.GetManga
import ephyra.domain.manga.model.MangaCover
import ephyra.domain.manga.model.applyFilter
import ephyra.domain.source.service.SourceManager
import ephyra.domain.updates.interactor.GetUpdates
import ephyra.domain.updates.model.UpdatesWithRelations
import ephyra.domain.updates.service.UpdatesPreferences
import ephyra.feature.manga.ChapterDownloadState
import ephyra.feature.manga.presentation.components.ChapterDownloadAction
import ephyra.feature.manga.toUiState
import ephyra.presentation.core.udf.BaseUdfViewModel
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.mutate
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import logcat.LogPriority
import java.time.ZonedDateTime
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class UpdatesViewModel @Inject constructor(
    private val sourceManager: SourceManager,
    private val downloadManager: DownloadManager,
    private val downloadCache: DownloadCache,
    private val updateChapter: UpdateChapter,
    private val setReadStatus: SetReadStatus,
    private val getUpdates: GetUpdates,
    private val getManga: GetManga,
    private val getChapter: GetChapter,
    private val libraryPreferences: LibraryPreferences,
    private val updatesPreferences: UpdatesPreferences,
    private val libraryUpdateScheduler: LibraryUpdateScheduler,
    // Injectable so a test can drive this on its own scheduler. `launchIO` is `launch(IO)`, a real
    // thread pool that `Dispatchers.setMain` and `advanceUntilIdle()` cannot reach, so a test could
    // only race it or sleep. Production is unchanged: `@IoDispatcher` binds `Dispatchers.IO`.
    // See `InjectableViewModelDispatcherTest` and `AboutViewModel.updateCheckDispatcher`.
    @IoDispatcher
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : BaseUdfViewModel<UpdatesViewModel.State, UpdatesScreenEvent, UpdatesViewModel.Effect>(State()) {

    val lastUpdated: Long
        get() = currentState.lastUpdated

    // First and last selected index in list
    private val selectedPositions: Array<Int> = arrayOf(-1, -1)
    private val selectedChapterIds: HashSet<Long> = HashSet()

    init {
        libraryPreferences.lastUpdatedTimestamp().changes()
            .onEach { timestamp -> updateState { it.copy(lastUpdated = timestamp) } }
            .launchIn(viewModelScope)

        viewModelScope.launch(ioDispatcher) {
            // Set date limit for recent chapters
            val limit = ZonedDateTime.now().minusMonths(3).toInstant()

            combine(
                // needed for SQL filters (unread, started, bookmarked, etc)
                getUpdatesItemPreferenceFlow()
                    .distinctUntilChanged()
                    .flatMapLatest {
                        getUpdates.subscribe(
                            limit,
                            unread = it.filterUnread.toBooleanOrNull(),
                            started = it.filterStarted.toBooleanOrNull(),
                            bookmarked = it.filterBookmarked.toBooleanOrNull(),
                            hideExcludedScanlators = it.filterExcludedScanlators,
                            libraryOnly = true,
                        ).distinctUntilChanged()
                    },
                downloadCache.changes,
                downloadManager.queueState,
                // needed for Kotlin filters (downloaded)
                getUpdatesItemPreferenceFlow().distinctUntilChanged { old, new ->
                    old.filterDownloaded == new.filterDownloaded
                },
            ) { updates, _, _, itemPreferences ->
                updates
                    .toUpdateItems()
                    .applyFilters(itemPreferences)
                    .toPersistentList()
            }
                .collectLatest { updateItems ->
                    updateState {
                        it.copy(
                            isLoading = false,
                            items = updateItems,
                        )
                    }
                }
        }

        viewModelScope.launch(ioDispatcher) {
            merge(downloadManager.statusFlow(), downloadManager.progressFlow())
                .catch { logcat(LogPriority.ERROR, it) }
                .collect(this@UpdatesViewModel::updateDownloadState)
        }

        getUpdatesItemPreferenceFlow()
            .map { prefs ->
                listOf(
                    prefs.filterUnread,
                    prefs.filterDownloaded,
                    prefs.filterStarted,
                    prefs.filterBookmarked,
                )
                    .any { it != TriState.DISABLED }
            }
            .distinctUntilChanged()
            .onEach {
                updateState { state ->
                    state.copy(hasActiveFilters = it)
                }
            }
            .launchIn(viewModelScope)
    }

    private fun List<UpdatesItem>.applyFilters(
        preferences: ItemPreferences,
    ): List<UpdatesItem> {
        val filterDownloaded = preferences.filterDownloaded

        val filterFnDownloaded: (UpdatesItem) -> Boolean = {
            applyFilter(filterDownloaded) {
                it.downloadStateProvider() == ChapterDownloadState.DOWNLOADED
            }
        }

        return fastFilter {
            filterFnDownloaded(it)
        }
    }

    /**
     * Maps rows to display items.
     *
     * **Cover interning happens here, for the same reason as `HistoryViewModel`.** The mapper builds
     * one `MangaCover` per row, so a series with 50 updates arrived as 50 equal-but-distinct
     * instances. `MangaCover` is a `data class` — `equals()`-equal but not identical — and
     * `MangaCover.kt` does `remember(data, isSharedElement) { ImageRequest... }`, keyed on the
     * instance. Fifty distinct instances therefore build fifty requests for one cover.
     *
     * Collapsing them to one instance per `mangaId` means every row of a series shares a single
     * `remember` entry and a single in-flight request. This is the case that motivated the change:
     * the updates list is exactly where one series legitimately contributes many rows.
     */
    private fun List<UpdatesWithRelations>.toUpdateItems(): List<UpdatesItem> =
        withInternedCovers().map { update ->
            val activeDownload = downloadManager.getQueuedDownloadOrNull(update.chapterId)
            val downloaded = downloadManager.isChapterDownloaded(
                update.chapterName,
                update.scanlator,
                update.chapterUrl,
                update.mangaTitle,
                update.sourceId,
            )
            val downloadState = (
                when {
                    activeDownload != null -> activeDownload.status
                    downloaded -> Download.State.DOWNLOADED
                    else -> Download.State.NOT_DOWNLOADED
                }
                ).toUiState()
            UpdatesItem(
                update = update,
                downloadStateProvider = { downloadState },
                downloadProgressProvider = { activeDownload?.progress ?: 0 },
                selected = update.chapterId in selectedChapterIds,
            )
        }

    // â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€
    // UDF entry-point: all UI interactions are routed through this single method
    // â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

    override fun onEvent(event: UpdatesScreenEvent) {
        when (event) {
            is UpdatesScreenEvent.UpdateLibrary -> updateLibrary()
            is UpdatesScreenEvent.DownloadChapters -> downloadChapters(event.items, event.action)
            is UpdatesScreenEvent.MarkUpdatesRead -> markUpdatesRead(event.updates, event.read)
            is UpdatesScreenEvent.BookmarkUpdates -> bookmarkUpdates(event.updates, event.bookmark)
            is UpdatesScreenEvent.DeleteChapters -> deleteChapters(event.items)
            is UpdatesScreenEvent.ShowConfirmDeleteChapters -> showConfirmDeleteChapters(event.items)
            is UpdatesScreenEvent.ToggleSelection ->
                toggleSelection(event.item, event.selected, event.fromLongPress)
            is UpdatesScreenEvent.ToggleAllSelection -> toggleAllSelection(event.selected)
            is UpdatesScreenEvent.InvertSelection -> invertSelection()
            is UpdatesScreenEvent.SetDialog -> setDialog(event.dialog)
            is UpdatesScreenEvent.ResetNewUpdatesCount -> resetNewUpdatesCount()
            is UpdatesScreenEvent.ShowFilterDialog -> showFilterDialog()
            is UpdatesScreenEvent.ToggleSeriesExpanded -> toggleSeriesExpanded(event.mangaId)
        }
    }

    /**
     * Toggles whether a stacked series shows its older updates.
     *
     * Presentational: `getUiModel()` re-derives the grouping from the items already in state, so this
     * never refetches. Mirrors `HistoryViewModel`'s handler so both lists behave identically.
     */
    private fun toggleSeriesExpanded(mangaId: Long) {
        updateState { state ->
            state.copy(
                expandedSeriesIds = if (mangaId in state.expandedSeriesIds) {
                    state.expandedSeriesIds - mangaId
                } else {
                    state.expandedSeriesIds + mangaId
                },
            )
        }
    }

    // â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€
    // Private business logic — not part of the public API
    // â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€

    private fun updateLibrary(): Boolean {
        val started = libraryUpdateScheduler.startNow()
        if (started) {
            updateState { it.copy(isLibraryUpdating = true) }
            viewModelScope.launch {
                delay(1.seconds)
                updateState { it.copy(isLibraryUpdating = false) }
            }
        }
        emitEffect(Effect.LibraryUpdateTriggered(started))
        return started
    }

    /**
     * Update status of chapters.
     *
     * @param download download object containing progress.
     */
    private fun updateDownloadState(download: Download) {
        updateState { state ->
            val newItems = state.items.mutate { list ->
                val modifiedIndex = list.indexOfFirst { it.update.chapterId == download.chapter.id }
                if (modifiedIndex < 0) return@mutate

                val item = list[modifiedIndex]
                list[modifiedIndex] = item.copy(
                    downloadStateProvider = { download.status.toUiState() },
                    downloadProgressProvider = { download.progress },
                )
            }
            state.copy(items = newItems)
        }
    }

    private fun downloadChapters(items: List<UpdatesItem>, action: ChapterDownloadAction) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            when (action) {
                ChapterDownloadAction.START -> {
                    downloadChapters(items)
                    if (items.any { it.downloadStateProvider() == ChapterDownloadState.ERROR }) {
                        downloadManager.startDownloads()
                    }
                }

                ChapterDownloadAction.START_NOW -> {
                    val chapterId = items.singleOrNull()?.update?.chapterId ?: return@launch
                    startDownloadingNow(chapterId)
                }

                ChapterDownloadAction.CANCEL -> {
                    val chapterId = items.singleOrNull()?.update?.chapterId ?: return@launch
                    cancelDownload(chapterId)
                }

                ChapterDownloadAction.DELETE -> {
                    deleteChapters(items)
                }
            }
            toggleAllSelection(false)
        }
    }

    private suspend fun startDownloadingNow(chapterId: Long) {
        downloadManager.startDownloadNow(chapterId)
    }

    private fun cancelDownload(chapterId: Long) {
        val activeDownload = downloadManager.getQueuedDownloadOrNull(chapterId) ?: return
        downloadManager.cancelQueuedDownloads(listOf(activeDownload))
        updateDownloadState(activeDownload.apply { status = Download.State.NOT_DOWNLOADED })
    }

    /**
     * Mark the selected updates list as read/unread.
     * @param updates the list of selected updates.
     * @param read whether to mark chapters as read or unread.
     */
    private fun markUpdatesRead(updates: List<UpdatesItem>, read: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            setReadStatus.await(
                read = read,
                chapters = updates
                    .mapNotNull { getChapter.await(it.update.chapterId) }
                    .toTypedArray(),
            )
        }
        toggleAllSelection(false)
    }

    /**
     * Bookmarks the given list of chapters.
     * @param updates the list of chapters to bookmark.
     */
    private fun bookmarkUpdates(updates: List<UpdatesItem>, bookmark: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            updates
                .filterNot { it.update.bookmark == bookmark }
                .map { ChapterUpdate(id = it.update.chapterId, bookmark = bookmark) }
                .let { updateChapter.awaitAll(it) }
        }
        toggleAllSelection(false)
    }

    /**
     * Downloads the given list of chapters with the manager.
     * @param updatesItem the list of chapters to download.
     */
    private fun downloadChapters(updatesItem: List<UpdatesItem>) {
        viewModelScope.launchNonCancellable {
            val groupedUpdates = updatesItem.groupBy { it.update.mangaId }.values
            for (updates in groupedUpdates) {
                val mangaId = updates.first().update.mangaId
                val manga = getManga.await(mangaId) ?: continue
                // Don't download if source isn't available
                sourceManager.get(manga.source) ?: continue
                val chapters = updates.mapNotNull { getChapter.await(it.update.chapterId) }
                downloadManager.downloadChapters(manga, chapters)
            }
        }
    }

    /**
     * Delete selected chapters
     *
     * @param updatesItem list of chapters
     */
    private fun deleteChapters(updatesItem: List<UpdatesItem>) {
        viewModelScope.launchNonCancellable {
            updatesItem
                .groupBy { it.update.mangaId }
                .entries
                .forEach { (mangaId, updates) ->
                    val manga = getManga.await(mangaId) ?: return@forEach
                    val source = sourceManager.get(manga.source) ?: return@forEach
                    val chapters = updates.mapNotNull { getChapter.await(it.update.chapterId) }
                    downloadManager.deleteChapters(chapters, manga, source)
                }
        }
        toggleAllSelection(false)
    }

    private fun showConfirmDeleteChapters(updatesItem: List<UpdatesItem>) {
        setDialog(Dialog.DeleteConfirmation(updatesItem))
    }

    private fun toggleSelection(
        item: UpdatesItem,
        selected: Boolean,
        fromLongPress: Boolean = false,
    ) {
        updateState { state ->
            val newItems = state.items.toMutableList().apply {
                val selectedIndex = indexOfFirst { it.update.chapterId == item.update.chapterId }
                if (selectedIndex < 0) return@apply

                val selectedItem = get(selectedIndex)
                if (selectedItem.selected == selected) return@apply

                val firstSelection = none { it.selected }
                set(selectedIndex, selectedItem.copy(selected = selected))
                selectedChapterIds.addOrRemove(item.update.chapterId, selected)

                if (selected && fromLongPress) {
                    if (firstSelection) {
                        selectedPositions[0] = selectedIndex
                        selectedPositions[1] = selectedIndex
                    } else {
                        // Try to select the items in-between when possible
                        val range: IntRange
                        if (selectedIndex < selectedPositions[0]) {
                            range = selectedIndex + 1..<selectedPositions[0]
                            selectedPositions[0] = selectedIndex
                        } else if (selectedIndex > selectedPositions[1]) {
                            range = (selectedPositions[1] + 1)..<selectedIndex
                            selectedPositions[1] = selectedIndex
                        } else {
                            // Just select itself
                            range = IntRange.EMPTY
                        }

                        range.forEach {
                            val inbetweenItem = get(it)
                            if (!inbetweenItem.selected) {
                                selectedChapterIds.add(inbetweenItem.update.chapterId)
                                set(it, inbetweenItem.copy(selected = true))
                            }
                        }
                    }
                } else if (!fromLongPress) {
                    if (!selected) {
                        if (selectedIndex == selectedPositions[0]) {
                            selectedPositions[0] = indexOfFirst { it.selected }
                        } else if (selectedIndex == selectedPositions[1]) {
                            selectedPositions[1] = indexOfLast { it.selected }
                        }
                    } else {
                        if (selectedIndex < selectedPositions[0]) {
                            selectedPositions[0] = selectedIndex
                        } else if (selectedIndex > selectedPositions[1]) {
                            selectedPositions[1] = selectedIndex
                        }
                    }
                }
            }
            state.copy(items = newItems.toPersistentList())
        }
    }

    private fun toggleAllSelection(selected: Boolean) {
        updateState { state ->
            val newItems = state.items.map {
                selectedChapterIds.addOrRemove(it.update.chapterId, selected)
                it.copy(selected = selected)
            }
            state.copy(items = newItems.toPersistentList())
        }

        selectedPositions[0] = -1
        selectedPositions[1] = -1
    }

    private fun invertSelection() {
        updateState { state ->
            val newItems = state.items.map {
                selectedChapterIds.addOrRemove(it.update.chapterId, !it.selected)
                it.copy(selected = !it.selected)
            }
            state.copy(items = newItems.toPersistentList())
        }
        selectedPositions[0] = -1
        selectedPositions[1] = -1
    }

    private fun setDialog(dialog: Dialog?) {
        updateState { it.copy(dialog = dialog) }
    }

    private fun resetNewUpdatesCount() {
        libraryPreferences.newUpdatesCount().set(0)
    }

    private fun getUpdatesItemPreferenceFlow(): Flow<ItemPreferences> {
        return combine(
            updatesPreferences.filterDownloaded().changes(),
            updatesPreferences.filterUnread().changes(),
            updatesPreferences.filterStarted().changes(),
            updatesPreferences.filterBookmarked().changes(),
            updatesPreferences.filterExcludedScanlators().changes(),
        ) { downloaded, unread, started, bookmarked, excludedScanlators ->
            ItemPreferences(
                filterDownloaded = downloaded,
                filterUnread = unread,
                filterStarted = started,
                filterBookmarked = bookmarked,
                filterExcludedScanlators = excludedScanlators,
            )
        }
    }

    private fun showFilterDialog() {
        updateState { it.copy(dialog = Dialog.FilterSheet) }
    }

    @Immutable
    private data class ItemPreferences(
        val filterDownloaded: TriState,
        val filterUnread: TriState,
        val filterStarted: TriState,
        val filterBookmarked: TriState,
        val filterExcludedScanlators: Boolean,
    )

    @Immutable
    data class State(
        val isLoading: Boolean = true,
        val hasActiveFilters: Boolean = false,
        val isLibraryUpdating: Boolean = false,
        val items: PersistentList<UpdatesItem> = persistentListOf(),
        val dialog: Dialog? = null,
        val lastUpdated: Long = 0L,
        /**
         * Series whose stacked older updates are expanded, by `mangaId`.
         *
         * Presentational only. Membership is re-derived from [items] on every read, so it can name a
         * series that has scrolled out of the window; `getUiModel()` simply ignores unknown ids.
         */
        val expandedSeriesIds: Set<Long> = emptySet(),
    ) {
        val selected = items.filter { it.selected }
        val selectionMode = selected.isNotEmpty()

        /**
         * The rows the list renders, grouped by series.
         *
         * **Why group here.** `toUpdateItems()` already interns each series' cover to one instance,
         * but the *rows* were still one per chapter — so reading 50 chapters of one series meant 50
         * rows and 50 near‑identical covers. Stacking collapses that to one row plus an expand
         * toggle, which is what `HistoryUiModel.Series` already does for history.
         *
         * Grouping is by `mangaId` and the input is newest‑first, so the first of each group is its
         * most recent chapter and becomes the visible row. Series that appear once stay as plain
         * [UpdatesUiModel.Item]s — no expand affordance for a single update, which would be noise.
         *
         * Headers are inserted *after* grouping, so a stacked series is filed under the day of its
         * newest update rather than being split across days by its older chapters.
         */
        fun getUiModel(): List<UpdatesUiModel> {
            val grouped = items.groupBy { it.update.mangaId }.values.map { rows ->
                if (rows.size == 1) {
                    UpdatesUiModel.Item(rows.first())
                } else {
                    UpdatesUiModel.Series(latest = rows.first(), older = rows.drop(1))
                }
            }
            return grouped
                .insertSeparators { before, after ->
                    val beforeDate = dateOf(before)
                    val afterDate = dateOf(after)
                    when {
                        beforeDate != afterDate && afterDate != null -> UpdatesUiModel.Header(afterDate)
                        // Return null to avoid adding a separator between two items.
                        else -> null
                    }
                }
        }

        /**
         * The day a row is filed under, or null for a header.
         *
         * A stacked series is dated by its **newest** update, which is deliberate: the group lives
         * where the user last touched that series, exactly as `HistoryViewModel.representativeReadAt`
         * documents for the same situation. Its older chapters may span earlier days.
         */
        private fun dateOf(model: UpdatesUiModel?) = when (model) {
            null, is UpdatesUiModel.Header -> null
            is UpdatesUiModel.Item -> model.item.update.dateFetch.toLocalDate()
            is UpdatesUiModel.Series -> model.latest.update.dateFetch.toLocalDate()
        }
    }

    sealed interface Dialog {
        val toDelete: List<UpdatesItem>
        data class DeleteConfirmation(override val toDelete: List<UpdatesItem>) : Dialog
        data object FilterSheet : Dialog {
            override val toDelete: List<UpdatesItem> = emptyList()
        }
    }

    sealed interface Effect {
        data object InternalError : Effect
        data class LibraryUpdateTriggered(val started: Boolean) : Effect
    }
}

private fun TriState.toBooleanOrNull(): Boolean? {
    return when (this) {
        TriState.DISABLED -> null
        TriState.ENABLED_IS -> true
        TriState.ENABLED_NOT -> false
    }
}

@Immutable
data class UpdatesItem(
    val update: UpdatesWithRelations,
    val downloadStateProvider: () -> ChapterDownloadState,
    val downloadProgressProvider: () -> Int,
    val selected: Boolean = false,
)

/**
 * Rewrites every row so that all rows of one series carry the **same** `MangaCover` instance.
 *
 * **Why.** `MangaCover` is a `data class`, and the row mappers build one per row. So a series with
 * 50 updates arrived as 50 `equals()`-equal but *distinct* instances — and `MangaCover.kt` does
 * `remember(data, isSharedElement) { ImageRequest... }`, keyed on the instance. Fifty distinct
 * instances therefore build fifty `ImageRequest`s and issue fifty Coil requests for one cover.
 *
 * Coil dedupes the decoded *result* in its memory cache, so the waste is the duplicate request and
 * `remember` work rather than a second copy of the bitmap. That is exactly why this reads as
 * "some covers reload and some do not" rather than as a hard failure.
 *
 * **Why here and not in Coil.** This is where the "same series" relationship is already known: the
 * ViewModel has the rows, the mapper does not, and Coil has no concept of a series.
 *
 * **`internal` rather than `private`** so it is directly testable. As a private extension the only
 * way to reach it was through the `state` flow, and that flow cannot be driven in a unit test: it is
 * a `combine` of four sources, one of which is `downloadCache.changes` — a `SharedFlow` no test can
 * make emit — so `combine` never produces a value and `state.items` stays at its initial empty list
 * however `getUpdates` is stubbed. Asserting the mapping directly is both possible and more precise.
 */
internal fun List<UpdatesWithRelations>.withInternedCovers(): List<UpdatesWithRelations> {
    if (isEmpty()) return this
    // The first row of each series wins. Every row in a series carries an equal MangaCover (same id,
    // url, lastModified), so which one is chosen is immaterial -- sharing the *instance* is the point.
    val coverByMangaId = buildMap<Long, MangaCover> {
        this@withInternedCovers.forEach { row ->
            if (row.mangaId !in this) put(row.mangaId, row.coverData)
        }
    }
    return map { row -> row.copy(coverData = coverByMangaId.getValue(row.mangaId)) }
}
