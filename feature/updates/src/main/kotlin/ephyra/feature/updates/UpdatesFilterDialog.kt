package ephyra.feature.updates

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ephyra.presentation.core.components.SettingsItemsPaddings
import ephyra.presentation.core.components.TabbedDialog
import ephyra.presentation.core.components.TabbedDialogPaddings
import ephyra.presentation.core.components.TriStateItem
import ephyra.presentation.core.components.material.padding
import ephyra.presentation.core.i18n.stringResource
import kotlinx.collections.immutable.persistentListOf

@Composable
fun UpdatesFilterDialog(
    onDismissRequest: () -> Unit,
    viewModel: UpdatesSettingsViewModel,
) {
    TabbedDialog(
        onDismissRequest = onDismissRequest,
        tabTitles = persistentListOf(
            stringResource(ephyra.app.core.common.R.string.action_filter),
        ),
    ) {
        Column(
            modifier = Modifier
                .padding(vertical = TabbedDialogPaddings.Vertical)
                .verticalScroll(rememberScrollState()),
        ) {
            FilterSheet(viewModel = viewModel)
        }
    }
}

@Composable
private fun ColumnScope.FilterSheet(
    viewModel: UpdatesSettingsViewModel,
) {
    val state by viewModel.settingsState.collectAsStateWithLifecycle()
    TriStateItem(
        label = stringResource(ephyra.app.core.common.R.string.label_downloaded),
        state = state.filterDownloaded,
        onClick = { viewModel.onEvent(UpdatesSettingsScreenEvent.ToggleFilter(UpdatesFilter.DOWNLOADED)) },
    )

    TriStateItem(
        label = stringResource(ephyra.app.core.common.R.string.action_filter_unread),
        state = state.filterUnread,
        onClick = { viewModel.onEvent(UpdatesSettingsScreenEvent.ToggleFilter(UpdatesFilter.UNREAD)) },
    )

    TriStateItem(
        label = stringResource(ephyra.app.core.common.R.string.label_started),
        state = state.filterStarted,
        onClick = { viewModel.onEvent(UpdatesSettingsScreenEvent.ToggleFilter(UpdatesFilter.STARTED)) },
    )

    TriStateItem(
        label = stringResource(ephyra.app.core.common.R.string.action_filter_bookmarked),
        state = state.filterBookmarked,
        onClick = { viewModel.onEvent(UpdatesSettingsScreenEvent.ToggleFilter(UpdatesFilter.BOOKMARKED)) },
    )

    HorizontalDivider(modifier = Modifier.padding(MaterialTheme.padding.small))

    Row(
        modifier = Modifier
            .clickable { viewModel.onEvent(UpdatesSettingsScreenEvent.ToggleExcludedScanlators) }
            .fillMaxWidth()
            .padding(horizontal = SettingsItemsPaddings.Horizontal),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = stringResource(ephyra.app.core.common.R.string.action_filter_excluded_scanlators),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyMedium,
        )

        Switch(
            checked = state.filterExcludedScanlators,
            onCheckedChange = { viewModel.onEvent(UpdatesSettingsScreenEvent.ToggleExcludedScanlators) },
        )
    }
}
