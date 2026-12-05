package ephyra.feature.browse.source.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.paging.LoadState
import ephyra.core.common.Constants
import ephyra.core.common.util.lang.launchIO
import ephyra.domain.source.model.SourceFilter
import ephyra.feature.browse.presentation.BrowseSourceContent
import ephyra.feature.browse.presentation.MissingSourceScreen
import ephyra.feature.browse.presentation.components.BrowseSourceToolbar
import ephyra.feature.browse.presentation.components.RemoveMangaDialog
import ephyra.feature.browse.source.browse.BrowseSourceViewModel.Listing
import ephyra.feature.manga.presentation.DuplicateMangaDialog
import ephyra.feature.manga.toUiItem
import ephyra.feature.migration.dialog.MigrateMangaDialog
import ephyra.presentation.core.components.ChangeCategoryDialog
import ephyra.presentation.core.components.material.Scaffold
import ephyra.presentation.core.components.material.padding
import ephyra.presentation.core.i18n.stringResource
import ephyra.presentation.core.screens.LoadingScreen
import ephyra.presentation.core.ui.navigation.LocalNavController
import ephyra.presentation.core.ui.navigation.Screen
import ephyra.presentation.core.ui.navigation.ScreenRoutes
import ephyra.presentation.core.util.collectAsLazyPagingItems
import ephyra.presentation.core.util.system.asCatalogueSource
import ephyra.presentation.core.util.system.asHttpSource
import ephyra.presentation.core.util.system.asStubSource
import ephyra.source.local.LocalSource
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow

@Composable
fun BrowseSourceScreen(
    sourceId: Long,
    listingQuery: String?,
    navController: NavController = LocalNavController.current,
) {
    val viewModel = hiltViewModel<BrowseSourceViewModel>()
    LaunchedEffect(sourceId, listingQuery) {
        viewModel.init(sourceId, listingQuery)
    }

    val state by viewModel.state.collectAsStateWithLifecycle()
    val source = state.source ?: viewModel.source
    if (source == null) {
        LoadingScreen()
        return
    }

    val navigateUp: () -> Unit = {
        when {
            !state.isUserQuery && state.toolbarQuery != null ->
                viewModel.onEvent(BrowseSourceScreenEvent.SetToolbarQuery(null))
            else -> navController.popBackStack()
        }
    }

    val stubSource = source.asStubSource()
    if (stubSource != null) {
        // A stub is only evidence that the source is missing once the source map has finished
        // loading. Before that it just means "not resolved yet", so keep showing the loading
        // state instead of flashing "source not installed" — which is what a resumed or
        // process-restored screen used to do. The gateway contract hides stub identity behind
        // `asStubSource()`: a gateway is never itself a `StubSource`, so the previous
        // `source is StubSource` branch could not fire and this screen was dead code.
        if (state.sourceReady) {
            MissingSourceScreen(
                source = stubSource,
                navigateUp = navigateUp,
            )
        } else {
            LoadingScreen()
        }
        return
    }

    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val uriHandler = LocalUriHandler.current
    val snackbarHostState = remember { SnackbarHostState() }

    val onHelpClick = { uriHandler.openUri(LocalSource.HELP_URL) }
    val onWebViewClick: (String?) -> Unit = { targetUrl ->
        // `as? HttpSource` on a gateway was always null: the adapter is the only
        // sanctioned way to reach the legacy delegate.
        val httpSource = source.asHttpSource()
        if (httpSource != null) {
            navController.navigate(
                Screen.WebView(
                    url = targetUrl ?: httpSource.baseUrl,
                    title = httpSource.name,
                    sourceId = httpSource.id,
                ),
            )
        }
    }

    val mangaList = viewModel.mangaPagerFlowFlow.collectAsLazyPagingItems()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                android.webkit.CookieManager.getInstance().flush()
                val hasError = mangaList.loadState.refresh is LoadState.Error ||
                    mangaList.loadState.append is LoadState.Error
                if (hasError) {
                    mangaList.retry()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surface)
                    .pointerInput(Unit) {},
            ) {
                BrowseSourceToolbar(
                    searchQuery = state.toolbarQuery,
                    onSearchQueryChange = { viewModel.onEvent(BrowseSourceScreenEvent.SetToolbarQuery(it)) },
                    source = source,
                    displayMode = viewModel.displayMode,
                    onDisplayModeChange = { viewModel.onEvent(BrowseSourceScreenEvent.SetDisplayMode(it)) },
                    navigateUp = navigateUp,
                    onWebViewClick = { onWebViewClick(null) },
                    onHelpClick = onHelpClick,
                    onSettingsClick = {
                        navController.navigate(
                            ephyra.presentation.core.ui.navigation.ScreenRoutes.SourcePreferences.createRoute(sourceId),
                        )
                    },
                    onSearch = { viewModel.onEvent(BrowseSourceScreenEvent.Search(it)) },
                )

                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = MaterialTheme.padding.small),
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    FilterChip(
                        selected = state.listing == Listing.Popular,
                        onClick = {
                            viewModel.onEvent(BrowseSourceScreenEvent.ResetFilters)
                            viewModel.onEvent(BrowseSourceScreenEvent.SetListing(Listing.Popular))
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Favorite,
                                contentDescription = null,
                                modifier = Modifier
                                    .size(FilterChipDefaults.IconSize),
                            )
                        },
                        label = {
                            Text(text = stringResource(ephyra.app.core.common.R.string.popular))
                        },
                    )
                    // `source` is a `SourceGateway`; hard-casting it to the legacy
                    // `CatalogueSource` threw ClassCastException on every composition of this
                    // row — the reported crash when browsing/searching a source. Unwrap through
                    // the sanctioned adapter; sources without a catalogue delegate simply hide
                    // the Latest chip.
                    if (source.asCatalogueSource()?.supportsLatest == true) {
                        FilterChip(
                            selected = state.listing == Listing.Latest,
                            onClick = {
                                viewModel.onEvent(BrowseSourceScreenEvent.ResetFilters)
                                viewModel.onEvent(BrowseSourceScreenEvent.SetListing(Listing.Latest))
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.NewReleases,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(FilterChipDefaults.IconSize),
                                )
                            },
                            label = {
                                Text(text = stringResource(ephyra.app.core.common.R.string.latest))
                            },
                        )
                    }
                    if (state.filters.isNotEmpty()) {
                        FilterChip(
                            selected = state.listing is Listing.Search,
                            onClick = { viewModel.onEvent(BrowseSourceScreenEvent.OpenFilterSheet) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.FilterList,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(FilterChipDefaults.IconSize),
                                )
                            },
                            label = {
                                Text(text = stringResource(ephyra.app.core.common.R.string.action_filter))
                            },
                        )
                    }
                }

                HorizontalDivider()
            }
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { paddingValues ->
        BrowseSourceContent(
            source = source,
            mangaList = mangaList,
            columns = browseGridColumns(viewModel.getColumnsPreference(LocalConfiguration.current.orientation)),
            displayMode = viewModel.displayMode,
            snackbarHostState = snackbarHostState,
            contentPadding = paddingValues,
            onWebViewClick = onWebViewClick,
            onHelpClick = { uriHandler.openUri(Constants.URL_HELP) },
            onLocalSourceHelpClick = onHelpClick,
            onMangaClick = {
                navController.navigate(
                    ephyra.presentation.core.ui.navigation.Screen.MangaDetails(mangaId = it.id, fromSource = true),
                )
            },
            onMangaLongClick = { manga ->
                scope.launchIO {
                    val duplicates = viewModel.getDuplicateLibraryManga(manga)
                    when {
                        manga.favorite ->
                            viewModel.onEvent(
                                BrowseSourceScreenEvent.SetDialog(
                                    BrowseSourceViewModel.Dialog.RemoveManga(manga),
                                ),
                            )
                        duplicates.isNotEmpty() ->
                            viewModel.onEvent(
                                BrowseSourceScreenEvent.SetDialog(
                                    BrowseSourceViewModel.Dialog.AddDuplicateManga(manga, duplicates),
                                ),
                            )
                        else -> viewModel.onEvent(BrowseSourceScreenEvent.AddFavorite(manga))
                    }
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            },
        )
    }

    val onDismissRequest = { viewModel.onEvent(BrowseSourceScreenEvent.SetDialog(null)) }
    when (val dialog = state.dialog) {
        is BrowseSourceViewModel.Dialog.Filter -> {
            SourceFilterDialog(
                onDismissRequest = onDismissRequest,
                filters = state.filters,
                onReset = { viewModel.onEvent(BrowseSourceScreenEvent.ResetFilters) },
                onFilter = { viewModel.onEvent(BrowseSourceScreenEvent.Search(filters = state.filters)) },
                onUpdate = { viewModel.onEvent(BrowseSourceScreenEvent.SetFilters(it)) },
            )
        }

        is BrowseSourceViewModel.Dialog.AddDuplicateManga -> {
            DuplicateMangaDialog(
                duplicates = dialog.duplicates.map { it.toUiItem() },
                onDismissRequest = onDismissRequest,
                onConfirm = { viewModel.onEvent(BrowseSourceScreenEvent.AddFavorite(dialog.manga)) },
                onOpenManga = {
                    navController.navigate(
                        ephyra.presentation.core.ui.navigation.Screen.MangaDetails(mangaId = it.id, fromSource = false),
                    )
                },
                onMigrate = { item ->
                    val current = dialog.duplicates.first { it.manga.id == item.id }.manga
                    viewModel.onEvent(
                        BrowseSourceScreenEvent.SetDialog(BrowseSourceViewModel.Dialog.Migrate(dialog.manga, current)),
                    )
                },
                getSource = viewModel::getSource,
            )
        }

        is BrowseSourceViewModel.Dialog.Migrate -> {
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

        is BrowseSourceViewModel.Dialog.RemoveManga -> {
            RemoveMangaDialog(
                onDismissRequest = onDismissRequest,
                onConfirm = {
                    viewModel.onEvent(BrowseSourceScreenEvent.ChangeMangaFavorite(dialog.manga))
                },
                mangaToRemove = dialog.manga,
            )
        }

        is BrowseSourceViewModel.Dialog.ChangeMangaCategory -> {
            ChangeCategoryDialog(
                initialSelection = dialog.initialSelection,
                onDismissRequest = onDismissRequest,
                onEditCategories = { navController.navigate(ephyra.presentation.core.ui.navigation.Screen.Category) },
                onConfirm = { include, _ ->
                    viewModel.onEvent(BrowseSourceScreenEvent.ChangeMangaFavorite(dialog.manga))
                    viewModel.onEvent(BrowseSourceScreenEvent.MoveMangaToCategories(dialog.manga, include))
                },
            )
        }

        else -> {}
    }

    LaunchedEffect(Unit) {
        queryEvent.receiveAsFlow()
            .collectLatest {
                when (it) {
                    is SearchType.Genre -> viewModel.onEvent(BrowseSourceScreenEvent.SearchGenre(it.txt))
                    is SearchType.Text -> viewModel.onEvent(BrowseSourceScreenEvent.Search(it.txt))
                }
            }
    }
}

private val queryEvent = Channel<SearchType>()

sealed class SearchType(val txt: String) {
    class Text(txt: String) : SearchType(txt)
    class Genre(txt: String) : SearchType(txt)
}

/**
 * Maps the ViewModel's raw column-count preference onto the browse grid: `0` means the user
 * chose adaptive columns. The mapping lives in the UI because `GridCells` is Compose
 * vocabulary — the ViewModel publishes plain data only (strict UDF gate).
 */
private fun browseGridColumns(columnsPreference: Int): GridCells =
    if (columnsPreference == 0) GridCells.Adaptive(128.dp) else GridCells.Fixed(columnsPreference)
