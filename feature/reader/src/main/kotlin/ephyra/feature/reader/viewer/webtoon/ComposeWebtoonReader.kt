package ephyra.feature.reader.viewer.webtoon

import android.graphics.PointF
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.fastAny
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import ephyra.core.common.util.lang.withIOContext
import ephyra.core.common.util.system.DeviceUtil
import ephyra.core.common.util.system.ImageUtil
import ephyra.core.common.util.system.logcat
import ephyra.domain.reader.media.AnimationKind
import ephyra.domain.reader.media.AnimationPolicy
import ephyra.domain.reader.media.AnimationVerdict
import ephyra.domain.reader.media.PageDecodeWidth
import ephyra.domain.reader.media.PageImageFormat
import ephyra.domain.reader.media.PageMetadata
import ephyra.domain.reader.media.PageRenderPath
import ephyra.domain.reader.media.PageSource
import ephyra.domain.reader.media.PageZoomPolicy
import ephyra.domain.reader.media.PixelSize
import ephyra.domain.reader.media.RenderPathPolicy
import ephyra.domain.reader.media.supportsRegionDecode
import ephyra.domain.reader.media.toPageImageFormat
import ephyra.feature.reader.model.ChapterTransition
import ephyra.feature.reader.model.PageState
import ephyra.feature.reader.model.ReaderChapter
import ephyra.feature.reader.model.ReaderPage
import ephyra.feature.reader.model.resolveReaderStartIndex
import ephyra.feature.reader.presentation.ChapterTransition
import ephyra.feature.reader.presentation.TransitionDirection
import ephyra.feature.reader.viewer.ChapterPositionTracker
import ephyra.feature.reader.viewer.ReaderPageErrorView
import ephyra.feature.reader.viewer.ReaderPageLoadingView
import ephyra.feature.reader.viewer.ViewerNavigation
import ephyra.feature.reader.viewer.pageImageErrorPainter
import ephyra.feature.reader.viewer.pageImagePlaceholderPainter
import ephyra.feature.reader.viewer.readerPageMemoryCacheKey
import ephyra.feature.reader.viewer.render.PagePixelSurface
import ephyra.feature.reader.viewer.render.SliceSizing
import ephyra.presentation.core.data.coil.cropBorders
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import logcat.LogPriority
import okio.Buffer
import java.io.ByteArrayInputStream
import kotlin.math.abs

/**
 * 100% Pure Jetpack Compose continuous vertical strip reader for Webtoon and Manhwa.
 * Replaces legacy WebtoonRecyclerView and WebtoonLayoutManager with GPU-accelerated LazyColumn.
 */
@Composable
fun ComposeWebtoonReader(
    viewer: WebtoonViewer,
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
    val currentChapterId = chapters?.currChapter?.chapter?.id
    val itemsChapterId = items.firstNotNullOfOrNull {
        when (it) {
            is ReaderPage -> it.chapter.chapter.id
            is ChapterTransition -> it.from.chapter.id
            else -> null
        }
    }

    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val windowInfo = LocalWindowInfo.current
    val screenHeightPx = windowInfo.containerSize.height.toFloat()
    val scrollDistance = screenHeightPx * 0.75f

    // Shared horizontal zoom across the chapter: continuous vertical flow stays authoritative,
    // so changing zoom never changes any LazyColumn item's height or causes neighboring strips
    // to overlap. The cover/detail width is enlarged while vertical scroll remains natural.
    val zoomState = rememberWebtoonZoomState(
        chapterId = currentChapterId,
        zoomEnabled = viewer.config.doubleTapZoom,
    )
    val zoomEnabled = viewer.config.doubleTapZoom

    LaunchedEffect(viewer, onNextChapter, onPreviousChapter) {
        viewer.onNextChapter = onNextChapter
        viewer.onPreviousChapter = onPreviousChapter
    }

    if (items.isEmpty() || (currentChapterId != null && itemsChapterId != null && itemsChapterId != currentChapterId)) {
        Box(modifier = modifier.fillMaxSize())
        return
    }

    val initialIndex = remember(currentChapterId, items, chapters) {
        resolveReaderStartIndex(items, chapters?.currChapter)
    }

    // Shared with the per-chapter key block below and re-armed per chapter, so a revisit
    // re-holds its start position; see [WebtoonStartPositionHold] for the contract.
    val startHold = remember { WebtoonStartPositionHold() }

    val isCurrentChapterDownloaded = remember(chapters) {
        chapters?.currChapter?.state is ReaderChapter.State.Loaded
    }
    val isPreviousChapterDownloaded = remember(chapters) {
        chapters?.prevChapter?.state is ReaderChapter.State.Loaded
    }
    val isNextChapterDownloaded = remember(chapters) {
        chapters?.nextChapter?.state is ReaderChapter.State.Loaded
    }

    androidx.compose.runtime.key(currentChapterId) {
        val lazyListState = rememberLazyListState(
            initialFirstVisibleItemIndex = initialIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)),
        )

        // A4: one gesture host per chapter. It holds the committed transform — the restore point
        // for an abandoned gesture — so `GestureCancelled` finally restores in production instead
        // of being the no-op that a hardcoded `committed = null` made it.
        val zoomHost = remember(zoomState, lazyListState) {
            WebtoonZoomGestureHost(zoomState) { correction ->
                if (correction != 0f) {
                    startHold.onUserScrollIntent()
                    scope.launch { lazyListState.scrollBy(correction) }
                }
            }
        }

        // Direction-aware byte warm-up: LazyColumn only composes the visible window, and
        // loadPage() fires from inside the item — so sections skipped during a fast fling
        // never queue and sit blank. Watching the first/last visible indices lets us queue
        // the *next* N pages' downloads ahead of composition (bytes land in cachedBytes /
        // chapter disk cache before the item exists). Tier-scaled so LOW devices don't
        // burst the network and trip the source rate limit.
        val prefetchWindow = when (DeviceUtil.performanceTier(context)) {
            DeviceUtil.PerformanceTier.LOW -> 1
            DeviceUtil.PerformanceTier.MEDIUM -> 2
            DeviceUtil.PerformanceTier.HIGH -> 3
        }
        LaunchedEffect(lazyListState, items, prefetchWindow) {
            snapshotFlow { lazyListState.layoutInfo.visibleItemsInfo.map { it.index } }
                .distinctUntilChanged()
                .collect { visible ->
                    if (visible.isEmpty()) return@collect
                    val pages = items.mapNotNull { it as? ReaderPage }
                    if (pages.isEmpty()) return@collect
                    val lastVisible = visible.max()
                    val firstVisible = visible.min()
                    // Forward: next unread window past the viewport.
                    var queued = 0
                    for (index in (lastVisible + 1)..(lastVisible + prefetchWindow)) {
                        val item = items.getOrNull(index) as? ReaderPage ?: continue
                        if (item.status == PageState.Queue) {
                            withIOContext { item.chapter.pageLoader?.loadPage(item) }
                            if (++queued >= prefetchWindow) break
                        }
                    }
                    // Backward: single page behind (covers 200-segment back-scroll).
                    (firstVisible - 1 downTo maxOf(0, firstVisible - 1)).forEach { index ->
                        val item = items.getOrNull(index) as? ReaderPage ?: return@forEach
                        if (item.status == PageState.Queue) {
                            withIOContext { item.chapter.pageLoader?.loadPage(item) }
                        }
                    }
                }
        }

        // A freshly opened chapter must start pinned at its resolved top slice. Reserving
        // slice heights upstream is not enough on its own: while the first slices decode, the
        // lazy list can still anchor itself lower in a long strip, which is exactly the
        // "viewport jumps to the bottom" symptom. Scrolling explicitly here locks the anchor
        // until the initial layout pass has settled.
        // One-shot positioning: run once per chapter, never on late page arrivals.
        // Re-firing on items.size changes (pages arriving async) yanks the scroll position
        // mid-chapter, which reads as jumps between sections. The shared tracker resets its
        // marker on chapter change, so revisits still re-position exactly once without
        // accumulating ids over a long session.
        val positionTracker = remember { ChapterPositionTracker() }
        // The list stays scroll-locked until the one-shot positioning has run: the crossing
        // gesture's residual input must not scroll a chapter the user has not started reading.
        var positioned by remember { mutableStateOf(false) }
        LaunchedEffect(currentChapterId, items.size) {
            if (!positioned) {
                if (currentChapterId != null && positionTracker.claimPosition(currentChapterId)) {
                    lazyListState.scrollToItem(
                        index = initialIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)),
                        scrollOffset = 0,
                    )
                }
                positioned = true
            }
        }

        // Start-position hold (owner report: swiping down into the next chapter could land on
        // "segment 4" instead of the very top). While a chapter's strips are still
        // placeholder-sized, several items fit the viewport at once, and settling layout can
        // move the fresh list before any image decodes; the real strip heights then lock the
        // viewport onto a later placeholder, and the one-shot above never re-fires. The hold
        // re-asserts the resolved start item whenever the visible index drifts, until the
        // user's first scroll intent in this chapter -- after that the chapter scrolls
        // wherever the user takes it.
        LaunchedEffect(lazyListState, items, initialIndex) {
            val target = initialIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
            if (currentChapterId != null) {
                startHold.onChapter(currentChapterId)
            }
            snapshotFlow { lazyListState.firstVisibleItemIndex }
                .collect { first ->
                    if (
                        currentChapterId != null &&
                        startHold.shouldReassert(currentChapterId, first, target)
                    ) {
                        lazyListState.scrollToItem(index = target, scrollOffset = 0)
                    }
                }
        }
        // The hold's disarm latch: a drag on the list itself.
        LaunchedEffect(lazyListState) {
            lazyListState.interactionSource.interactions.collect { interaction ->
                if (interaction is DragInteraction.Start) startHold.onUserScrollIntent()
            }
        }

        // Listen to external scroll-to-index requests (e.g. from page slider scrubbing)
        LaunchedEffect(viewer, lazyListState) {
            viewer.scrollToIndexRequest.collect { targetIndex ->
                if (targetIndex in items.indices) {
                    startHold.onUserScrollIntent()
                    lazyListState.scrollToItem(targetIndex)
                }
            }
        }

        // Listen to external scroll-by requests (e.g. from volume keys or D-pad)
        LaunchedEffect(viewer, lazyListState, scrollDistance) {
            viewer.scrollByRequest.collect { factor ->
                startHold.onUserScrollIntent()
                lazyListState.animateScrollBy(factor * scrollDistance)
            }
        }

        // Observe scroll settling and report active page / preload triggers
        LaunchedEffect(lazyListState, items) {
            snapshotFlow { lazyListState.firstVisibleItemIndex }
                .distinctUntilChanged()
                .collect { firstIndex ->
                    val item = items.getOrNull(firstIndex) ?: return@collect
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
                            viewer.onTransitionSelected(item)
                            item.to?.let(onRequestPreload)
                        }
                        is ChapterTransition.Next -> {
                            viewer.onTransitionSelected(item)
                            item.to?.let(onRequestPreload)
                        }
                    }
                }
        }

        // Coverage-based completion. A webtoon counts as finished only once the final slice
        // has been fully revealed inside the viewport. Watching the *last* visible item rather
        // than the first keeps completion working for short trailing slices, which can never
        // occupy the top of the viewport on their own and therefore never trip a
        // first-visible-item check.
        val isChapterCovered by remember(lazyListState) {
            derivedStateOf {
                val layoutInfo = lazyListState.layoutInfo
                val totalItems = layoutInfo.totalItemsCount
                if (totalItems == 0) return@derivedStateOf false

                val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()
                    ?: return@derivedStateOf false
                lastVisible.index == totalItems - 1 &&
                    (lastVisible.offset + lastVisible.size) <= layoutInfo.viewportEndOffset
            }
        }

        LaunchedEffect(lazyListState, items) {
            snapshotFlow { isChapterCovered }
                .distinctUntilChanged()
                .collect { covered ->
                    if (!covered) return@collect
                    val lastPage = items.lastOrNull { it is ReaderPage } as? ReaderPage
                        ?: return@collect
                    onPageSelected(lastPage)
                }
        }

        val density = LocalDensity.current
        val webtoonOverscrollConnection = remember(onNextChapter, onPreviousChapter, density) {
            object : NestedScrollConnection {
                var accumulatedOverscroll = 0f

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source == NestedScrollSource.UserInput) {
                        if (!lazyListState.canScrollForward && available.y < 0) {
                            accumulatedOverscroll += available.y
                        } else if (!lazyListState.canScrollBackward && available.y > 0) {
                            accumulatedOverscroll += available.y
                        }
                    }
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    val threshold = with(density) { 60.dp.toPx() }
                    if (!lazyListState.canScrollForward &&
                        (accumulatedOverscroll < -threshold || available.y < -800f)
                    ) {
                        onNextChapter()
                    } else if (!lazyListState.canScrollBackward &&
                        (accumulatedOverscroll > threshold || available.y > 800f)
                    ) {
                        onPreviousChapter()
                    }
                    accumulatedOverscroll = 0f
                    return Velocity.Zero
                }
            }
        }

        // Pinch zoom + horizontal pan is applied per page item (visual only): content
        // rescales without changing LazyColumn layout, so zoom can never shift section
        // positions while scrolling between strips. Double-tap toggles 1x/2x fit.
        Box(modifier = modifier.fillMaxSize()) {
            // One transform for the whole document, on the scroll container.
            //
            // It used to live on each page item, which is the direct cause of the reported overlap:
            // a scaled item paints outside the LazyColumn slot it occupies while the list retains
            // the unscaled layout, so neighbours collide. Scaling the container instead keeps every
            // item at its true document position, and the list keeps owning measurement and scroll.
            //
            // The transform origin is top-start so the list's own scroll offset stays meaningful in
            // document units, and `clip` keeps the scaled result inside the viewport.
            LazyColumn(
                state = lazyListState,
                userScrollEnabled = positioned,
                // A4: the one container transform now lives in `webtoonDocumentTransform` —
                // the same code path an E2 pinch injection can drive, rather than a transform
                // only reachable through this composition.
                modifier = Modifier
                    .fillMaxSize()
                    .webtoonDocumentTransform(zoomState)
                    .nestedScroll(webtoonOverscrollConnection),
            ) {
                itemsIndexed(
                    items = items,
                    key = { index, item ->
                        when (item) {
                            is ReaderPage -> "page_${item.chapter.chapter.id}_${item.index}"
                            is ChapterTransition.Prev -> "prev_trans_${item.from.chapter.id}"
                            is ChapterTransition.Next -> "next_trans_${item.from.chapter.id}"
                            else -> "webtoon_item_$index"
                        }
                    },
                    // Separate composition pools so flings don't reuse a spinner/transition
                    // composition for a weight-shared slice column (or vice versa) — the
                    // main source of blank/mis-measured items on fast scroll.
                    contentType = { _, item ->
                        webtoonContentType(item, viewer.config.imageCropBorders)
                    },
                ) { _, item ->
                    when (item) {
                        is ReaderPage -> {
                            WebtoonPageItem(
                                page = item,
                                cropBorders = viewer.config.imageCropBorders,
                                zoomHost = zoomHost,
                                zoomEnabled = zoomEnabled,
                                onLongTap = { onPageLongTap(item) },
                                onSingleTap = { tapOffset, containerSize ->
                                    val normX = if (containerSize.width > 0) tapOffset.x / containerSize.width else 0.5f
                                    val normY = if (containerSize.height >
                                        0
                                    ) {
                                        tapOffset.y / containerSize.height
                                    } else {
                                        0.5f
                                    }
                                    when (viewer.config.navigator.getAction(PointF(normX, normY))) {
                                        ViewerNavigation.NavigationRegion.MENU -> onToggleMenu()
                                        ViewerNavigation.NavigationRegion.NEXT,
                                        ViewerNavigation.NavigationRegion.RIGHT,
                                        -> {
                                            if (!lazyListState.canScrollForward) {
                                                onNextChapter()
                                            } else {
                                                startHold.onUserScrollIntent()
                                                scope.launch { lazyListState.animateScrollBy(scrollDistance) }
                                            }
                                        }
                                        ViewerNavigation.NavigationRegion.PREV,
                                        ViewerNavigation.NavigationRegion.LEFT,
                                        -> {
                                            if (!lazyListState.canScrollBackward) {
                                                onPreviousChapter()
                                            } else {
                                                startHold.onUserScrollIntent()
                                                scope.launch { lazyListState.animateScrollBy(-scrollDistance) }
                                            }
                                        }
                                    }
                                },
                            )
                        }
                        is ChapterTransition.Prev -> {
                            ChapterTransition(
                                transition = item,
                                currChapterDownloaded = isCurrentChapterDownloaded,
                                goingToChapterDownloaded = isPreviousChapterDownloaded,
                                onTransitionClick = onPreviousChapter,
                                onReturnClick = {
                                    startHold.onUserScrollIntent()
                                    scope.launch { lazyListState.animateScrollBy(scrollDistance) }
                                },
                                onReturnToSeries = onReturnToSeries,
                                direction = TransitionDirection.VERTICAL,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 32.dp),
                            )
                        }
                        is ChapterTransition.Next -> {
                            ChapterTransition(
                                transition = item,
                                currChapterDownloaded = isCurrentChapterDownloaded,
                                goingToChapterDownloaded = isNextChapterDownloaded,
                                onTransitionClick = onNextChapter,
                                onReturnClick = {
                                    startHold.onUserScrollIntent()
                                    scope.launch { lazyListState.animateScrollBy(-scrollDistance) }
                                },
                                onReturnToSeries = onReturnToSeries,
                                direction = TransitionDirection.VERTICAL,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 32.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Stable per-page identity for the slice renderer's sample-continuity state.
 *
 * Only the page identity belongs here. The bytes, the intrinsic size and the crop rect are already
 * separate keys of the plan and of the decode, and repeating them here would give two copies of the
 * same fact that could drift apart.
 */
private fun webtoonPageKey(page: ReaderPage): String =
    "${page.chapter.chapter.id}:${page.index}:${page.number}"

@Composable
private fun WebtoonPageItem(
    page: ReaderPage,
    cropBorders: Boolean,
    zoomHost: WebtoonZoomGestureHost,
    zoomEnabled: Boolean,
    onLongTap: () -> Unit,
    onSingleTap: (Offset, Size) -> Unit,
    modifier: Modifier = Modifier,
) {
    val zoomState = zoomHost.zoomState
    val status by page.statusFlow.collectAsStateWithLifecycle()
    val progress by page.progressFlow.collectAsStateWithLifecycle()

    LaunchedEffect(page) {
        withIOContext {
            page.chapter.pageLoader?.loadPage(page)
        }
    }

    // Visibility watchdog: sections skipped during a fast fling may sit composed-but-blank
    // (stale Queue/LoadPage, never queued). When this item is actually on screen and still
    // not Ready after the grace period, re-queue at high priority so parking on a blank
    // middle section loads it — no scroll-away-and-back needed.
    var itemIsVisible by remember(page) { mutableStateOf(false) }
    LaunchedEffect(page, itemIsVisible, status) {
        if (!itemIsVisible) return@LaunchedEffect
        // Only a *stale* `Queue` is this watchdog's problem, and the test is for that state
        // specifically rather than for "not Ready". `LoadPage` and `DownloadImage` mean a load is
        // genuinely in flight -- including the retry ladder, which holds a page off its Retry button
        // for seconds -- and re-queueing those would fight the attempt rather than rescue anything.
        // This used to check `Ready`/`Error` and rely on `loadPage` declining to re-queue a page
        // that was not `Queue`; stating the positive case drops that dependency, and stops the
        // watchdog triggering pointless neighbour preloads in the middle of a ladder.
        if (status !is PageState.Queue) return@LaunchedEffect
        kotlinx.coroutines.delay(WebtoonVisibility.WATCHDOG_GRACE_MS)
        val current = page.status
        if (current !is PageState.Queue) return@LaunchedEffect
        if (page.resource.cachedBytes == null && page.resource.mergedBitmap == null) {
            withIOContext {
                page.chapter.pageLoader?.loadPage(page)
            }
        }
    }

    val intrinsicDimensions by produceState<Pair<Int, Int>?>(
        initialValue = page.aspectRatio?.let { page.resource.width to page.resource.height },
        page,
        page.resource.cachedBytes,
        page.resource.mergedBitmap,
        // React to the page status transition (Queue -> ... -> Ready). The loader worker
        // sets [page.resource.stream] immediately before flipping [page.status] to Ready; without
        // this key the produceState block never re-runs after the first compose, so a
        // strip whose bytes arrive after first layout stays blank until the composition is
        // discarded (scroll off & back). `page.status` is collected from statusFlow and is
        // stable per transition, so this only triggers the cheap null-gated re-check.
        status,
        // Subscribe to the render version so a background smart-merge write invalidates this
        // page in place instead of waiting for a navigation.
        page.resource.renderVersion.value,
    ) {
        if (value == null) {
            val bytes = page.resource.cachedBytes ?: withIOContext {
                runCatching {
                    page.resource.stream?.invoke()?.use { it.readBytes() }
                }.getOrNull()
            }
            if (bytes != null) {
                page.chapter.cacheBytes(page, bytes)
                value = withIOContext {
                    ByteArrayInputStream(bytes).use(ImageUtil::getImageDimensions)
                }
            }
        }

        value?.let { (width, height) -> page.recordDimensionsOnce(width, height) }
    }

    var transformedDimensions by remember(page, cropBorders) { mutableStateOf<Pair<Int, Int>?>(null) }
    val layoutDimensions = if (cropBorders) transformedDimensions ?: intrinsicDimensions else intrinsicDimensions
    val itemModifier = modifier
        .webtoonItemBox(webtoonAspectRatio(layoutDimensions))

    // The item's own size, needed to convert a tap position into container coordinates for the
    // navigation-zone hit test. Read from layout rather than from the pointer scope's `size`,
    // which reports the size of the *input* node and is not guaranteed to be the laid-out box on
    // the first event of a gesture.
    var itemSize by remember { mutableStateOf(IntSize.Zero) }

    Box(
        modifier = itemModifier
            .onGloballyPositioned { coordinates ->
                // The viewport width is the reference for horizontal pan bounds. Do not derive
                // bounds from a slice: all slices in this page share the same document width.
                zoomState.setViewportWidth(coordinates.size.width.toFloat())
                itemSize = coordinates.size
                // Track on-screen visibility for the watchdog: actually intersecting the
                // window (not merely composed nearby via the prefetch window).
                itemIsVisible = coordinates.isAttached && !coordinates.boundsInWindow().isEmpty
            }
            .then(
                // `doubleTapZoom` off must mean *no pinch zoom at all*, which is what the previous
                // `if (!zoomEnabled) detectTapGestures(...)` branch did. Dropping the branch because
                // the arbiter subsumed the gesture handling is what made `zoomEnabled` an unused
                // parameter -- and an unused parameter here is a silently dead user setting, not a
                // cosmetic leftover. The compiler flagged it; a settings toggle nobody reads is
                // exactly the `ROADMAP.md` rule-3 case ("do not preserve an option merely because
                // it exists", and equally do not ignore one because a refactor stopped reading it).
                if (zoomEnabled) {
                    Modifier
                } else {
                    Modifier.pointerInput(page.index) {
                        detectTapGestures(
                            onTap = { tapOffset -> onSingleTap(tapOffset, itemSize.toSize()) },
                            onLongPress = { onLongTap() },
                        )
                    }
                },
            )
            .webtoonGestureStream(
                // Disabled when `doubleTapZoom` is off, so the tap-only branch above owns the
                // surface. Both cannot be attached at once: two `pointerInput` blocks would each
                // see the same gesture and the zoom could still start.
                enabled = zoomEnabled,
                // The chapter is the document: every strip in a webtoon shares one transform, so
                // the revision is the chapter identity. Keying it on the page instead would let the
                // arbiter keep a transform alive across a strip boundary, which is precisely the
                // "zoom a strip that has already been replaced" case.
                documentRevision = { page.chapter.chapter.id.toString() },
                getScale = { zoomState.scale },
                onEffect = { effect ->
                    // A4: the effect handling is the chapter host's, so the committed transform
                    // is held across items and the same path is drivable from a pinch injection
                    // without standing up the whole reader composition.
                    zoomHost.handleEffect(
                        effect = effect,
                        itemSize = { itemSize },
                        onSingleTap = onSingleTap,
                        onLongTap = onLongTap,
                    )
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        when (val currentStatus = status) {
            is PageState.Queue, is PageState.LoadPage -> {
                // Visible-but-loading keeps the reserved box (no 300dp jump) with a
                // spinner: blank-background-forever becomes spinner → image, so the
                // visibility watchdog's work is obvious during testing.
                ReaderPageLoadingView(progress = progress)
            }

            is PageState.DownloadImage -> {
                ReaderPageLoadingView(progress = progress)
            }

            is PageState.Error -> {
                val isRateLimited = remember(currentStatus) {
                    isRateLimitError(currentStatus.error)
                }
                ReaderPageErrorView(
                    modifier = Modifier,
                    error = currentStatus.error,
                    pageNumber = page.number,
                    onRetry = { page.chapter.pageLoader?.retryPage(page) },
                    // 429/503: the source asked us to back off — an instant Retry storm
                    // only extends the ban. Debounce with a countdown, matching the
                    // RateLimitBackoffInterceptor's escalation posture.
                    retryContent = if (isRateLimited) {
                        {
                            RateLimitedRetry(
                                page = page,
                                onRetry = { page.chapter.pageLoader?.retryPage(page) },
                                // Re-arm per failure, not per page: a cooldown spent on the first
                                // rate-limited failure must not leave every later one with an
                                // already-enabled button.
                                restartKey = currentStatus,
                            )
                        }
                    } else {
                        null
                    },
                )
            }

            PageState.Ready -> {
                var readyBytesReadFailed by remember(page) { mutableStateOf(false) }
                val readyBytes by produceState<ByteArray?>(
                    initialValue = page.resource.mergedBitmap?.let { null } ?: page.resource.cachedBytes,
                    page,
                    page.resource.mergedBitmap,
                    // Retry that re-downloads yields new bytes: include the size tag so the
                    // state re-resolves instead of serving the stale entry (blank section
                    // that only loads after scroll-away-and-back).
                    page.resource.cachedBytes?.size,
                    // Re-run when the page crosses into Ready: the worker sets [page.resource.stream]
                    // just before marking Ready, so reacting to the status transition lets the
                    // bytes be read (and cachedBytes populated) on first paint instead of
                    // forcing a scroll-away-and-back recycle to invalidate the composition.
                    status,
                ) {
                    readyBytesReadFailed = false
                    if (page.resource.mergedBitmap == null && value == null) {
                        value = withIOContext {
                            try {
                                page.resource.stream?.invoke()?.use { it.readBytes() }?.also {
                                    page.chapter.cacheBytes(page, it)
                                }
                            } catch (e: Exception) {
                                logcat(LogPriority.DEBUG, e) { "Failed to cache page bytes" }
                                null
                            }
                        }
                        readyBytesReadFailed = value == null
                    }
                }

                // Animation and format, as two facts, classified by AnimationPolicy. These were
                // one boolean -- `isAnimatedAndSupported || type == JXL` -- so a *static* JXL page
                // was reported as animated, and `getOrDefault(false)` turned a detection that
                // *threw* into "static", which slices an animated page down to its first frame.
                //
                // The format is sniffed once and both facts derive from it.

                val imageFormat = remember(readyBytes) {
                    readyBytes
                        ?.let { ImageUtil.findImageType(it.inputStream())?.toPageImageFormat() }
                        ?: PageImageFormat.UNSUPPORTED
                }
                // Null means the probe did not answer, which is not the same as false. A format
                // that cannot hold animation is not probed at all: AnimationPolicy's own stated
                // reason is that a PNG should take the sliced path without a detection pass, and it
                // is *known* static rather than undecided.
                val detectedAnimated = remember(readyBytes, imageFormat) {
                    val bytes = readyBytes
                    when {
                        bytes == null -> null
                        !AnimationPolicy.canHoldAnimation(imageFormat) -> null
                        else -> runCatching { ImageUtil.isAnimatedAndSupported(Buffer().write(bytes)) }
                            .getOrNull() // a probe that threw is also "could not tell"
                    }
                }
                val animationVerdict = remember(detectedAnimated, imageFormat) {
                    AnimationPolicy.verdictFromProbe(detectedAnimated, imageFormat)
                }

                // Use the device's actual screen width as the target for image loading.
                // This ensures the image is loaded at native screen resolution, preserving
                // quality for any device (phones, tablets, foldables) regardless of density.
                val windowInfo = LocalWindowInfo.current
                val targetWidthPx = windowInfo.containerSize.width.toFloat()
                // Compose viewport height drives the per-slice ceiling (~1.5 viewports).
                val viewportHeightPx = windowInfo.containerSize.height.toFloat()

                // Long strips render sliced at full width resolution; everything else (and any
                // slice failure) uses the single-image path via `fallback`.
                //
                // The decision is RenderPathPolicy's, not an inline conjunction, so it is total
                // and testable rather than only reachable through a real composition.
                //
                // `contentRect` is null because production does not compute a crop rectangle --
                // `BorderCropTransformation` measures insets during decode and never exposes them
                // as data. That exclusion is preserved, but it is now visibly a missing input
                // rather than an unexplained term: with crop requested and no rect, the policy
                // reports CROP_UNDECIDED and the whole-image path is taken. A1 threads the rect
                // into the tuple from here (`PageMetadata.contentRect`), so once measurement
                // exposes one, sliced rendering becomes crop-aware through
                // `RenderPathPolicy.sliceSourceRect` with no further wiring at this site.
                val hasKnownSize = intrinsicDimensions != null || (page.resource.width > 0 && page.resource.height > 0)
                // Empty bytes are no bytes: an empty array would otherwise reach
                // PageSource.InMemory(0), which rejects it. hasBytes decides via the policy.
                val hasBytes = readyBytes?.isNotEmpty() == true
                val renderPathKey = animationVerdict to imageFormat to cropBorders to
                    page.resource.mergedBitmap to hasBytes to hasKnownSize
                val renderPath = remember(renderPathKey) {
                    RenderPathPolicy.choose(
                        verdict = animationVerdict,
                        regionDecodable = imageFormat.supportsRegionDecode(),
                        cropRequested = cropBorders,
                        contentRect = null,
                        hasMergedBitmap = page.resource.mergedBitmap != null,
                        hasBytes = hasBytes,
                        hasKnownSize = hasKnownSize,
                    )
                }

                if (page.resource.mergedBitmap != null && !cropBorders) {
                    Image(
                        bitmap = page.resource.mergedBitmap!!.asImageBitmap(),
                        contentDescription = "Page ${page.number}",
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            // Fill the reserved item box (sized by the single aspect contract
                            // above) — never wrapContent, which would resize the LazyColumn
                            // item after layout and jump siblings when moving between sections.
                            .fillMaxSize(),
                    )
                } else if (page.resource.mergedBitmap != null) {
                    SingleWebtoonImage(
                        page = page,
                        imageModel = page.resource.mergedBitmap!!,
                        cropBorders = true,
                        targetWidthPx = targetWidthPx,
                        densityScale = LocalDensity.current.density,
                        bytesSize = 0,
                        onTransformedSize = { transformedDimensions = it },
                    )
                } else if (renderPath == PageRenderPath.SLICED && readyBytes != null) {
                    val (knownW, knownH) = intrinsicDimensions ?: (page.resource.width to page.resource.height)
                    // A1: the tuple is threaded, not re-derived — metadata carries the three
                    // facts the policies read (size, animation, format) plus the crop rect, the
                    // source asserts the bytes are resident, and the render path is the decision
                    // RenderPathPolicy already made above. PagePixelSurface renders the plan.
                    PagePixelSurface(
                        pageKey = webtoonPageKey(page),
                        pageNumber = page.number,
                        bytes = readyBytes!!,
                        metadata = PageMetadata(
                            intrinsicSize = PixelSize(
                                knownW.coerceAtLeast(1),
                                knownH.coerceAtLeast(1),
                            ),
                            animation = if (animationVerdict == AnimationVerdict.Detected(true)) {
                                AnimationKind.ANIMATED
                            } else {
                                AnimationKind.STATIC
                            },
                            format = imageFormat,
                            contentRect = null,
                        ),
                        source = PageSource.InMemory(readyBytes!!.size),
                        renderPath = renderPath,
                        targetWidthPx = targetWidthPx.toInt(),
                        viewportHeightPx = viewportHeightPx?.toInt(),
                        sizing = SliceSizing.FILL_PARENT,
                        sliceCache = page.chapter.sliceCache,
                        fallback = {
                            SingleWebtoonImage(
                                page = page,
                                imageModel = readyBytes!!,
                                cropBorders = cropBorders,
                                targetWidthPx = targetWidthPx,
                                densityScale = LocalDensity.current.density,
                                bytesSize = readyBytes!!.size,
                                onTransformedSize = { transformedDimensions = it },
                            )
                        },
                    )
                } else if (renderPath == PageRenderPath.WHOLE_IMAGE && readyBytes != null) {
                    // The whole-image path must have a consumer in this chain. With crop borders
                    // on, production never measures a crop rect, so `RenderPathPolicy` always
                    // reports CROP_UNDECIDED and *every* crop-mode page takes WHOLE_IMAGE — and
                    // with crop off, animated pages and non-region-decodable formats (JXL) take
                    // it too. The chain used to fall straight from the SLICED branch into the
                    // still-reading spinner below, so all of those pages spun forever: crop
                    // borders broke webtoons with an infinite load (owner report, 2026-11-13).
                    // `SingleWebtoonImage` is that consumer — the same whole-image decode the
                    // slice fallback uses — and its `onTransformedSize` feeds the cropped
                    // aspect back into the reserved item box.
                    SingleWebtoonImage(
                        page = page,
                        imageModel = readyBytes!!,
                        cropBorders = cropBorders,
                        targetWidthPx = targetWidthPx,
                        densityScale = LocalDensity.current.density,
                        bytesSize = readyBytes!!.size,
                        onTransformedSize = { transformedDimensions = it },
                    )
                } else if (readyBytesReadFailed) {
                    ReaderPageErrorView(
                        error = IllegalStateException("Page image is unavailable"),
                        pageNumber = page.number,
                        onRetry = { page.chapter.pageLoader?.retryPage(page) },
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(300.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(48.dp))
                    }
                }
            }
        }
    }
}

/**
 * Single-image fallback path: the pre-slice Coil request (screen-width constrained).
 * Used for short pages and whenever slicing is bypassed or fails.
 */
@Composable
private fun SingleWebtoonImage(
    page: ReaderPage,
    imageModel: Any,
    cropBorders: Boolean,
    targetWidthPx: Float,
    densityScale: Float,
    bytesSize: Int,
    onTransformedSize: (Pair<Int, Int>) -> Unit = {},
) {
    val context = LocalContext.current
    // Decode at physical pixels (css width * density): decoding at bare screenWidthDp
    // then upscaling via FillWidth is the "blurry strip" bug on high-dpi devices.
    //
    // Owned by PageDecodeWidth rather than computed here, which also clamps to the source's own
    // width. The inline version asked for more pixels than the image had and relied on the decoder
    // to notice, which made the bound invisible and untestable.
    val decodeWidth = PageDecodeWidth.plan(
        intrinsicWidth = page.resource.width,
        displayWidthPx = targetWidthPx,
        densityScale = densityScale,
        zoom = PageZoomPolicy.FIXED_SCALE,
    )
    AsyncImage(
        model = remember(imageModel, cropBorders, decodeWidth, bytesSize) {
            ImageRequest.Builder(context)
                .data(imageModel)
                .memoryCacheKey(
                    readerPageMemoryCacheKey(page, cropBorders) +
                        "_w${decodeWidth}_b$bytesSize",
                )
                .crossfade(false)
                .precision(Precision.EXACT)
                .cropBorders(cropBorders)
                // Constrain the decode to the physical screen width: the full strip is
                // downsampled only in width (never below the display size) while keeping
                // its full vertical detail.
                .size(decodeWidth)
                .build()
        },
        placeholder = pageImagePlaceholderPainter(),
        error = pageImageErrorPainter(),
        onSuccess = { state ->
            val image = state.result.image
            if (image.width > 0 && image.height > 0) onTransformedSize(image.width to image.height)
        },
        contentDescription = "Page ${page.number}",
        contentScale = ContentScale.FillWidth,
        // Never overwrite page dims here: the item box is already reserved from intrinsic
        // dimensions, and a Coil-reported size (post downsample/crop) would resize the
        // LazyColumn item after layout and jump surrounding sections. Gestures live on the
        // owning item Box — no pointerInput here so detectors never nest or double-apply.
        modifier = Modifier.fillMaxSize(),
    )
}
