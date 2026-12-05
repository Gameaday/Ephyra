package ephyra.feature.manga

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import ephyra.core.common.util.lang.withIOContext
import ephyra.core.common.util.system.logcat
import ephyra.domain.chapter.model.Chapter
import ephyra.domain.content.model.toContentItem
import ephyra.domain.content.model.toContentUnit
import ephyra.domain.manga.model.Manga
import ephyra.domain.manga.model.hasCustomCover
import ephyra.feature.manga.presentation.ChapterSettingsDialog
import ephyra.feature.manga.presentation.DuplicateMangaDialog
import ephyra.feature.manga.presentation.EditCoverAction
import ephyra.feature.manga.presentation.MangaScreen
import ephyra.feature.manga.presentation.components.CoverSearchDialog
import ephyra.feature.manga.presentation.components.DeleteChaptersDialog
import ephyra.feature.manga.presentation.components.EditMetadataDialog
import ephyra.feature.manga.presentation.components.MangaCoverDialog
import ephyra.feature.manga.presentation.components.ScanlatorFilterDialog
import ephyra.feature.manga.presentation.components.SetIntervalDialog
import ephyra.feature.migration.dialog.MigrateMangaDialog
import ephyra.feature.reader.ReaderActivity
import ephyra.presentation.core.components.ChangeCategoryDialog
import ephyra.presentation.core.screens.LoadingScreen
import ephyra.presentation.core.ui.navigation.LocalNavController
import ephyra.presentation.core.ui.navigation.PredictiveBackProgress
import ephyra.presentation.core.ui.navigation.Screen
import ephyra.presentation.core.ui.navigation.ScreenRoutes
import ephyra.presentation.core.ui.viewer.MediaViewerRegistry
import ephyra.presentation.core.util.isTabletUi
import ephyra.presentation.core.util.system.asHttpSource
import ephyra.presentation.core.util.system.copyToClipboard
import ephyra.presentation.core.util.system.isLocalOrStub
import ephyra.presentation.core.util.system.legacyId
import ephyra.presentation.core.util.system.name
import ephyra.presentation.core.util.system.toShareIntent
import ephyra.presentation.core.util.system.toast
import ephyra.source.api.SourceGateway
import ephyra.source.bridge.toSManga
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import logcat.LogPriority

/**
 * How far the series surface shrinks over a full back gesture.
 *
 * Small on purpose. The gesture's job is to show that the screen is *leaving toward* the library,
 * not to preview the whole shared-cover transition — the cover is still owned by the NavHost and
 * only travels once the gesture commits. A large shrink here would compete with that cover and put
 * two things in motion for one gesture, which is the failure this screen is being fixed for.
 */
private const val BACK_GESTURE_SCALE = 0.04f

@Composable
fun MangaDetailsScreen(
    mangaId: Long,
    fromSource: Boolean = false,
    navController: NavController = LocalNavController.current,
    navigateUp: () -> Unit = { navController.popBackStack() },
    mediaViewerRegistry: MediaViewerRegistry,
    onAssistUrlComputed: (String?) -> Unit = {},
    viewModel: MangaViewModel = hiltViewModel(),
) {
    MangaDetailsScreen(
        mangaId = mangaId,
        fromSource = fromSource,
        ViewModel = viewModel,
        navController = navController,
        navigateUp = navigateUp,
        mediaViewerRegistry = mediaViewerRegistry,
        onAssistUrlComputed = onAssistUrlComputed,
    )
}

@Composable
fun MangaDetailsScreen(
    mangaId: Long,
    fromSource: Boolean = false,
    ViewModel: MangaViewModel,
    navController: NavController,
    mediaViewerRegistry: MediaViewerRegistry,
    navigateUp: () -> Unit = { navController.popBackStack() },
    onAssistUrlComputed: (String?) -> Unit = {},
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val shareLabel = stringResource(ephyra.app.core.common.R.string.action_share)
    val scope = rememberCoroutineScope()

    LaunchedEffect(mangaId, fromSource) {
        ViewModel.init(mangaId, fromSource)
    }

    val state by ViewModel.state.collectAsStateWithLifecycle()

    if (state is MangaViewModel.State.Loading) {
        LoadingScreen()
        return
    }

    val successState = state as MangaViewModel.State.Success
    // The WebView action renders only when the source is online. The state carries a
    // SourceGateway since the SourceGateway migration, so an identity check against the
    // legacy HttpSource type is always false and the action never rendered (owner report
    // 2026-12-01: the option to visit the origin of a series is absent). Decide through the
    // same unwrap the screen's other online-only paths use.
    val isHttpSource = remember { successState.source.asHttpSource() != null }

    LaunchedEffect(successState.manga, ViewModel.source) {
        if (isHttpSource) {
            try {
                withIOContext {
                    val url = getMangaUrl(ViewModel.manga, ViewModel.source)
                    onAssistUrlComputed(url)
                }
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to get manga URL" }
            }
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(ViewModel) {
        ViewModel.effects.collect { effect ->
            when (effect) {
                is MangaScreenEffect.ShowToast -> context.toast(effect.message)
                is MangaScreenEffect.ShowSnackbar -> snackbarHostState.showSnackbar(effect.message)
            }
        }
    }

    // Predictive back, so the gesture and the toolbar button run the same animation.
    //
    // The manifest sets `enableOnBackInvokedCallback="true"`, but this screen used a bare
    // `popBackStack()`. That split the pair in two: tapping the arrow played the shared-cover
    // reverse, while swiping back got the system's default back animation — no shared cover, wrong
    // duration, and no relationship to the screen the user was just looking at. MOTION_NAVIGATION_
    // CONTRACT requires predictive back to map to the same visual model as completed back.
    //
    // The gesture drives a scale on the content *behind* the shared element. The cover itself is
    // owned by the NavHost's shared-element transition, which only runs on commit; touching the
    // cover's bounds here as well would give one element two owners and it is exactly that
    // double-ownership that makes a return look wrong. Disabled while chapters are selected,
    // because `BackHandler` in the chapter list owns back in that state and must keep it.
    var backGestureProgress by remember { mutableFloatStateOf(0f) }
    val backScale by animateFloatAsState(
        targetValue = 1f - (BACK_GESTURE_SCALE * backGestureProgress),
        label = "SeriesBackScale",
    )
    PredictiveBackProgress(
        enabled = !successState.isAnySelected,
        onProgress = { backGestureProgress = it },
        onCommit = {
            backGestureProgress = 0f
            navigateUp()
        },
        onCancelled = { backGestureProgress = 0f },
    )

    MangaScreen(
        state = successState,
        snackbarHostState = snackbarHostState,
        nextUpdate = successState.manga.expectedNextUpdate,
        isTabletUi = isTabletUi(),
        chapterSwipeStartAction = successState.chapterSwipeStartAction,
        chapterSwipeEndAction = successState.chapterSwipeEndAction,
        navigateUp = navigateUp,
        onChapterClicked = { chapter ->
            ViewModel.domainChapter(chapter.id)?.let {
                openChapter(context, navController, mediaViewerRegistry, successState.manga, it)
            }
        },
        onDownloadChapter = if (!successState.source.isLocalOrStub()) {
            { items, action -> ViewModel.onEvent(MangaScreenEvent.RunChapterDownloadActions(items, action)) }
        } else {
            null
        },
        onAddToLibraryClicked = {
            ViewModel.onEvent(MangaScreenEvent.ToggleFavorite())
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        },
        onWebViewClicked = if (isHttpSource) {
            {
                openMangaInWebView(
                    navController,
                    ViewModel.manga,
                    ViewModel.source,
                )
            }
        } else {
            null
        },
        onWebViewLongClicked = if (isHttpSource) {
            {
                copyMangaUrl(
                    context,
                    ViewModel.manga,
                    ViewModel.source,
                )
            }
        } else {
            null
        },
        onTrackingClicked = {
            if (!successState.hasLoggedInTrackers) {
                navController.navigate(ScreenRoutes.Settings.route)
            } else {
                ViewModel.onEvent(MangaScreenEvent.ShowTrackDialog)
            }
        },
        onTagSearch = {
            scope.launch {
                performGenreSearch(
                    navController,
                    successState.source,
                    it,
                )
            }
        },
        onFilterButtonClicked = { ViewModel.onEvent(MangaScreenEvent.ShowSettingsDialog) },
        onRefresh = { ViewModel.onEvent(MangaScreenEvent.FetchAllFromSource(manualFetch = true)) },
        onContinueReading = {
            continueReading(
                context,
                navController,
                mediaViewerRegistry,
                successState.manga,
                ViewModel.getNextUnreadChapter(),
            )
        },
        onSearch = { query, global ->
            scope.launch {
                performSearch(
                    navController,
                    successState.source,
                    query,
                    global,
                )
            }
        },
        onCoverClicked = { ViewModel.onEvent(MangaScreenEvent.ShowCoverDialog) },
        onShareClicked = {
            ViewModel.onEvent(MangaScreenEvent.ShowShareRecommendationDialog)
        },
        onDownloadActionClicked = if (!successState.source.isLocalOrStub()) {
            { ViewModel.onEvent(MangaScreenEvent.RunDownloadAction(it)) }
        } else {
            null
        },
        onEditCategoryClicked = if (successState.manga.favorite) {
            { ViewModel.onEvent(MangaScreenEvent.ShowChangeCategoryDialog) }
        } else {
            null
        },
        onEditFetchIntervalClicked = if (successState.manga.favorite) {
            { ViewModel.onEvent(MangaScreenEvent.ShowSetFetchIntervalDialog) }
        } else {
            null
        },
        onMigrateClicked = if (successState.manga.favorite) {
            {
                navController.navigate(ScreenRoutes.MigrateSearch.createRoute(successState.manga.id))
            }
        } else {
            null
        },
        onEditNotesClicked = {
            navController.navigate(ScreenRoutes.MangaNotes.createRoute(successState.manga.id))
        },
        onEditMetadataClicked = if (successState.manga.favorite || (successState.manga.canonicalId != null)) {
            { ViewModel.onEvent(MangaScreenEvent.ShowEditMetadataDialog) }
        } else {
            null
        },
        onMultiBookmarkClicked = { ch, b -> ViewModel.onEvent(MangaScreenEvent.BookmarkChapters(ch, b)) },
        onMultiMarkAsReadClicked = { ch, b -> ViewModel.onEvent(MangaScreenEvent.MarkChaptersRead(ch, b)) },
        onMarkPreviousAsReadClicked = { ViewModel.onEvent(MangaScreenEvent.MarkPreviousChapterRead(it)) },
        onMultiDeleteClicked = { ViewModel.onEvent(MangaScreenEvent.ShowDeleteChapterDialog(it)) },
        onChapterSwipe = { ch, sw -> ViewModel.onEvent(MangaScreenEvent.ChapterSwipe(ch, sw)) },
        onChapterSelected = { item, selected, fromLongPress ->
            ViewModel.onEvent(MangaScreenEvent.ToggleSelection(item, selected, fromLongPress))
        },
        onAllChapterSelected = { ViewModel.onEvent(MangaScreenEvent.ToggleAllSelection(it)) },
        onInvertSelection = { ViewModel.onEvent(MangaScreenEvent.InvertSelection) },
        contentScale = backScale,
    )

    var showScanlatorsDialog by remember { mutableStateOf(value = false) }

    val onDismissRequest = { ViewModel.onEvent(MangaScreenEvent.DismissDialog) }
    when (val dialog = successState.dialog) {
        null -> {}
        is MangaViewModel.Dialog.ChangeCategory -> {
            ChangeCategoryDialog(
                initialSelection = dialog.initialSelection.toImmutableList(),
                onDismissRequest = onDismissRequest,
                onEditCategories = {
                    navController.navigate(ephyra.presentation.core.ui.navigation.Screen.Category)
                },
                onConfirm = { include, _ ->
                    ViewModel.onEvent(MangaScreenEvent.MoveMangaToCategoriesAndAddToLibrary(dialog.manga, include))
                },
            )
        }
        is MangaViewModel.Dialog.DeleteChapters -> {
            DeleteChaptersDialog(
                onDismissRequest = onDismissRequest,
                onConfirm = {
                    ViewModel.onEvent(MangaScreenEvent.ToggleAllSelection(selected = false))
                    ViewModel.onEvent(MangaScreenEvent.DeleteChapters(dialog.chapters))
                },
            )
        }

        is MangaViewModel.Dialog.DuplicateManga -> {
            DuplicateMangaDialog(
                duplicates = dialog.duplicates,
                onDismissRequest = onDismissRequest,
                onConfirm = { ViewModel.onEvent(MangaScreenEvent.ToggleFavorite(checkDuplicate = false)) },
                onOpenManga = {
                    navController.navigate(
                        ephyra.presentation.core.ui.navigation.Screen.MangaDetails(mangaId = it.id, fromSource = false),
                    )
                },
                onMigrate = { ViewModel.onEvent(MangaScreenEvent.ShowMigrateDialog(it)) },
                sourceManager = ViewModel.sourceManager,
            )
        }

        is MangaViewModel.Dialog.Migrate -> {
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
        MangaViewModel.Dialog.SettingsSheet -> ChapterSettingsDialog(
            basePreferences = ViewModel.basePreferences,
            onDismissRequest = onDismissRequest,
            manga = successState.manga,
            onDownloadFilterChanged = { ViewModel.onEvent(MangaScreenEvent.SetDownloadedFilter(it)) },
            onUnreadFilterChanged = { ViewModel.onEvent(MangaScreenEvent.SetUnreadFilter(it)) },
            onBookmarkedFilterChanged = { ViewModel.onEvent(MangaScreenEvent.SetBookmarkedFilter(it)) },
            onSortModeChanged = { ViewModel.onEvent(MangaScreenEvent.SetSorting(it)) },
            onDisplayModeChanged = { ViewModel.onEvent(MangaScreenEvent.SetDisplayMode(it)) },
            onSetAsDefault = { ViewModel.onEvent(MangaScreenEvent.SetCurrentSettingsAsDefault(it)) },
            onResetToDefault = { ViewModel.onEvent(MangaScreenEvent.ResetToDefaultSettings) },
            scanlatorFilterActive = successState.scanlatorFilterActive,
            onScanlatorFilterClicked = { showScanlatorsDialog = true },
        )
        MangaViewModel.Dialog.TrackSheet -> {
            ephyra.feature.manga.track.TrackInfoDialog(
                manga = successState.manga,
                source = successState.source,
                onDismissRequest = onDismissRequest,
            )
        }
        MangaViewModel.Dialog.FullCover -> {
            val sm = hiltViewModel<MangaCoverViewModel>()
            val coverSnackbarHostState = remember { SnackbarHostState() }
            LaunchedEffect(successState.manga.id) {
                sm.init(successState.manga.id)
            }
            LaunchedEffect(sm) {
                sm.effects.collect { effect ->
                    when (effect) {
                        is MangaCoverEffect.StartShare -> {
                            val intent = effect.uri.toShareIntent(context, type = "image/*")
                            context.startActivity(intent)
                        }
                        is MangaCoverEffect.ShowSnackbar -> {
                            coverSnackbarHostState.showSnackbar(
                                message = effect.message,
                                withDismissAction = true,
                            )
                        }
                    }
                }
            }
            val manga by sm.state.collectAsStateWithLifecycle()
            if (manga != null) {
                val getContent = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
                    if (it == null) return@rememberLauncherForActivityResult
                    sm.onEvent(MangaCoverScreenEvent.EditCover(it))
                }
                var showCoverSearch by remember { mutableStateOf(value = false) }
                if (showCoverSearch) {
                    val coverSearchSm = hiltViewModel<CoverSearchViewModel>()
                    LaunchedEffect(manga!!.title, successState.source.legacyId) {
                        coverSearchSm.onEvent(
                            CoverSearchScreenEvent.Init(
                                mangaTitle = manga!!.title,
                                currentSourceId = successState.source.legacyId ?: 0L,
                            ),
                        )
                        coverSearchSm.onEvent(CoverSearchScreenEvent.Search)
                    }
                    val coverSearchState by coverSearchSm.state.collectAsStateWithLifecycle()
                    CoverSearchDialog(
                        state = coverSearchState,
                        onCoverSelected = { cover ->
                            sm.onEvent(MangaCoverScreenEvent.SetCoverFromUrl(cover.thumbnailUrl, cover.sourceId))
                            showCoverSearch = false
                        },
                        onSetAsMetadataSource = { cover ->
                            ViewModel.onEvent(MangaScreenEvent.SetMetadataSource(cover.sourceId, cover.mangaUrl))
                            showCoverSearch = false
                        },
                        onRefresh = { coverSearchSm.onEvent(CoverSearchScreenEvent.Refresh) },
                        onDismissRequest = { showCoverSearch = false },
                    )
                } else {
                    MangaCoverDialog(
                        manga = manga!!,
                        snackbarHostState = coverSnackbarHostState,
                        isCustomCover = remember(manga) { manga!!.hasCustomCover(ViewModel.coverCache) },
                        onShareClick = { sm.onEvent(MangaCoverScreenEvent.ShareCover) },
                        onSaveClick = { sm.onEvent(MangaCoverScreenEvent.SaveCover) },
                        onEditClick = {
                            when (it) {
                                EditCoverAction.EDIT -> getContent.launch("image/*")
                                EditCoverAction.DELETE -> sm.onEvent(MangaCoverScreenEvent.DeleteCustomCover)
                                EditCoverAction.SEARCH -> {
                                    showCoverSearch = true
                                }
                            }
                        },
                        onDismissRequest = onDismissRequest,
                    )
                }
            } else {
                LoadingScreen(Modifier.systemBarsPadding())
            }
        }
        is MangaViewModel.Dialog.SetFetchInterval -> {
            SetIntervalDialog(
                interval = dialog.manga.fetchInterval,
                nextUpdate = dialog.manga.expectedNextUpdate,
                onDismissRequest = onDismissRequest,
                onValueChanged = { interval: Int ->
                    ViewModel.onEvent(MangaScreenEvent.SetFetchInterval(dialog.manga, interval))
                }
                    .takeIf { successState.isUpdateIntervalEnabled },
                appInfo = ViewModel.appInfo,
            )
        }
        MangaViewModel.Dialog.EditMetadata -> {
            val manga = successState.mangaUi
            val authorityLabel = remember(manga.canonicalId) {
                manga.canonicalId?.let { ephyra.domain.manga.model.CanonicalId.toLabel(it) }
            }
            EditMetadataDialog(
                title = manga.title,
                author = manga.author,
                artist = manga.artist,
                description = manga.description,
                status = manga.status,
                genres = manga.genre ?: emptyList(),
                lockedFields = manga.lockedFields,
                hasAuthority = manga.canonicalId != null,
                authorityLabel = authorityLabel,
                onSaveTitle = { ViewModel.onEvent(MangaScreenEvent.EditTitle(it)) },
                onSaveAuthor = { ViewModel.onEvent(MangaScreenEvent.EditAuthor(it)) },
                onSaveArtist = { ViewModel.onEvent(MangaScreenEvent.EditArtist(it)) },
                onSaveDescription = { ViewModel.onEvent(MangaScreenEvent.EditDescription(it)) },
                onSaveStatus = { ViewModel.onEvent(MangaScreenEvent.EditStatus(it)) },
                onSaveGenres = { ViewModel.onEvent(MangaScreenEvent.EditGenres(it)) },
                onToggleLock = { ViewModel.onEvent(MangaScreenEvent.ToggleLockedField(it)) },
                onSetAllLocks = { mask -> ViewModel.onEvent(MangaScreenEvent.SetLockedFields(mask)) },
                // No manual Identify/Refresh action (D13): authority matching is being
                // retracted from user-facing surfaces and returns as silent background
                // enrichment. The badge and Unlink remain: unlink is the escape hatch
                // for entries already linked (and for wrong future auto-attaches), so
                // it must stay reachable and reversible.
                onIdentify = null,
                onUnlinkAuthority = if (manga.canonicalId != null) {
                    {
                        ViewModel.onEvent(MangaScreenEvent.DismissDialog)
                        ViewModel.onEvent(MangaScreenEvent.UnlinkAuthority)
                    }
                } else {
                    null
                },
                onDismissRequest = onDismissRequest,
            )
        }
        is MangaViewModel.Dialog.ShareRecommendation -> {
            ephyra.feature.manga.presentation.components.ShareRecommendationDialog(
                manga = dialog.manga,
                readChapters = dialog.readChapters,
                totalChapters = dialog.totalChapters,
                score = dialog.score,
                url = dialog.url,
                onDismissRequest = onDismissRequest,
                onShare = { textToShare ->
                    try {
                        val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(android.content.Intent.EXTRA_TEXT, textToShare)
                        }
                        context.startActivity(
                            android.content.Intent.createChooser(
                                shareIntent,
                                shareLabel,
                            ),
                        )
                    } catch (e: Exception) {
                        context.toast(e.message)
                    }
                },
            )
        }
    }

    if (showScanlatorsDialog) {
        ScanlatorFilterDialog(
            availableScanlators = successState.availableScanlators,
            excludedScanlators = successState.excludedScanlators,
            onDismissRequest = { showScanlatorsDialog = false },
            onConfirm = { ViewModel.onEvent(MangaScreenEvent.SetExcludedScanlators(it)) },
        )
    }
}

private fun continueReading(
    context: Context,
    navController: NavController,
    mediaViewerRegistry: MediaViewerRegistry,
    manga: Manga,
    unreadChapter: Chapter?,
) {
    unreadChapter?.let { openChapter(context, navController, mediaViewerRegistry, manga, it) }
}

private fun openChapter(
    context: Context,
    navController: NavController,
    mediaViewerRegistry: MediaViewerRegistry,
    manga: Manga,
    chapter: Chapter,
) {
    val contentItem = manga.toContentItem()
    val contentUnit = chapter.toContentUnit()
    val launched = mediaViewerRegistry.launch(navController, contentItem, contentUnit)
    if (!launched) {
        context.startActivity(ReaderActivity.newIntent(context, chapter.mangaId, chapter.id))
    }
}

private fun getMangaUrl(manga: Manga?, source: SourceGateway?): String? {
    val m = manga ?: return null
    val s = source?.asHttpSource() ?: return null

    return try {
        s.getMangaUrl(m.toSManga())
    } catch (_: Exception) {
        null
    }
}

private fun openMangaInWebView(navController: NavController, manga: Manga?, source: SourceGateway?) {
    getMangaUrl(manga, source)?.let { url ->
        navController.navigate(
            Screen.WebView(
                url = url,
                title = manga?.title,
                sourceId = source?.legacyId,
            ),
        )
    }
}

private fun shareManga(context: Context, manga: Manga?, source: SourceGateway?) {
    try {
        getMangaUrl(manga, source)?.let { url ->
            val intent = url.toUri().toShareIntent(context, type = "text/plain")
            context.startActivity(intent)
        }
    } catch (e: Exception) {
        context.toast(e.message)
    }
}

private fun performSearch(
    navController: NavController,
    source: SourceGateway,
    query: String,
    global: Boolean,
) {
    if (global) {
        navController.navigate(Screen.GlobalSearch(query))
        return
    }
    // Source-scoped search: route through the source's own catalogue so search filters
    // and language preferences for that source are respected. Local/stub sources have
    // no catalogue to search.
    if (!source.isLocalOrStub()) {
        navController.navigate(Screen.BrowseSource(source.legacyId ?: 0L, query))
    } else {
        navController.navigate(Screen.GlobalSearch(query))
    }
}

private fun performGenreSearch(
    navController: NavController,
    source: SourceGateway,
    genreName: String,
) {
    performSearch(
        navController,
        source,
        genreName,
        global = false,
    )
}

private fun copyMangaUrl(context: Context, manga: Manga?, source: SourceGateway?) {
    val m = manga ?: return
    val s = source?.asHttpSource() ?: return
    val url = s.getMangaUrl(m.toSManga())
    context.copyToClipboard(url, url)
}
