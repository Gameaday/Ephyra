package ephyra.feature.browse.source.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ephyra.core.common.preference.TriState
import ephyra.domain.source.model.DomainFilter
import ephyra.presentation.core.components.AdaptiveSheet
import ephyra.presentation.core.components.CheckboxItem
import ephyra.presentation.core.components.CollapsibleBox
import ephyra.presentation.core.components.HeadingItem
import ephyra.presentation.core.components.SelectItem
import ephyra.presentation.core.components.SortItem
import ephyra.presentation.core.components.TextItem
import ephyra.presentation.core.components.TriStateItem
import ephyra.presentation.core.components.material.Button
import ephyra.presentation.core.i18n.stringResource
import ephyra.domain.source.model.SourceFilter as DomainSourceFilter

@Composable
fun SourceFilterDialog(
    onDismissRequest: () -> Unit,
    filters: DomainSourceFilter,
    onReset: () -> Unit,
    onFilter: () -> Unit,
    onUpdate: (DomainSourceFilter) -> Unit,
) {
    AdaptiveSheet(onDismissRequest = onDismissRequest) {
        LazyColumn {
            stickyHeader {
                Row(
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.background)
                        .padding(8.dp),
                ) {
                    TextButton(onClick = onReset) {
                        Text(
                            text = stringResource(ephyra.app.core.common.R.string.action_reset),
                            style = LocalTextStyle.current.copy(
                                color = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    Button(
                        onClick = {
                            onFilter()
                            onDismissRequest()
                        },
                    ) {
                        Text(stringResource(ephyra.app.core.common.R.string.action_filter))
                    }
                }
                HorizontalDivider()
            }

            itemsIndexed(filters) { index, filter ->
                FilterItem(
                    filter = filter,
                    onUpdate = { updated ->
                        onUpdate(
                            filters.copy(
                                filters = filters.filters.toMutableList().also { it[index] = updated },
                            ),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun FilterItem(filter: DomainFilter, onUpdate: (DomainFilter) -> Unit) {
    when (filter) {
        is DomainFilter.Header -> {
            HeadingItem(filter.name)
        }

        is DomainFilter.Separator -> {
            HorizontalDivider()
        }

        is DomainFilter.CheckBox -> {
            CheckboxItem(
                label = filter.name,
                checked = filter.state,
            ) {
                onUpdate(filter.copy(state = !filter.state))
            }
        }

        is DomainFilter.TriState -> {
            TriStateItem(
                label = filter.name,
                state = filter.state.toTriStateFilter(),
            ) {
                val next = filter.state.toTriStateFilter().next().toTriStateInt()
                onUpdate(filter.copy(state = next))
            }
        }

        is DomainFilter.Text -> {
            TextItem(
                label = filter.name,
                value = filter.state,
            ) {
                onUpdate(filter.copy(state = it))
            }
        }

        is DomainFilter.Select -> {
            SelectItem(
                label = filter.name,
                options = filter.options.toTypedArray(),
                selectedIndex = filter.state,
            ) {
                onUpdate(filter.copy(state = it))
            }
        }

        is DomainFilter.Sort -> {
            CollapsibleBox(
                heading = filter.name,
            ) {
                Column {
                    filter.options.forEachIndexed { index, item ->
                        val sortAscending = filter.state
                            ?.takeIf { it.index == index }
                            ?.ascending
                        SortItem(
                            label = item,
                            sortDescending = if (sortAscending != null) !sortAscending else null,
                            onClick = {
                                val ascending = if (filter.state?.index == index) {
                                    !filter.state!!.ascending
                                } else {
                                    filter.state?.ascending ?: true
                                }
                                val selection = DomainFilter.Sort.Selection(index, ascending)
                                onUpdate(filter.copy(state = selection))
                            },
                        )
                    }
                }
            }
        }

        is DomainFilter.Group -> {
            CollapsibleBox(
                heading = filter.name,
            ) {
                Column {
                    filter.filters.forEachIndexed { index, child ->
                        FilterItem(
                            filter = child,
                            onUpdate = { updated ->
                                val children = filter.filters.toMutableList()
                                children[index] = updated
                                onUpdate(filter.copy(filters = children))
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun Int.toTriStateFilter(): TriState {
    return when (this) {
        DomainFilter.TriState.STATE_IGNORE -> TriState.DISABLED
        DomainFilter.TriState.STATE_INCLUDE -> TriState.ENABLED_IS
        DomainFilter.TriState.STATE_EXCLUDE -> TriState.ENABLED_NOT
        else -> throw IllegalStateException("Unknown TriState state: $this")
    }
}

private fun TriState.toTriStateInt(): Int {
    return when (this) {
        TriState.DISABLED -> DomainFilter.TriState.STATE_IGNORE
        TriState.ENABLED_IS -> DomainFilter.TriState.STATE_INCLUDE
        TriState.ENABLED_NOT -> DomainFilter.TriState.STATE_EXCLUDE
    }
}
