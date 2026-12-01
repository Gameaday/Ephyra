package ephyra.feature.reader.viewer.pager

import android.graphics.PointF
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ephyra.core.common.util.system.logcat
import ephyra.feature.reader.model.ChapterTransition
import ephyra.feature.reader.model.InsertPage
import ephyra.feature.reader.model.ReaderChapter
import ephyra.feature.reader.model.ReaderPage
import ephyra.feature.reader.model.resolveReaderStartIndex
import ephyra.feature.reader.presentation.ChapterTransition
import ephyra.feature.reader.presentation.TransitionDirection
import ephyra.feature.reader.viewer.ViewerNavigation
import ephyra.feature.reader.viewer.zoom.ZoomPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import logcat.LogPriority

/**
 * 100% Pure Jetpack Compose Reader Canvas for Paginated Manga:
 * Supports Left-to-Right (LTR), Right-to-Left (RTL), and Vertical pagers.
 * Completely replaces DirectionalViewPager and SubsamplingScaleImageView.
 */
@Composable
fun ComposePagerReader(
    viewer: PagerViewer,
    onPageSelected: (ReaderPage) -> Unit,
    onPageLongTap: (ReaderPage) -> Unit,
    onToggleMenu: () -> Unit,
    onRequestPreload: (ReaderChapter) -> Unit,
    onNextChapter: () -> Unit,
    onPreviousChapter: () -> Unit,
    onReturnToSeries: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val items by viewer.itemsState.collectAsStateWithLifecycle()
    val chapters by viewer.chaptersState.collectAsStateWithLifecycle()
    var isPagerScrollEnabled by remember { mutableStateOf(true) }

    val currentChapterId = chapters?.currChapter?.chapter?.id

    LaunchedEffect(viewer, onNextChapter, onPreviousChapter) {
        viewer.onNextChapter = onNextChapter
        viewer.onPreviousChapter = onPreviousChapter
    }

    val itemsChapterId = items.firstNotNullOfOrNull {
        when (it) {
            is ReaderPage -> it.chapter.chapter.id
            is ChapterTransition -> it.from.chapter.id
            else -> null
        }
    }

    if (items.isEmpty() || (currentChapterId != null && itemsChapterId != null && itemsChapterId != currentChapterId)) {
        Box(modifier = modifier.fillMaxSize())
        return
    }

    val initialIndex = remember(currentChapterId, items, chapters) {
        resolveReaderStartIndex(items, chapters?.currChapter)
    }

    androidx.compose.runtime.key(currentChapterId) {
        val pagerState = rememberPagerState(
            initialPage = initialIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)),
            pageCount = { items.size },
        )

        // Handle external page navigation requests (slider scrubbing, d-pad, volume keys).
        //
        // The request is scoped to a chapter because the flow replays its last value: an index
        // computed against the previous chapter's item list (which includes its transition cards)
        // must never be replayed into this chapter's pager, where the same index is one page
        // further in. Ignoring a foreign chapter's request is what keeps "swiping off the
        // transition" from changing where the next chapter opens.
        //
        // `collectLatest`, not `collect`: `animateScrollToPage` suspends until the animation
        // finishes, and a plain `collect` therefore reads the *next* target only after the current
        // animation completes. During a drag that means a queue of stale targets played in order —
        // the pager chases where the thumb was, not where it is, which is the reported scrub
        // jitter. Cancelling the in-flight animation on a newer target makes the newest one win.
        LaunchedEffect(viewer, pagerState, currentChapterId) {
            viewer.targetPageRequest.collectLatest { request ->
                if (request.chapterId != currentChapterId) return@collectLatest
                try {
                    if (request.index in 0 until pagerState.pageCount) {
                        if (request.animate) {
                            pagerState.animateScrollToPage(request.index)
                        } else {
                            pagerState.scrollToPage(request.index)
                        }
                    }
                } catch (e: CancellationException) {
                    if (!currentCoroutineContext().isActive) throw e
                } catch (e: Exception) {
                    logcat(LogPriority.WARN, e) { "Failed to scroll to target page" }
                }
            }
        }

        // Keep pager aligned with active item if items shift (page absorbs, splits, or resets)
        LaunchedEffect(items) {
            val cur = viewer.currentPage
            if (cur != null) {
                val newIdx = items.indexOf(cur)
                if (newIdx != -1 && newIdx != pagerState.currentPage) {
                    try {
                        pagerState.scrollToPage(newIdx)
                    } catch (e: Exception) {
                        logcat(LogPriority.WARN, e) { "Failed to scroll to page $newIdx" }
                    }
                }
            }
        }

        // Handle user swiping / page settlement
        LaunchedEffect(pagerState, items) {
            snapshotFlow { pagerState.currentPage }
                .distinctUntilChanged()
                .collect { position ->
                    val item = items.getOrNull(position) ?: return@collect
                    when (item) {
                        is ReaderPage -> {
                            viewer.onPageSelected(item)
                            onPageSelected(item)
                            val currPages = chapters?.currChapter?.pages
                            if (currPages != null && (currPages.size - item.number) < 5) {
                                chapters?.nextChapter?.let(onRequestPreload)
                            }
                        }
                        is ChapterTransition.Prev -> {
                            viewer.currentPage = item
                            item.to?.let(onRequestPreload)
                        }
                        is ChapterTransition.Next -> {
                            viewer.currentPage = item
                            item.to?.let(onRequestPreload)
                        }
                    }
                }
        }

        fun handleTap(tapOffset: Offset, containerSize: Size) {
            val normX = if (containerSize.width > 0) tapOffset.x / containerSize.width else 0.5f
            val normY = if (containerSize.height > 0) tapOffset.y / containerSize.height else 0.5f
            when (viewer.config.navigator.getAction(PointF(normX, normY))) {
                ViewerNavigation.NavigationRegion.MENU -> onToggleMenu()
                ViewerNavigation.NavigationRegion.NEXT -> viewer.moveToNext()
                ViewerNavigation.NavigationRegion.PREV -> viewer.moveToPrevious()
                ViewerNavigation.NavigationRegion.RIGHT -> viewer.moveRight()
                ViewerNavigation.NavigationRegion.LEFT -> viewer.moveLeft()
            }
        }

        val isCurrentChapterDownloaded = remember(chapters) {
            chapters?.currChapter?.state is ReaderChapter.State.Loaded
        }
        val isPreviousChapterDownloaded = remember(chapters) {
            chapters?.prevChapter?.state is ReaderChapter.State.Loaded
        }
        val isNextChapterDownloaded = remember(chapters) {
            chapters?.nextChapter?.state is ReaderChapter.State.Loaded
        }

        // Transition arrows follow the active pager's reading flow: R2L pagers read
        // right-to-left (the earlier chapter is to the right), vertical pagers read
        // downward (the earlier chapter is above), everything else is standard L2R.
        val transitionDirection = when (viewer) {
            is VerticalPagerViewer -> TransitionDirection.VERTICAL
            is R2LPagerViewer -> TransitionDirection.RTL
            else -> TransitionDirection.LTR
        }

        val density = LocalDensity.current

        val pageContent: @Composable (Int) -> Unit = { position ->
            when (val item = items.getOrNull(position)) {
                is ChapterTransition.Prev -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(viewer) {
                                detectTapGestures { offset ->
                                    handleTap(offset, size.toSize())
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        ChapterTransition(
                            transition = item,
                            currChapterDownloaded = isCurrentChapterDownloaded,
                            goingToChapterDownloaded = isPreviousChapterDownloaded,
                            onTransitionClick = onPreviousChapter,
                            onReturnClick = { viewer.moveToNext() },
                            onReturnToSeries = onReturnToSeries,
                            direction = transitionDirection,
                        )
                    }
                }

                is ChapterTransition.Next -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(viewer) {
                                detectTapGestures { offset ->
                                    handleTap(offset, size.toSize())
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        ChapterTransition(
                            transition = item,
                            currChapterDownloaded = isCurrentChapterDownloaded,
                            goingToChapterDownloaded = isNextChapterDownloaded,
                            onTransitionClick = onNextChapter,
                            onReturnClick = { viewer.moveToPrevious() },
                            onReturnToSeries = onReturnToSeries,
                            direction = transitionDirection,
                        )
                    }
                }

                is ReaderPage -> {
                    ZoomableMangaPage(
                        page = item,
                        cropBorders = viewer.config.imageCropBorders,
                        onTap = ::handleTap,
                        onLongTap = { onPageLongTap(item) },
                        onScaleChanged = { scale ->
                            // Only disable swiping between pages when genuinely zoomed
                            // (see ZoomPolicy.INTERACTION_LOCK).
                            isPagerScrollEnabled = !ZoomPolicy.locksInteraction(scale)
                        },
                        isNavigationTap = { tapOffset, containerSize ->
                            val normX = if (containerSize.width > 0) tapOffset.x / containerSize.width else 0.5f
                            val normY = if (containerSize.height > 0) tapOffset.y / containerSize.height else 0.5f
                            viewer.config.navigator.getAction(PointF(normX, normY)) !=
                                ViewerNavigation.NavigationRegion.MENU
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                null -> Unit
            }
        }

        val overscrollConnection = remember(viewer, onNextChapter, onPreviousChapter, items) {
            object : NestedScrollConnection {
                var accumulatedOverscroll = 0f

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source == NestedScrollSource.UserInput) {
                        val currPage = pagerState.currentPage
                        val lastIdx = items.lastIndex

                        if (currPage == lastIdx && items.getOrNull(lastIdx) is ChapterTransition.Next) {
                            val delta = when (viewer) {
                                is VerticalPagerViewer -> available.y
                                is R2LPagerViewer -> available.x
                                else -> available.x
                            }
                            val isForwardOverscroll = when (viewer) {
                                is VerticalPagerViewer -> delta < 0
                                is R2LPagerViewer -> delta > 0
                                else -> delta < 0
                            }
                            if (isForwardOverscroll) {
                                accumulatedOverscroll += delta
                            }
                        } else if (currPage == 0 && items.firstOrNull() is ChapterTransition.Prev) {
                            val delta = when (viewer) {
                                is VerticalPagerViewer -> available.y
                                is R2LPagerViewer -> available.x
                                else -> available.x
                            }
                            val isBackwardOverscroll = when (viewer) {
                                is VerticalPagerViewer -> delta > 0
                                is R2LPagerViewer -> delta < 0
                                else -> delta > 0
                            }
                            if (isBackwardOverscroll) {
                                accumulatedOverscroll += delta
                            }
                        }
                    }
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    val threshold = with(density) { 60.dp.toPx() }
                    val currPage = pagerState.currentPage
                    val lastIdx = items.lastIndex

                    if (currPage == lastIdx && items.getOrNull(lastIdx) is ChapterTransition.Next) {
                        val triggered = when (viewer) {
                            is VerticalPagerViewer -> accumulatedOverscroll < -threshold || available.y < -800f
                            is R2LPagerViewer -> accumulatedOverscroll > threshold || available.x > 800f
                            else -> accumulatedOverscroll < -threshold || available.x < -800f
                        }
                        if (triggered) {
                            onNextChapter()
                        }
                    } else if (currPage == 0 && items.firstOrNull() is ChapterTransition.Prev) {
                        val triggered = when (viewer) {
                            is VerticalPagerViewer -> accumulatedOverscroll > threshold || available.y > 800f
                            is R2LPagerViewer -> accumulatedOverscroll < -threshold || available.x < -800f
                            else -> accumulatedOverscroll > threshold || available.x > 800f
                        }
                        if (triggered) {
                            onPreviousChapter()
                        }
                    }
                    accumulatedOverscroll = 0f
                    return Velocity.Zero
                }
            }
        }

        when (viewer) {
            is R2LPagerViewer -> {
                // Natural Japanese / Manga Right-to-Left paging:
                // RTL LayoutDirection ensures page 0 starts on the right, swiping left advances forward
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 1,
                        userScrollEnabled = isPagerScrollEnabled,
                        key = { position -> getPagerItemKey(items.getOrNull(position)) },
                        modifier = modifier.fillMaxSize().nestedScroll(overscrollConnection),
                    ) { position ->
                        // Re-nest into LTR so text / transitions inside the page aren't mirrored
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            pageContent(position)
                        }
                    }
                }
            }

            is VerticalPagerViewer -> {
                VerticalPager(
                    state = pagerState,
                    beyondViewportPageCount = 1,
                    userScrollEnabled = isPagerScrollEnabled,
                    key = { position -> getPagerItemKey(items.getOrNull(position)) },
                    modifier = modifier.fillMaxSize().nestedScroll(overscrollConnection),
                ) { position ->
                    pageContent(position)
                }
            }

            else -> {
                // Left-to-Right (Western Comic / Manhwa)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 1,
                        userScrollEnabled = isPagerScrollEnabled,
                        key = { position -> getPagerItemKey(items.getOrNull(position)) },
                        modifier = modifier.fillMaxSize().nestedScroll(overscrollConnection),
                    ) { position ->
                        pageContent(position)
                    }
                }
            }
        }
    }
}

// Identity only. A state term in the key (the merged-bitmap flag used to live here) made the
// item swap identity the moment the state flipped: Compose tore the page composition down and
// rebuilt it as a new item, which can land mid-drag as a blink or a blank page on the page the
// finger is dragging toward (owner report 2026-12-01: the slide between pages is not always
// smooth and should cover all pages). The page composable recomposes in place when the bitmap
// merges; it does not need a new identity to pick it up.
private fun getPagerItemKey(item: Any?): Any {
    return when (item) {
        is ReaderPage -> "page_${item.chapter.chapter.id}_${item.index}"
        is ChapterTransition.Prev -> "prev_${item.from.chapter.id}"
        is ChapterTransition.Next -> "next_${item.from.chapter.id}"
        is InsertPage -> "insert_${item.parent.index}_${item.index}"
        else -> item?.hashCode() ?: "null"
    }
}
