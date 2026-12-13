package ephyra.feature.updates

import androidx.compose.runtime.Immutable
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import ephyra.core.common.preference.Preference
import ephyra.core.common.preference.TriState
import ephyra.core.common.preference.getAndSet
import ephyra.domain.updates.service.UpdatesPreferences
import ephyra.presentation.core.udf.BaseUdfViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class UpdatesSettingsViewModel @Inject constructor(
    private val preferences: UpdatesPreferences,
) : BaseUdfViewModel<UpdatesSettingsViewModel.State, UpdatesSettingsScreenEvent, Nothing>(State) {

    private val _settingsState = MutableStateFlow(
        UpdatesSettingsState(
            filterDownloaded = preferences.filterDownloaded().getSync(),
            filterUnread = preferences.filterUnread().getSync(),
            filterStarted = preferences.filterStarted().getSync(),
            filterBookmarked = preferences.filterBookmarked().getSync(),
            filterExcludedScanlators = preferences.filterExcludedScanlators().getSync(),
        ),
    )
    val settingsState: StateFlow<UpdatesSettingsState> = _settingsState.asStateFlow()

    init {
        preferences.filterDownloaded().changes()
            .onEach { _settingsState.update { s -> s.copy(filterDownloaded = it) } }.launchIn(viewModelScope)
        preferences.filterUnread().changes()
            .onEach { _settingsState.update { s -> s.copy(filterUnread = it) } }.launchIn(viewModelScope)
        preferences.filterStarted().changes()
            .onEach { _settingsState.update { s -> s.copy(filterStarted = it) } }.launchIn(viewModelScope)
        preferences.filterBookmarked().changes()
            .onEach { _settingsState.update { s -> s.copy(filterBookmarked = it) } }.launchIn(viewModelScope)
        preferences.filterExcludedScanlators().changes()
            .onEach { _settingsState.update { s -> s.copy(filterExcludedScanlators = it) } }.launchIn(viewModelScope)
    }

    override fun onEvent(event: UpdatesSettingsScreenEvent) {
        when (event) {
            is UpdatesSettingsScreenEvent.ToggleFilter -> toggleFilter(event.filter)
            UpdatesSettingsScreenEvent.ToggleExcludedScanlators -> toggleExcludedScanlators()
        }
    }

    private fun toggleFilter(filter: UpdatesFilter) {
        viewModelScope.launch { preferenceFor(filter).getAndSet { it.next() } }
    }

    private fun preferenceFor(filter: UpdatesFilter): Preference<TriState> = when (filter) {
        UpdatesFilter.DOWNLOADED -> preferences.filterDownloaded()
        UpdatesFilter.UNREAD -> preferences.filterUnread()
        UpdatesFilter.STARTED -> preferences.filterStarted()
        UpdatesFilter.BOOKMARKED -> preferences.filterBookmarked()
    }

    private fun toggleExcludedScanlators() {
        viewModelScope.launch {
            val pref = preferences.filterExcludedScanlators()
            pref.set(!pref.get())
        }
    }

    @Immutable
    data object State
}

/** Immutable snapshot of every updates preference the filter dialog renders. */
data class UpdatesSettingsState(
    val filterDownloaded: TriState,
    val filterUnread: TriState,
    val filterStarted: TriState,
    val filterBookmarked: TriState,
    val filterExcludedScanlators: Boolean,
)
