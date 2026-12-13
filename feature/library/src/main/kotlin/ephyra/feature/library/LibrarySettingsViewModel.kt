package ephyra.feature.library

import androidx.compose.runtime.Immutable
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import ephyra.core.common.preference.Preference
import ephyra.core.common.preference.TriState
import ephyra.core.common.preference.getAndSet
import ephyra.domain.base.BasePreferences
import ephyra.domain.category.interactor.SetDisplayMode
import ephyra.domain.category.interactor.SetSortModeForCategory
import ephyra.domain.category.model.Category
import ephyra.domain.library.model.LibraryDisplayMode
import ephyra.domain.library.model.LibrarySort
import ephyra.domain.library.service.LibraryPreferences
import ephyra.domain.track.service.Tracker
import ephyra.domain.track.service.TrackerManager
import ephyra.presentation.core.udf.BaseUdfViewModel
import ephyra.presentation.core.ui.AppInfo
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds

@HiltViewModel
class LibrarySettingsViewModel @Inject constructor(
    private val basePreferences: BasePreferences,
    private val libPreferences: LibraryPreferences,
    private val setDisplayMode: SetDisplayMode,
    private val setSortModeForCategory: SetSortModeForCategory,
    trackerManager: TrackerManager,
    val appInfo: AppInfo,
) : BaseUdfViewModel<LibrarySettingsViewModel.State, LibrarySettingsScreenEvent, Nothing>(State()) {

    val trackersFlow: StateFlow<List<Tracker>> = trackerManager.loggedInTrackersFlow()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5.seconds.inWholeMilliseconds),
            initialValue = emptyList(),
        )

    private val _settingsState = MutableStateFlow(
        LibrarySettingsState(
            filterDownloaded = libPreferences.filterDownloaded().getSync(),
            filterUnread = libPreferences.filterUnread().getSync(),
            filterStarted = libPreferences.filterStarted().getSync(),
            filterBookmarked = libPreferences.filterBookmarked().getSync(),
            filterCompleted = libPreferences.filterCompleted().getSync(),
            filterSourceHealthDead = libPreferences.filterSourceHealthDead().getSync(),
            filterContentTypeManga = libPreferences.filterContentTypeManga().getSync(),
            filterIntervalCustom = libPreferences.filterIntervalCustom().getSync(),
            filterTracking = emptyMap(),
            downloadedOnly = basePreferences.downloadedOnly().getSync(),
            autoUpdateMangaRestrictions = libPreferences.autoUpdateMangaRestrictions().getSync(),
            displayMode = libPreferences.displayMode().getSync(),
            portraitColumns = libPreferences.portraitColumns().getSync(),
            landscapeColumns = libPreferences.landscapeColumns().getSync(),
            downloadBadge = libPreferences.downloadBadge().getSync(),
            unreadBadge = libPreferences.unreadBadge().getSync(),
            localBadge = libPreferences.localBadge().getSync(),
            languageBadge = libPreferences.languageBadge().getSync(),
            showContinueReadingButton = libPreferences.showContinueReadingButton().getSync(),
            categoryTabs = libPreferences.categoryTabs().getSync(),
            categoryNumberOfItems = libPreferences.categoryNumberOfItems().getSync(),
            loggedInTrackers = persistentListOf(),
        ),
    )
    val settingsState: StateFlow<LibrarySettingsState> = _settingsState.asStateFlow()

    init {
        libPreferences.filterDownloaded().changes()
            .onEach { _settingsState.update { s -> s.copy(filterDownloaded = it) } }.launchIn(viewModelScope)
        libPreferences.filterUnread().changes()
            .onEach { _settingsState.update { s -> s.copy(filterUnread = it) } }.launchIn(viewModelScope)
        libPreferences.filterStarted().changes()
            .onEach { s -> _settingsState.update { st -> st.copy(filterStarted = s) } }.launchIn(viewModelScope)
        libPreferences.filterBookmarked().changes()
            .onEach { _settingsState.update { s -> s.copy(filterBookmarked = it) } }.launchIn(viewModelScope)
        libPreferences.filterCompleted().changes()
            .onEach { _settingsState.update { s -> s.copy(filterCompleted = it) } }.launchIn(viewModelScope)
        libPreferences.filterSourceHealthDead().changes()
            .onEach { _settingsState.update { s -> s.copy(filterSourceHealthDead = it) } }.launchIn(viewModelScope)
        libPreferences.filterContentTypeManga().changes()
            .onEach { _settingsState.update { s -> s.copy(filterContentTypeManga = it) } }.launchIn(viewModelScope)
        libPreferences.filterIntervalCustom().changes()
            .onEach { _settingsState.update { s -> s.copy(filterIntervalCustom = it) } }.launchIn(viewModelScope)
        basePreferences.downloadedOnly().changes()
            .onEach { _settingsState.update { s -> s.copy(downloadedOnly = it) } }.launchIn(viewModelScope)
        libPreferences.autoUpdateMangaRestrictions().changes()
            .onEach { _settingsState.update { s -> s.copy(autoUpdateMangaRestrictions = it) } }.launchIn(viewModelScope)
        libPreferences.displayMode().changes()
            .onEach { _settingsState.update { s -> s.copy(displayMode = it) } }.launchIn(viewModelScope)
        libPreferences.portraitColumns().changes()
            .onEach { _settingsState.update { s -> s.copy(portraitColumns = it) } }.launchIn(viewModelScope)
        libPreferences.landscapeColumns().changes()
            .onEach { _settingsState.update { s -> s.copy(landscapeColumns = it) } }.launchIn(viewModelScope)
        libPreferences.downloadBadge().changes()
            .onEach { _settingsState.update { s -> s.copy(downloadBadge = it) } }.launchIn(viewModelScope)
        libPreferences.unreadBadge().changes()
            .onEach { _settingsState.update { s -> s.copy(unreadBadge = it) } }.launchIn(viewModelScope)
        libPreferences.localBadge().changes()
            .onEach { _settingsState.update { s -> s.copy(localBadge = it) } }.launchIn(viewModelScope)
        libPreferences.languageBadge().changes()
            .onEach { _settingsState.update { s -> s.copy(languageBadge = it) } }.launchIn(viewModelScope)
        libPreferences.showContinueReadingButton().changes()
            .onEach { _settingsState.update { s -> s.copy(showContinueReadingButton = it) } }.launchIn(viewModelScope)
        libPreferences.categoryTabs().changes()
            .onEach { _settingsState.update { s -> s.copy(categoryTabs = it) } }.launchIn(viewModelScope)
        libPreferences.categoryNumberOfItems().changes()
            .onEach { _settingsState.update { s -> s.copy(categoryNumberOfItems = it) } }.launchIn(viewModelScope)
        // Per-tracker filters are dynamic: rebind a collector for each logged-in tracker.
        trackerManager.loggedInTrackersFlow().distinctUntilChanged()
            .onEach { trackers ->
                _settingsState.update { s -> s.copy(loggedInTrackers = trackers.toPersistentList()) }
                trackers.forEach { tracker ->
                    libPreferences.filterTracking(tracker.id.toInt()).changes()
                        .onEach { value ->
                            _settingsState.update { s ->
                                s.copy(
                                    filterTracking =
                                    s.filterTracking + (tracker.id.toInt() to value),
                                )
                            }
                        }.launchIn(viewModelScope)
                }
            }.launchIn(viewModelScope)
    }

    override fun onEvent(event: LibrarySettingsScreenEvent) {
        when (event) {
            is LibrarySettingsScreenEvent.ToggleFilter -> toggleFilter(event.filter)
            is LibrarySettingsScreenEvent.ToggleTracker -> toggleTracker(event.id)
            is LibrarySettingsScreenEvent.ToggleBadge -> toggleBadge(event.badge)
            is LibrarySettingsScreenEvent.SetColumns -> setColumns(event.value, event.landscape)
            is LibrarySettingsScreenEvent.SetDisplayMode -> setDisplayMode(event.mode)
            is LibrarySettingsScreenEvent.SetSort -> setSort(event.category, event.mode, event.direction)
        }
    }

    private fun toggleFilter(filter: LibraryFilter) {
        viewModelScope.launch { preferenceFor(filter).getAndSet { it.next() } }
    }

    private fun preferenceFor(filter: LibraryFilter): Preference<TriState> = when (filter) {
        LibraryFilter.DOWNLOADED -> libPreferences.filterDownloaded()
        LibraryFilter.UNREAD -> libPreferences.filterUnread()
        LibraryFilter.STARTED -> libPreferences.filterStarted()
        LibraryFilter.BOOKMARKED -> libPreferences.filterBookmarked()
        LibraryFilter.COMPLETED -> libPreferences.filterCompleted()
        LibraryFilter.SOURCE_HEALTH_DEAD -> libPreferences.filterSourceHealthDead()
        LibraryFilter.CONTENT_TYPE_MANGA -> libPreferences.filterContentTypeManga()
        LibraryFilter.INTERVAL_CUSTOM -> libPreferences.filterIntervalCustom()
    }

    private fun toggleTracker(id: Int) {
        viewModelScope.launch { libPreferences.filterTracking(id).getAndSet { it.next() } }
    }

    private fun toggleBadge(badge: LibraryBadge) {
        viewModelScope.launch { preferenceForBadge(badge).getAndSet { !it } }
    }

    private fun preferenceForBadge(badge: LibraryBadge): Preference<Boolean> = when (badge) {
        LibraryBadge.DOWNLOAD -> libPreferences.downloadBadge()
        LibraryBadge.UNREAD -> libPreferences.unreadBadge()
        LibraryBadge.LOCAL -> libPreferences.localBadge()
        LibraryBadge.LANGUAGE -> libPreferences.languageBadge()
        LibraryBadge.CONTINUE_READING -> libPreferences.showContinueReadingButton()
        LibraryBadge.CATEGORY_TABS -> libPreferences.categoryTabs()
        LibraryBadge.CATEGORY_ITEM_COUNT -> libPreferences.categoryNumberOfItems()
    }

    private fun setColumns(value: Int, landscape: Boolean) {
        viewModelScope.launch {
            if (landscape) libPreferences.landscapeColumns().set(value) else libPreferences.portraitColumns().set(value)
        }
    }

    private fun setDisplayMode(mode: LibraryDisplayMode) {
        setDisplayMode.await(mode)
    }

    private fun setSort(category: Category?, mode: LibrarySort.Type, direction: LibrarySort.Direction) {
        viewModelScope.launch { setSortModeForCategory.await(category, mode, direction) }
    }

    @Immutable
    data class State(
        val loggedInTrackers: ImmutableList<Tracker> = persistentListOf(),
    )
}

/** Immutable snapshot of every library preference the settings dialog renders. */
data class LibrarySettingsState(
    val filterDownloaded: TriState,
    val filterUnread: TriState,
    val filterStarted: TriState,
    val filterBookmarked: TriState,
    val filterCompleted: TriState,
    val filterSourceHealthDead: TriState,
    val filterContentTypeManga: TriState,
    val filterIntervalCustom: TriState,
    val filterTracking: Map<Int, TriState>,
    val downloadedOnly: Boolean,
    val autoUpdateMangaRestrictions: Set<String>,
    val displayMode: LibraryDisplayMode,
    val portraitColumns: Int,
    val landscapeColumns: Int,
    val downloadBadge: Boolean,
    val unreadBadge: Boolean,
    val localBadge: Boolean,
    val languageBadge: Boolean,
    val showContinueReadingButton: Boolean,
    val categoryTabs: Boolean,
    val categoryNumberOfItems: Boolean,
    val loggedInTrackers: ImmutableList<Tracker>,
)
