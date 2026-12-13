package ephyra.feature.library.presentation

import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ephyra.core.common.preference.TriState
import ephyra.domain.category.model.Category
import ephyra.domain.library.model.LibraryDisplayMode
import ephyra.domain.library.model.LibrarySort
import ephyra.domain.library.model.sort
import ephyra.domain.library.service.LibraryPreferences
import ephyra.feature.library.LibraryBadge
import ephyra.feature.library.LibraryFilter
import ephyra.feature.library.LibrarySettingsScreenEvent
import ephyra.feature.library.LibrarySettingsViewModel
import ephyra.presentation.core.components.BaseSortItem
import ephyra.presentation.core.components.CheckboxItem
import ephyra.presentation.core.components.HeadingItem
import ephyra.presentation.core.components.SettingsChipRow
import ephyra.presentation.core.components.SliderItem
import ephyra.presentation.core.components.SortItem
import ephyra.presentation.core.components.TabbedDialog
import ephyra.presentation.core.components.TabbedDialogPaddings
import ephyra.presentation.core.components.TriStateItem
import ephyra.presentation.core.i18n.stringResource
import ephyra.presentation.core.ui.AppInfo
import kotlinx.collections.immutable.persistentListOf

@Composable
fun LibrarySettingsDialog(
    onDismissRequest: () -> Unit,
    ViewModel: LibrarySettingsViewModel,
    category: Category?,
    sort: LibrarySort,
) {
    TabbedDialog(
        onDismissRequest = onDismissRequest,
        tabTitles = persistentListOf(
            stringResource(ephyra.app.core.common.R.string.action_filter),
            stringResource(ephyra.app.core.common.R.string.action_sort),
            stringResource(ephyra.app.core.common.R.string.action_display),
        ),
    ) { page ->
        Column(
            modifier = Modifier
                .padding(vertical = TabbedDialogPaddings.Vertical)
                .verticalScroll(rememberScrollState()),
        ) {
            when (page) {
                0 -> FilterPage(
                    ViewModel = ViewModel,
                )

                1 -> SortPage(
                    category = category,
                    sort = sort,
                    ViewModel = ViewModel,
                )

                2 -> DisplayPage(
                    ViewModel = ViewModel,
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.FilterPage(
    ViewModel: LibrarySettingsViewModel,
) {
    val appInfo = ViewModel.appInfo
    val state by ViewModel.settingsState.collectAsStateWithLifecycle()

    TriStateItem(
        label = stringResource(ephyra.app.core.common.R.string.label_downloaded),
        state = if (state.downloadedOnly) TriState.ENABLED_IS else state.filterDownloaded,
        enabled = !state.downloadedOnly,
        onClick = {
            ViewModel.onEvent(LibrarySettingsScreenEvent.ToggleFilter(LibraryFilter.DOWNLOADED))
        },
    )
    TriStateItem(
        label = stringResource(ephyra.app.core.common.R.string.action_filter_unread),
        state = state.filterUnread,
        onClick = { ViewModel.onEvent(LibrarySettingsScreenEvent.ToggleFilter(LibraryFilter.UNREAD)) },
    )
    TriStateItem(
        label = stringResource(ephyra.app.core.common.R.string.label_started),
        state = state.filterStarted,
        onClick = { ViewModel.onEvent(LibrarySettingsScreenEvent.ToggleFilter(LibraryFilter.STARTED)) },
    )
    TriStateItem(
        label = stringResource(ephyra.app.core.common.R.string.action_filter_bookmarked),
        state = state.filterBookmarked,
        onClick = { ViewModel.onEvent(LibrarySettingsScreenEvent.ToggleFilter(LibraryFilter.BOOKMARKED)) },
    )
    TriStateItem(
        label = stringResource(ephyra.app.core.common.R.string.completed),
        state = state.filterCompleted,
        onClick = { ViewModel.onEvent(LibrarySettingsScreenEvent.ToggleFilter(LibraryFilter.COMPLETED)) },
    )
    TriStateItem(
        label = stringResource(ephyra.app.core.common.R.string.action_filter_source_health_dead),
        state = state.filterSourceHealthDead,
        onClick = {
            ViewModel.onEvent(LibrarySettingsScreenEvent.ToggleFilter(LibraryFilter.SOURCE_HEALTH_DEAD))
        },
    )
    TriStateItem(
        label = stringResource(ephyra.app.core.common.R.string.action_filter_content_type_manga),
        state = state.filterContentTypeManga,
        onClick = {
            ViewModel.onEvent(LibrarySettingsScreenEvent.ToggleFilter(LibraryFilter.CONTENT_TYPE_MANGA))
        },
    )
    // TODO: re-enable when custom intervals are ready for stable
    if ((!appInfo.isRelease) && LibraryPreferences.MANGA_OUTSIDE_RELEASE_PERIOD in state.autoUpdateMangaRestrictions) {
        TriStateItem(
            label = stringResource(ephyra.app.core.common.R.string.action_filter_interval_custom),
            state = state.filterIntervalCustom,
            onClick = {
                ViewModel.onEvent(LibrarySettingsScreenEvent.ToggleFilter(LibraryFilter.INTERVAL_CUSTOM))
            },
        )
    }

    when (state.loggedInTrackers.size) {
        0 -> {
            // No trackers
        }

        1 -> {
            val service = state.loggedInTrackers[0]
            TriStateItem(
                label = stringResource(ephyra.app.core.common.R.string.action_filter_tracked),
                state = state.filterTracking[service.id.toInt()] ?: TriState.DISABLED,
                onClick = { ViewModel.onEvent(LibrarySettingsScreenEvent.ToggleTracker(service.id.toInt())) },
            )
        }

        else -> {
            HeadingItem(ephyra.app.core.common.R.string.action_filter_tracked)
            state.loggedInTrackers.map { service ->
                TriStateItem(
                    label = service.name,
                    state = state.filterTracking[service.id.toInt()] ?: TriState.DISABLED,
                    onClick = { ViewModel.onEvent(LibrarySettingsScreenEvent.ToggleTracker(service.id.toInt())) },
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.SortPage(
    category: Category?,
    sort: LibrarySort,
    ViewModel: LibrarySettingsViewModel,
) {
    val trackers by ViewModel.trackersFlow.collectAsStateWithLifecycle()
    val sortingMode = sort.type
    val sortDescending = !sort.isAscending

    val options = remember(trackers.isEmpty()) {
        val trackerMeanPair = if (trackers.isNotEmpty()) {
            ephyra.app.core.common.R.string.action_sort_tracker_score to LibrarySort.Type.TrackerMean
        } else {
            null
        }
        listOfNotNull(
            ephyra.app.core.common.R.string.action_sort_alpha to LibrarySort.Type.Alphabetical,
            ephyra.app.core.common.R.string.action_sort_total to LibrarySort.Type.TotalChapters,
            ephyra.app.core.common.R.string.action_sort_last_read to LibrarySort.Type.LastRead,
            ephyra.app.core.common.R.string.action_sort_last_manga_update to LibrarySort.Type.LastUpdate,
            ephyra.app.core.common.R.string.action_sort_unread_count to LibrarySort.Type.UnreadCount,
            ephyra.app.core.common.R.string.action_sort_latest_chapter to LibrarySort.Type.LatestChapter,
            ephyra.app.core.common.R.string.action_sort_chapter_fetch_date to LibrarySort.Type.ChapterFetchDate,
            ephyra.app.core.common.R.string.action_sort_date_added to LibrarySort.Type.DateAdded,
            trackerMeanPair,
            ephyra.app.core.common.R.string.action_sort_random to LibrarySort.Type.Random,
        )
    }

    options.map { (titleRes, mode) ->
        if (mode == LibrarySort.Type.Random) {
            BaseSortItem(
                label = stringResource(titleRes),
                icon = Icons.Default.Refresh
                    .takeIf { sortingMode == LibrarySort.Type.Random },
                onClick = {
                    ViewModel.onEvent(
                        LibrarySettingsScreenEvent.SetSort(category, mode, LibrarySort.Direction.Ascending),
                    )
                },
            )
            return@map
        }
        SortItem(
            label = stringResource(titleRes),
            sortDescending = sortDescending.takeIf { sortingMode == mode },
            onClick = {
                val isTogglingDirection = sortingMode == mode
                val direction = when {
                    isTogglingDirection -> if (sortDescending) {
                        LibrarySort.Direction.Ascending
                    } else {
                        LibrarySort.Direction.Descending
                    }

                    else -> if (sortDescending) {
                        LibrarySort.Direction.Descending
                    } else {
                        LibrarySort.Direction.Ascending
                    }
                }
                ViewModel.onEvent(LibrarySettingsScreenEvent.SetSort(category, mode, direction))
            },
        )
    }
}

private val displayModes = listOf(
    ephyra.app.core.common.R.string.action_display_grid to LibraryDisplayMode.CompactGrid,
    ephyra.app.core.common.R.string.action_display_comfortable_grid to LibraryDisplayMode.ComfortableGrid,
    ephyra.app.core.common.R.string.action_display_cover_only_grid to LibraryDisplayMode.CoverOnlyGrid,
    ephyra.app.core.common.R.string.action_display_list to LibraryDisplayMode.List,
)

@Composable
private fun ColumnScope.DisplayPage(
    ViewModel: LibrarySettingsViewModel,
) {
    val state by ViewModel.settingsState.collectAsStateWithLifecycle()
    SettingsChipRow(ephyra.app.core.common.R.string.action_display_mode) {
        displayModes.map { (titleRes, mode) ->
            FilterChip(
                selected = state.displayMode == mode,
                onClick = { ViewModel.onEvent(LibrarySettingsScreenEvent.SetDisplayMode(mode)) },
                label = { Text(stringResource(titleRes)) },
            )
        }
    }

    if (state.displayMode != LibraryDisplayMode.List) {
        val configuration = LocalConfiguration.current
        val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val columns = if (isLandscape) state.landscapeColumns else state.portraitColumns
        SliderItem(
            value = columns,
            valueRange = 0..10,
            label = stringResource(ephyra.app.core.common.R.string.pref_library_columns),
            valueString = if (columns > 0) {
                columns.toString()
            } else {
                stringResource(ephyra.app.core.common.R.string.label_auto)
            },
            onChange = { ViewModel.onEvent(LibrarySettingsScreenEvent.SetColumns(it, isLandscape)) },
            pillColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
    }

    HeadingItem(ephyra.app.core.common.R.string.overlay_header)
    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.action_display_download_badge),
        checked = state.downloadBadge,
        onClick = { ViewModel.onEvent(LibrarySettingsScreenEvent.ToggleBadge(LibraryBadge.DOWNLOAD)) },
    )
    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.action_display_unread_badge),
        checked = state.unreadBadge,
        onClick = { ViewModel.onEvent(LibrarySettingsScreenEvent.ToggleBadge(LibraryBadge.UNREAD)) },
    )
    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.action_display_local_badge),
        checked = state.localBadge,
        onClick = { ViewModel.onEvent(LibrarySettingsScreenEvent.ToggleBadge(LibraryBadge.LOCAL)) },
    )
    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.action_display_language_badge),
        checked = state.languageBadge,
        onClick = { ViewModel.onEvent(LibrarySettingsScreenEvent.ToggleBadge(LibraryBadge.LANGUAGE)) },
    )
    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.action_display_show_continue_reading_button),
        checked = state.showContinueReadingButton,
        onClick = { ViewModel.onEvent(LibrarySettingsScreenEvent.ToggleBadge(LibraryBadge.CONTINUE_READING)) },
    )

    HeadingItem(ephyra.app.core.common.R.string.tabs_header)
    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.action_display_show_tabs),
        checked = state.categoryTabs,
        onClick = { ViewModel.onEvent(LibrarySettingsScreenEvent.ToggleBadge(LibraryBadge.CATEGORY_TABS)) },
    )
    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.action_display_show_number_of_items),
        checked = state.categoryNumberOfItems,
        onClick = { ViewModel.onEvent(LibrarySettingsScreenEvent.ToggleBadge(LibraryBadge.CATEGORY_ITEM_COUNT)) },
    )
}
