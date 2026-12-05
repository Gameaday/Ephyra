package ephyra.feature.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import ephyra.core.common.i18n.stringResource
import ephyra.feature.history.components.HistoryDeleteAllDialog
import ephyra.feature.history.components.HistoryDeleteDialog
import ephyra.feature.history.components.HistoryItem
import ephyra.feature.manga.presentation.DuplicateMangaDialog
import ephyra.feature.manga.toUiItem
import ephyra.feature.migration.dialog.MigrateMangaDialog
import ephyra.feature.reader.ReaderActivity
import ephyra.presentation.core.components.AppBar
import ephyra.presentation.core.components.AppBarActions
import ephyra.presentation.core.components.AppBarTitle
import ephyra.presentation.core.components.FastScrollLazyColumn
import ephyra.presentation.core.components.ListGroupHeader
import ephyra.presentation.core.components.SearchToolbar
import ephyra.presentation.core.components.material.Scaffold
import ephyra.presentation.core.components.relativeDateText
import ephyra.presentation.core.i18n.pluralStringResource
import ephyra.presentation.core.i18n.stringResource
import ephyra.presentation.core.screens.EmptyScreen
import ephyra.presentation.core.screens.LoadingScreen
import ephyra.presentation.core.theme.EphyraPreviewTheme
import ephyra.presentation.core.ui.AppReadySignal
import ephyra.presentation.core.ui.navigation.LocalNavController
import ephyra.presentation.core.ui.navigation.LocalNavigationCoordinator
import ephyra.presentation.core.ui.navigation.NavigationCoordinator
import ephyra.presentation.core.ui.navigation.ScreenRoutes
import ephyra.presentation.core.util.animateItemFastScroll
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import java.time.LocalDate
import java.util.Date

@Composable
fun HistoryScreen(
    state: HistoryViewModel.State,
    snackbarHostState: SnackbarHostState,
    onSearchQueryChange: (String?) -> Unit,
    onClickCover: (mangaId: Long) -> Unit,
    onClickResume: (mangaId: Long, chapterId: Long) -> Unit,
    onClickFavorite: (mangaId: Long) -> Unit,
    onDialogChange: (HistoryViewModel.Dialog?) -> Unit,
    onToggleSeries: (mangaId: Long) -> Unit,
    navigationCoordinator: NavigationCoordinator,
) {
    Scaffold(
        topBar = { scrollBehavior ->
            SearchToolbar(
                titleContent = { AppBarTitle(stringResource(ephyra.app.core.common.R.string.history)) },
                searchQuery = state.searchQuery,
                onChangeSearchQuery = onSearchQueryChange,
                actions = {
                    AppBarActions(
                        persistentListOf(
                            AppBar.Action(
                                title = stringResource(ephyra.app.core.common.R.string.pref_clear_history),
                                icon = Icons.Outlined.DeleteSweep,
                                onClick = {
                                    onDialogChange(HistoryViewModel.Dialog.DeleteAll)
                                },
                            ),
                        ),
                    )
                },
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { contentPadding ->
        state.list.let {
            if (it == null) {
                LoadingScreen(Modifier.padding(contentPadding))
            } else if (it.isEmpty()) {
                val msg = if (!state.searchQuery.isNullOrEmpty()) {
                    ephyra.app.core.common.R.string.no_results_found
                } else {
                    ephyra.app.core.common.R.string.information_no_recent_manga
                }
                EmptyScreen(
                    stringRes = msg,
                    modifier = Modifier.padding(contentPadding),
                )
            } else {
                HistoryScreenContent(
                    history = it,
                    contentPadding = contentPadding,
                    expandedSeriesIds = state.expandedSeriesIds,
                    onClickCover = { history -> onClickCover(history.mangaId) },
                    onClickResume = { history -> onClickResume(history.mangaId, history.chapterId) },
                    onClickDelete = { item -> onDialogChange(HistoryViewModel.Dialog.Delete(item.mangaId, item.id)) },
                    onClickFavorite = { history -> onClickFavorite(history.mangaId) },
                    onToggleSeries = onToggleSeries,
                )
            }
        }
    }
}

@Composable
private fun HistoryScreenContent(
    history: List<HistoryUiModel>,
    contentPadding: PaddingValues,
    expandedSeriesIds: Set<Long>,
    onClickCover: (HistoryUiItem) -> Unit,
    onClickResume: (HistoryUiItem) -> Unit,
    onClickDelete: (HistoryUiItem) -> Unit,
    onClickFavorite: (HistoryUiItem) -> Unit,
    onToggleSeries: (mangaId: Long) -> Unit,
) {
    FastScrollLazyColumn(
        contentPadding = contentPadding,
    ) {
        items(
            items = history.withExpandedSeriesChildren(expandedSeriesIds),
            key = {
                when (it) {
                    is HistoryUiModel.Header -> "history-header-${it.date}"
                    is HistoryUiModel.Item -> "history-${it.item.id}"
                    is HistoryUiModel.Series -> "history-series-${it.latest.mangaId}"
                }
            },
            contentType = {
                when (it) {
                    is HistoryUiModel.Header -> "header"
                    is HistoryUiModel.Item -> "item"
                    is HistoryUiModel.Series -> "series"
                }
            },
        ) { item ->
            when (item) {
                is HistoryUiModel.Header -> {
                    ListGroupHeader(
                        modifier = Modifier.animateItemFastScroll(),
                        text = relativeDateText(item.date),
                    )
                }
                is HistoryUiModel.Item -> {
                    val value = item.item
                    HistoryItem(
                        modifier = Modifier.animateItemFastScroll(),
                        history = value,
                        onClickCover = { onClickCover(value) },
                        onClickResume = { onClickResume(value) },
                        onClickDelete = { onClickDelete(value) },
                        onClickFavorite = { onClickFavorite(value) },
                    )
                }

                is HistoryUiModel.Series -> {
                    // Only the latest read and the expand toggle render here. When the series
                    // is expanded, its older reads are top-level keyed lazy items (see
                    // [withExpandedSeriesChildren]), so only the visible ones compose and each
                    // keeps its own key and animateItemFastScroll.
                    Column(Modifier.animateItemFastScroll()) {
                        HistoryItem(
                            history = item.latest,
                            onClickCover = { onClickCover(item.latest) },
                            onClickResume = { onClickResume(item.latest) },
                            onClickDelete = { onClickDelete(item.latest) },
                            onClickFavorite = { onClickFavorite(item.latest) },
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleSeries(item.latest.mangaId) }
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (item.latest.mangaId in expandedSeriesIds) {
                                    Icons.Filled.ExpandLess
                                } else {
                                    Icons.Filled.ExpandMore
                                },
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = pluralStringResource(
                                    ephyra.app.core.common.R.plurals.history_series_more_chapters,
                                    item.older.size,
                                    item.older.size,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Flattens expanded series groups into top-level lazy items.
 *
 * PR #353 stacked a series' reads behind one row, but the expanded children rendered
 * inside the series' single lazy item: every child composed whenever the stack composed,
 * none had a key of its own, and none could animate with [animateItemFastScroll] (that
 * modifier only exists on the direct `LazyItemScope` receiver of a top-level item). This
 * pass lifts the expanded children into [HistoryUiModel.Item]s of their own, filed
 * directly after their series row, so the lazy list only composes the visible ones, item
 * identity survives list changes, and the children animate like every other row.
 * Collapsed series pass through untouched; the ViewModel is untouched, so #353's tests
 * stay green. The children reuse the plain-item key (`history-<id>`) and content type,
 * which is unambiguous because grouping is by `mangaId`: a read is either its group's
 * latest (the [HistoryUiModel.Series] row) or one of its older children — never both.
 */
internal fun List<HistoryUiModel>.withExpandedSeriesChildren(
    expandedSeriesIds: Set<Long>,
): List<HistoryUiModel> = flatMap { entry ->
    if (entry is HistoryUiModel.Series && entry.latest.mangaId in expandedSeriesIds) {
        listOf(entry) + entry.older.map { HistoryUiModel.Item(it) }
    } else {
        listOf(entry)
    }
}

sealed interface HistoryUiModel {
    data class Header(val date: LocalDate) : HistoryUiModel
    data class Item(val item: HistoryUiItem) : HistoryUiModel

    /**
     * A series read more than once in the loaded window, stacked so reading 100 chapters of
     * one series does not produce 100 rows. [latest] is the most recent read (rendered as the
     * row); [older] are the remaining reads, newest-first, revealed by the expand toggle.
     */
    data class Series(
        val latest: HistoryUiItem,
        val older: List<HistoryUiItem>,
    ) : HistoryUiModel
}

@Composable
fun HistoryTabScreen(
    navController: NavController = LocalNavController.current,
) {
    val context = LocalContext.current
    val viewModel = hiltViewModel<HistoryViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val navigationCoordinator = LocalNavigationCoordinator.current

    HistoryScreen(
        state = state,
        snackbarHostState = snackbarHostState,
        onSearchQueryChange = { viewModel.onEvent(HistoryScreenEvent.UpdateSearchQuery(it)) },
        onClickCover = {
            navController.navigate(
                ephyra.presentation.core.ui.navigation.Screen.MangaDetails(mangaId = it, fromSource = false),
            )
        },
        onClickResume = { mangaId, chapterId ->
            viewModel.onEvent(HistoryScreenEvent.GetNextChapterForManga(mangaId, chapterId))
        },
        onDialogChange = { viewModel.onEvent(HistoryScreenEvent.SetDialog(it)) },
        onClickFavorite = { viewModel.onEvent(HistoryScreenEvent.AddFavoriteById(it)) },
        onToggleSeries = { viewModel.onEvent(HistoryScreenEvent.ToggleSeriesExpanded(it)) },
        navigationCoordinator = navigationCoordinator,
    )

    val onDismissRequest = { viewModel.onEvent(HistoryScreenEvent.SetDialog(null)) }
    when (val dialog = state.dialog) {
        is HistoryViewModel.Dialog.Delete -> {
            HistoryDeleteDialog(
                onDismissRequest = onDismissRequest,
                onDelete = { all ->
                    if (all) {
                        viewModel.onEvent(HistoryScreenEvent.RemoveAllForManga(dialog.mangaId))
                    } else {
                        viewModel.onEvent(HistoryScreenEvent.RemoveFromHistory(dialog.historyId))
                    }
                },
            )
        }

        is HistoryViewModel.Dialog.DeleteAll -> {
            HistoryDeleteAllDialog(
                onDismissRequest = onDismissRequest,
                onDelete = { viewModel.onEvent(HistoryScreenEvent.RemoveAllHistory) },
            )
        }

        is HistoryViewModel.Dialog.DuplicateManga -> {
            DuplicateMangaDialog(
                duplicates = dialog.duplicates.map { it.toUiItem() },
                onDismissRequest = onDismissRequest,
                onConfirm = { viewModel.onEvent(HistoryScreenEvent.AddFavorite(dialog.manga)) },
                onOpenManga = {
                    navController.navigate(
                        ephyra.presentation.core.ui.navigation.Screen.MangaDetails(mangaId = it.id, fromSource = false),
                    )
                },
                onMigrate = { item ->
                    val current = dialog.duplicates.first { it.manga.id == item.id }.manga
                    viewModel.onEvent(HistoryScreenEvent.ShowMigrateDialog(dialog.manga, current))
                },
                getSource = { viewModel.getSource(it) },
            )
        }

        is HistoryViewModel.Dialog.ChangeCategory -> {
            ephyra.presentation.core.components.ChangeCategoryDialog(
                initialSelection = dialog.initialSelection,
                onDismissRequest = onDismissRequest,
                onEditCategories = { navController.navigate(ephyra.presentation.core.ui.navigation.Screen.Category) },
                onConfirm = { include, _ ->
                    viewModel.onEvent(
                        HistoryScreenEvent.MoveMangaToCategoriesAndAddToLibrary(dialog.manga, include),
                    )
                },
            )
        }

        is HistoryViewModel.Dialog.Migrate -> {
            MigrateMangaDialog(
                current = dialog.current,
                target = dialog.target,
                onClickTitle = {
                    navController.navigate(
                        ephyra.presentation.core.ui.navigation.Screen.MangaDetails(
                            mangaId = dialog.current.id,
                            fromSource = false,
                        ),
                    )
                },
                onDismissRequest = onDismissRequest,
            )
        }

        null -> {}
    }

    LaunchedEffect(state.list) {
        if (state.list != null) {
            (context as? AppReadySignal)?.signalReady()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.effects.collectLatest { e ->
            when (e) {
                HistoryViewModel.Effect.InternalError ->
                    snackbarHostState.showSnackbar(
                        context.stringResource(ephyra.app.core.common.R.string.internal_error),
                    )

                HistoryViewModel.Effect.HistoryCleared ->
                    snackbarHostState.showSnackbar(
                        context.stringResource(ephyra.app.core.common.R.string.clear_history_completed),
                    )

                is HistoryViewModel.Effect.OpenChapter -> {
                    val chapter = e.chapter
                    if (chapter != null) {
                        val intent = ReaderActivity.newIntent(context, chapter.mangaId, chapter.id)
                        context.startActivity(intent)
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        navigationCoordinator.reselectEvents
            .filter { it == ScreenRoutes.History.route }
            .collect {
                val nextChapter = viewModel.getNextChapter()
                if (nextChapter != null) {
                    val intent = ReaderActivity.newIntent(context, nextChapter.mangaId, nextChapter.id)
                    context.startActivity(intent)
                } else {
                    snackbarHostState.showSnackbar(
                        context.stringResource(ephyra.app.core.common.R.string.no_next_chapter),
                    )
                }
            }
    }
}

@PreviewLightDark
@Composable
internal fun HistoryScreenPreviews(
    @PreviewParameter(HistoryViewModelStateProvider::class)
    historyState: HistoryViewModel.State,
) {
    EphyraPreviewTheme {
        HistoryScreen(
            state = historyState,
            snackbarHostState = SnackbarHostState(),
            onSearchQueryChange = {},
            onClickCover = {},
            onClickResume = { _, _ -> run {} },
            onDialogChange = {},
            onClickFavorite = {},
            onToggleSeries = {},
            navigationCoordinator = NavigationCoordinator(),
        )
    }
}
