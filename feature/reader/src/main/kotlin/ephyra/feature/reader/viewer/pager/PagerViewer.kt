package ephyra.feature.reader.viewer.pager

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import ephyra.core.common.util.system.ImageUtil
import ephyra.core.common.util.system.logcat
import ephyra.domain.download.service.DownloadManager
import ephyra.domain.reader.pager.SmartMergePolicy
import ephyra.domain.reader.pager.StepOriginPolicy
import ephyra.domain.reader.service.ReaderPreferences
import ephyra.domain.ui.UiPreferences
import ephyra.feature.reader.ReaderActivity
import ephyra.feature.reader.model.ChapterTransition
import ephyra.feature.reader.model.InsertPage
import ephyra.feature.reader.model.NavigationVector
import ephyra.feature.reader.model.PageState
import ephyra.feature.reader.model.ReaderPage
import ephyra.feature.reader.model.ViewerChapters
import ephyra.feature.reader.viewer.ChapterPositionTracker
import ephyra.feature.reader.viewer.Viewer
import ephyra.feature.reader.viewer.calculateChapterGap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import logcat.LogPriority
import okio.Buffer
import kotlin.math.min

/**
 * 100% Pure Jetpack Compose-first implementation of [PagerViewer].
 */
@Suppress("LeakingThis")
abstract class PagerViewer(
    val activity: ReaderActivity,
    val downloadManager: DownloadManager,
    val readerPreferences: ReaderPreferences,
    val uiPreferences: UiPreferences,
) : Viewer {

    private val scope = MainScope()

    private val _chaptersState = MutableStateFlow<ViewerChapters?>(null)
    val chaptersState = _chaptersState.asStateFlow()

    private val _itemsState = MutableStateFlow<List<Any>>(emptyList())
    val itemsState = _itemsState.asStateFlow()

    /**
     * A request to settle the pager on [index] of the item list belonging to [chapterId].
     *
     * The flow replays its latest value, so the chapter id is what keeps a request emitted for one
     * chapter from being applied to another: item indices include the chapter-transition cards and
     * therefore mean different pages in a different chapter's list.
     */
    data class TargetPage(
        val chapterId: Long,
        val index: Int,
        val animate: Boolean = false,
    )

    // Conflated to the newest value, deliberately.
    //
    // This is a latest-value-wins signal: dragging the seek bar emits dozens of targets per second
    // and only the final one matters. The previous configuration was a 64-slot buffer, which kept
    // a *queue* of stale targets for the collector to churn through — and because `scrollToPage` is
    // suspending, each in-flight scroll was cancelled by the next emission, so the pager chased a
    // target the user had already dragged past and settled late.
    //
    // `replay = 1` is what does the work: the replay cache always holds the most recently emitted
    // value, so a slow collector skips the stale intermediate targets entirely and acts on the
    // current one. `DROP_OLDEST` then bounds the *buffer* without discarding the newest value,
    // which `DROP_LATEST` would do.
    private val _targetPageRequest = MutableSharedFlow<TargetPage>(
        replay = 1,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val targetPageRequest = _targetPageRequest.asSharedFlow()

    /**
     * Configuration used by the pager, including navigation mode, scale mode, and gestures.
     */
    val config = PagerConfig(this, scope, readerPreferences)

    /**
     * Currently active item (either [ReaderPage] or [ChapterTransition]).
     */
    var currentPage: Any? = null
        internal set(value) {
            field = value
            if (value !is ReaderPage) {
                pendingTargetIndex = null
            }
        }

    /**
     * Callbacks invoked when reaching chapter boundaries.
     */
    var onNextChapter: (() -> Unit)? = null
    var onPreviousChapter: (() -> Unit)? = null

    private val positionTracker = ChapterPositionTracker()

    /**
     * Background job that proactively scans all pages in the current chapter for stub patterns
     * and merges them before they are displayed.
     */
    private var preScanJob: Job? = null

    private val fallbackView by lazy { View(activity) }

    private var lastSmartCombine = config.smartCombine

    init {
        config.navigationModeChangedListener = {
            val showOnStart = config.navigationOverlayOnStart || config.forceNavigationOverlay
            activity.showNavigationOverlay(config.navigator, showOnStart)
        }
        config.imagePropertyChangedListener = {
            activity.runOnUiThread {
                handleImagePropertyChanged()
            }
        }
    }

    private fun handleImagePropertyChanged() {
        val smartCombineNow = config.smartCombine
        if (smartCombineNow != lastSmartCombine) {
            lastSmartCombine = smartCombineNow
            val chapters = _chaptersState.value
            val pages = chapters?.currChapter?.pages
            if (smartCombineNow) {
                launchSmartCombinePreScan(pages)
            } else {
                preScanJob?.cancel()
                pages?.let(::resetSmartMergeState)
                chapters?.let { rebuildItems(it) }
                notifyVisiblePagesChanged()
            }
        }
    }

    override fun destroy() {
        super.destroy()
        preScanJob?.cancel()
        scope.cancel()
    }

    /**
     * Fallback view reference to fulfill [Viewer] interface contract.
     * The actual rendering is handled natively in Compose via [ComposePagerReader].
     */
    override fun getView(): View = fallbackView

    /**
     * Tells this viewer to set the given [chapters] as active.
     */
    override fun setChapters(chapters: ViewerChapters) {
        pendingTargetIndex = null
        _chaptersState.value = chapters
        rebuildItems(chapters)

        // Register callback so when the page pre-processor marks a page as blocked,
        // the items list refreshes to exclude it.
        chapters.currChapter.pageLoader?.onPageFiltered = {
            activity.runOnUiThread {
                rebuildItems(chapters)
                notifyVisiblePagesChanged()
            }
        }

        launchSmartCombinePreScan(chapters.currChapter.pages)

        // If the stub bounds change while this chapter is open (reader settings sheet), the
        // merge pass must re-run from a clean slate — loosening merges more, tightening
        // un-merges. The observer is bound to the chapter's manga id — not to the first page's,
        // which needs the page list already loaded and can be null at install time — and is
        // started once per manga: a reader session never switches series, so a second
        // collector could only double the re-scans.
        val boundsMangaId = chapters.currChapter.mangaId
        if (observedBoundsMangaId != boundsMangaId) {
            observedBoundsMangaId = boundsMangaId
            observeSmartMergeBounds(boundsMangaId)
        }

        val curr = chapters.currChapter
        val pages = curr.pages
        // `pages != null` repeated after the claim purely to restore the smart-cast the
        // compiler needs inside the block; claimPosition already required it via canPosition.
        if (positionTracker.claimPosition(curr.chapter.id, canPosition = pages != null) &&
            pages != null
        ) {
            val targetPage = when {
                curr.startFromEnd -> pages.lastOrNull { !it.isHidden } ?: pages.last()
                curr.startingAtBeginning -> pages.firstOrNull { !it.isHidden } ?: pages.first()
                else -> pages.getOrNull(min(curr.requestedPage, pages.lastIndex)) ?: pages.first()
            }
            moveToPage(targetPage)
        }
    }

    private fun rebuildItems(chapters: ViewerChapters) {
        val newItems = mutableListOf<Any>()
        val prevHasMissingChapters = calculateChapterGap(chapters.currChapter, chapters.prevChapter) > 0
        val nextHasMissingChapters = calculateChapterGap(chapters.nextChapter, chapters.currChapter) > 0

        // Previous chapter transition (persistent whenever a previous chapter exists, a gap is present, or configured)
        if (
            prevHasMissingChapters ||
            config.alwaysShowChapterTransition ||
            chapters.prevChapter != null
        ) {
            newItems.add(ChapterTransition.Prev(chapters.currChapter, chapters.prevChapter))
        }

        // Current chapter visible pages
        chapters.currChapter.pages?.filter { !it.isHidden }?.let(newItems::addAll)

        // Next chapter transition (persistent whenever a next chapter exists, a gap is present, or configured)
        val nextTransition = ChapterTransition.Next(chapters.currChapter, chapters.nextChapter)
        if (
            nextHasMissingChapters ||
            config.alwaysShowChapterTransition ||
            chapters.nextChapter != null
        ) {
            newItems.add(nextTransition)
        }

        _itemsState.value = newItems
    }

    private var pendingTargetIndex: Int? = null

    /**
     * Tells this viewer to move to the given [page].
     *
     * Animates only for an adjacent move, and only under `sliderNavMode = Smooth`. A seek that
     * crosses pages animates through every page it passes, and a drag emits a new target before
     * that finishes — so each emission cancelled the last and the pager never settled. The
     * distance check is what separates a step from a seek.
     */
    override fun moveToPage(page: ReaderPage) {
        val items = _itemsState.value
        val position = items.indexOf(page)
        if (position != -1) {
            val from = currentPage?.let { items.indexOf(it) } ?: position
            val adjacent = kotlin.math.abs(position - from) <= 1
            pendingTargetIndex = null
            currentPage = page
            _targetPageRequest.tryEmit(
                TargetPage(
                    chapterId = page.chapter.chapter.id,
                    index = position,
                    animate = config.sliderNavMode == ReaderPreferences.SLIDER_NAV_SMOOTH && adjacent,
                ),
            )
        } else {
            logcat { "Page $page not found in items list" }
        }
    }

    override fun moveToNext() {
        val current = stepOriginIndex()
        val count = _itemsState.value.size
        if (current < count - 1) {
            val next = current + 1
            val chapterId = currentChapterId()
            if (chapterId != null) {
                pendingTargetIndex = next
                _targetPageRequest.tryEmit(
                    TargetPage(chapterId, next, animate = config.usePageTransitions),
                )
            }
        } else if (count > 0 && current >= count - 1) {
            pendingTargetIndex = null
            onNextChapter?.invoke()
        }
    }

    override fun moveToPrevious() {
        val current = stepOriginIndex()
        if (current > 0) {
            val prev = current - 1
            val chapterId = currentChapterId()
            if (chapterId != null) {
                pendingTargetIndex = prev
                _targetPageRequest.tryEmit(
                    TargetPage(chapterId, prev, animate = config.usePageTransitions),
                )
            }
        } else if (current <= 0) {
            pendingTargetIndex = null
            onPreviousChapter?.invoke()
        }
    }

    /**
     * The chapter the currently displayed item belongs to.
     *
     * A [ChapterTransition] belongs to the chapter it leaves ([ChapterTransition.from]), which is
     * the chapter on screen. Every page request is scoped to this id because the target flow
     * replays its last value: an item index produced against one chapter's item list — which
     * includes its transition cards — must never be applied to another chapter's list, where the
     * same index addresses a different page.
     */
    private fun currentChapterId(): Long? = when (val item = currentPage) {
        is ReaderPage -> item.chapter.chapter.id
        is ChapterTransition -> item.from.chapter.id
        else -> _chaptersState.value?.currChapter?.chapter?.id
    }

    open fun moveRight() {
        moveToNext()
    }

    open fun moveLeft() {
        moveToPrevious()
    }

    fun moveUp() {
        moveToPrevious()
    }

    fun moveDown() {
        moveToNext()
    }

    private fun currentItemIndex(): Int {
        val cur = currentPage ?: return 0
        return _itemsState.value.indexOf(cur).coerceAtLeast(0)
    }

    fun onPageSelected(page: ReaderPage) {
        currentPage = page
        val index = _itemsState.value.indexOf(page)
        if (index != -1 && index == pendingTargetIndex) {
            pendingTargetIndex = null
        }
        pinViewportAround(page)
        activity.onPageSelected(page)
    }

    /**
     * Pins the pages around [page] in its chapter's byte store.
     *
     * The store evicts least-recently-used, which is the wrong order for a reader: after a fling the
     * pages just scrolled past are the most recently used, so pure recency evicts the pages the user
     * is about to reach. Declaring the visible window is what makes eviction follow distance from
     * the viewport instead.
     *
     * Driven from the settled page rather than from composition, so it happens once per page change
     * and not on every recomposition. The policy is index-based and clamps to the chapter, so an
     * unloaded or empty chapter pins nothing rather than throwing. No-op without a store, which is
     * why a page can call this unconditionally.
     */
    private fun pinViewportAround(page: ReaderPage) {
        val pages = page.chapter.pages ?: return
        val index = pages.indexOf(page)
        if (index == -1) return
        page.chapter.pinViewport(index, pages.size)
    }

    /**
     * The index a step should move from.
     *
     * `pendingTargetIndex` is cleared only by `onPageSelected` when the settled index happens to
     * equal it, by `setChapters`, or when [currentPage] is set to a non-page item. A `moveToNext`
     * that was dropped before it landed therefore left a stale value that nothing would clear, and
     * every later step advanced from that phantom index — the pager drifted permanently out of sync
     * with the visible page until the chapter changed.
     *
     * Two properties close that. A pending index can never sit outside the current items, so a
     * stale value from a shorter chapter cannot push a step past the end. And a pending index that
     * has fallen *behind* [currentPage] is discarded rather than trusted, because the pager has
     * demonstrably moved past it: a request that no longer describes the pager's position is
     * discarded, not obeyed.
     */
    private fun stepOriginIndex(): Int {
        val items = _itemsState.value
        val resolved = StepOriginPolicy.resolve(
            settledIndex = currentItemIndex(),
            pendingIndex = pendingTargetIndex,
            itemCount = items.size,
        )
        if (resolved.clearPending) {
            pendingTargetIndex = null
        }
        return resolved.origin
    }

    fun onPageAbsorb(parentPage: ReaderPage, absorbedPage: ReaderPage) {
        // A reset (smart-merge toggle or stub-bounds change) can land between the pre-scan's
        // bookkeeping and this UI-thread post: only fold away a page that is still merged.
        // Production always sets the flag right before posting; a reset sets it back to false.
        if (!absorbedPage.isAbsorbed) return
        parentPage.resource.mergedBitmap?.let { bmp ->
            parentPage.resource.width = bmp.width
            parentPage.resource.height = bmp.height
        }
        if (currentPage == absorbedPage) {
            currentPage = parentPage
        }
        _itemsState.update { current -> current.filter { it != absorbedPage } }
        notifyVisiblePagesChanged()
        // Smart-combine merges the *following* page into its predecessor, so the parent
        // page contains the absorbed page's content. Completion must respect the vector
        // the user actually arrived with: swiping back into a chapter whose last visible
        // page was absorbed must not mark it read.
        //
        // The check must also not run for a page the user is not viewing. Absorb events
        // arrive from the background pre-scan (`launchSmartCombinePreScan`), which runs
        // while a chapter is still opening: when it absorbs a chapter's trailing stubs,
        // the merged anchor becomes the effective last visible page, and an unconditional
        // completion check here marked the whole chapter read the moment it was opened —
        // the read flag advanced with zero pages seen (drive report, 2026-12-01). Gating
        // on `currentPage == parentPage` keeps the legitimate case (the page the user is
        // viewing just grew to contain the chapter's end) and drops the background ones.
        if (currentPage == parentPage) {
            activity.viewModel.checkChapterCompletion(parentPage, activity.viewModel.lastNavigationVector)
        }
    }

    fun onPageSplit(currentPage: ReaderPage, newPage: InsertPage) {
        _itemsState.update { current ->
            val list = current.toMutableList()
            val index = list.indexOf(currentPage)
            if (index != -1) {
                list.add(index + 1, newPage)
            }
            list
        }
        notifyVisiblePagesChanged()
    }

    private fun launchSmartCombinePreScan(pages: List<ReaderPage>?) {
        preScanJob?.cancel()
        if (!config.smartCombine || pages == null) return
        preScanJob = scope.launch(Dispatchers.IO) {
            // The per-series bounds are read once per scan, on the scan's dispatcher — the
            // whole pass shares one decision surface, exactly like the downloader's stub
            // pass. The chapter id comes from the first page: every page in one scan
            // belongs to the same chapter, so the first probe answers for all of them.
            val mangaId = pages.firstOrNull()?.chapter?.mangaId
            val minHeightFraction = readerPreferences.smartMergeMinHeightFraction(mangaId)
            val maxHeightFraction = readerPreferences.smartMergeMaxHeightFraction(mangaId)
            var index = 0
            while (index < pages.size && isActive) {
                val page = pages[index]
                if (page is InsertPage || page.isHidden) {
                    index++
                    continue
                }

                if (page.status != PageState.Ready) {
                    val arrived = page.statusFlow.firstOrNull { it == PageState.Ready || it is PageState.Error }
                    if (arrived != PageState.Ready || !isActive) {
                        index++
                        continue
                    }
                }

                var nextIndex = index + 1
                while (nextIndex < pages.size && pages[nextIndex].isHidden) {
                    nextIndex++
                }
                val nextPage = pages.getOrNull(nextIndex)
                if (nextPage == null || nextPage is InsertPage) {
                    index++
                    continue
                }

                if (nextPage.status != PageState.Ready) {
                    val arrived = nextPage.statusFlow.firstOrNull {
                        it == PageState.Ready || it is PageState.Error
                    }
                    if (arrived != PageState.Ready || !isActive) {
                        index++
                        continue
                    }
                }

                val streamFn = page.resource.stream
                val nextStreamFn = nextPage.resource.stream
                if (streamFn == null || nextStreamFn == null) {
                    index++
                    continue
                }

                try {
                    // Animated pages cannot take part in a merge. The check reads only the
                    // animation prefix of the stream: a page that never merges costs a header
                    // read, where the old scan buffered both pages of every adjacent pair in
                    // full before deciding nothing merges.
                    if (streamFn().use { ImageUtil.isAnimatedAndSupported(it) }) {
                        index++
                        continue
                    }

                    // 1. Top-stub: the CURRENT page is a short strip above the NEXT page. The
                    //    merged bitmap lands on the NEXT page, which keeps its own slot.
                    if (page.resource.mergedBitmap == null) {
                        val nextAnimated = nextStreamFn().use { ImageUtil.isAnimatedAndSupported(it) }
                        if (!nextAnimated) {
                            val currentDims = streamFn().use { ImageUtil.getImageDimensions(it) }
                            val nextDims = nextStreamFn().use { ImageUtil.getImageDimensions(it) }
                            val isTopStub = currentDims != null && nextDims != null && SmartMergePolicy.isStub(
                                candidateWidth = currentDims.first,
                                candidateHeight = currentDims.second,
                                referenceWidth = nextDims.first,
                                referenceHeight = nextDims.second,
                                minHeightFraction = minHeightFraction,
                                maxHeightFraction = maxHeightFraction,
                            )
                            if (isTopStub) {
                                // Buffered here and only here: everything above was a header
                                // read, so the streams are opened once more for the real merge.
                                val currentSource = streamFn().use { Buffer().readFrom(it) }
                                val nextSource = nextStreamFn().use { Buffer().readFrom(it) }
                                val mergedBitmap = ImageUtil.mergePages(currentSource, nextSource)
                                page.isAbsorbed = true
                                nextPage.resource.mergedBitmap = mergedBitmap
                                nextPage.resource.width = mergedBitmap.width
                                nextPage.resource.height = mergedBitmap.height
                                nextPage.resource.bumpRenderVersion()
                                activity.runOnUiThread {
                                    onPageAbsorb(nextPage, page)
                                }
                                index = nextIndex
                                continue
                            }
                        }
                    }

                    // 2. Bottom-stub chain: the pages after [page] absorb into it.
                    //
                    // The reference dimensions are captured ONCE, before any merge: the anchor's
                    // merged bitmap if a previous scan already produced one, else the anchor's
                    // own header dimensions. Every chained candidate is measured against those
                    // ORIGINAL dimensions. The old loop compared each candidate against the
                    // GROWING merged height, so once two strips had merged, a later page under
                    // 30 % of the merged image — a real page — could still be absorbed. A stub
                    // is a stub relative to what it was scanned beside, not relative to what the
                    // merge has so far produced.
                    val anchorRef = page.resource.mergedBitmap?.let { it.width to it.height }
                        ?: streamFn().use { ImageUtil.getImageDimensions(it) }
                    if (anchorRef == null) {
                        index++
                        continue
                    }
                    val (anchorWidth, anchorHeight) = anchorRef

                    // The anchor's own bytes are buffered lazily, on the first absorption — a
                    // page with no stub after it never pays for the buffer.
                    var anchorSource: Buffer? = null
                    var candidateIndex = nextIndex
                    var absorbedAny = false
                    while (candidateIndex < pages.size && isActive) {
                        val candidateNext = pages[candidateIndex]
                        if (candidateNext is InsertPage || candidateNext.isHidden) {
                            candidateIndex++
                            continue
                        }
                        if (candidateNext.status != PageState.Ready) {
                            val arrived = candidateNext.statusFlow.firstOrNull {
                                it == PageState.Ready || it is PageState.Error
                            }
                            if (arrived != PageState.Ready || !isActive) break
                        }
                        val candidateStreamFn = candidateNext.resource.stream ?: break

                        val candidateDims = candidateStreamFn().use { ImageUtil.getImageDimensions(it) }
                        val isBottomStub = candidateDims != null && SmartMergePolicy.isStub(
                            candidateWidth = candidateDims.first,
                            candidateHeight = candidateDims.second,
                            referenceWidth = anchorWidth,
                            referenceHeight = anchorHeight,
                            minHeightFraction = minHeightFraction,
                            maxHeightFraction = maxHeightFraction,
                        )

                        if (!isBottomStub) break

                        val candidateSource = candidateStreamFn().use { Buffer().readFrom(it) }
                        if (ImageUtil.isAnimatedAndSupported(candidateSource)) break

                        val mergedBitmap = page.resource.mergedBitmap?.let { previous ->
                            // The superseded merge is dropped rather than recycled: ART
                            // reclaims its pixel buffer, and the pager may still be
                            // rendering it via a live Compose snapshot.
                            ImageUtil.mergePages(previous, candidateSource)
                        } ?: run {
                            if (anchorSource == null) {
                                anchorSource = streamFn().use { Buffer().readFrom(it) }
                            }
                            ImageUtil.mergePages(anchorSource!!, candidateSource)
                        }

                        candidateNext.isAbsorbed = true
                        page.resource.mergedBitmap = mergedBitmap
                        page.resource.width = mergedBitmap.width
                        page.resource.height = mergedBitmap.height
                        page.resource.bumpRenderVersion()
                        absorbedAny = true

                        activity.runOnUiThread {
                            onPageAbsorb(page, candidateNext)
                        }
                        candidateIndex++
                    }

                    if (absorbedAny) {
                        index = candidateIndex
                    } else {
                        index++
                    }
                } catch (e: Exception) {
                    logcat(LogPriority.WARN, e) { "Smart combine pre-scan failed for page ${page.index}" }
                    index++
                }
            }
        }
    }

    /**
     * Re-runs the smart-merge pass whenever a preference that moves the open chapter's
     * effective stub bounds changes (see [ReaderPreferences.smartMergeBoundsChanges]). Bound
     * to the current chapter's series and restarted by [setChapters]; each emission cancels
     * the previous reset+rescan, so a slider drag coalesces into a single pass on the final
     * value without any debounce machinery.
     */
    private var smartMergeBoundsJob: Job? = null

    /** The manga whose stub-bounds preferences the bounds observer currently watches. */
    private var observedBoundsMangaId: Long? = null

    private fun observeSmartMergeBounds(mangaId: Long) {
        smartMergeBoundsJob?.cancel()
        smartMergeBoundsJob = scope.launch {
            readerPreferences.smartMergeBoundsChanges(mangaId).collectLatest {
                resetAndRescanSmartCombine()
            }
        }
    }

    /**
     * Re-runs the merge pass over the current chapter from a clean slate. Resetting first is
     * what makes tightening the bounds work at all: the pre-scan only ever merges, so a
     * smaller ceiling has to un-merge the previous pass's output before re-merging under the
     * new bounds. The page-count totals are notified explicitly — the reset changed the set
     * of visible pages without a page selection.
     *
     * Runs in full on every bounds emission — the body is non-suspending, so there is no
     * coalescing; a burst of changes runs the pass repeatedly, and each run supersedes the
     * previous scan via the [preScanJob] cancellation at the top of this function.
     */
    private fun resetAndRescanSmartCombine() {
        preScanJob?.cancel()
        val chapters = _chaptersState.value ?: return
        val pages = chapters.currChapter.pages ?: return
        resetSmartMergeState(pages)
        rebuildItems(chapters)
        notifyVisiblePagesChanged()
        launchSmartCombinePreScan(pages)
    }

    /**
     * Clears every merge the smart-merge pass has produced so a re-scan starts from the raw
     * page list. Callers rebuild the item list and notify the view model afterwards.
     */
    private fun resetSmartMergeState(pages: List<ReaderPage>) {
        pages.forEach { page ->
            page.isAbsorbed = false
            page.resource.clearMergedBitmap()
            // 0 is the model's "unknown" state (the `clearLoadedImage` precedent): the
            // stale dimensions described a merged bitmap that no longer exists, and a
            // left-behind pair made the aspect ratio describe a page that is not there.
            page.resource.width = 0
            page.resource.height = 0
        }
    }

    /**
     * Tells the view model the open chapter's visible page set changed outside a page
     * selection, so the computed page totals (indicator, seek bar) re-evaluate now instead of
     * waiting for the next page turn.
     */
    private fun notifyVisiblePagesChanged() {
        activity.viewModel.onVisiblePagesChanged()
    }

    override fun handleKeyEvent(event: KeyEvent): Boolean {
        val isUp = event.action == KeyEvent.ACTION_UP
        val ctrlPressed = event.metaState.and(KeyEvent.META_CTRL_ON) > 0

        when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                if (!config.volumeKeysEnabled || activity.viewModel.state.value.menuVisible) {
                    return false
                } else if (isUp) {
                    if (!config.volumeKeysInverted) moveDown() else moveUp()
                }
            }

            KeyEvent.KEYCODE_VOLUME_UP -> {
                if (!config.volumeKeysEnabled || activity.viewModel.state.value.menuVisible) {
                    return false
                } else if (isUp) {
                    if (!config.volumeKeysInverted) moveUp() else moveDown()
                }
            }

            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (isUp) {
                    if (ctrlPressed) moveToNext() else moveRight()
                }
            }

            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (isUp) {
                    if (ctrlPressed) moveToPrevious() else moveLeft()
                }
            }

            KeyEvent.KEYCODE_DPAD_DOWN -> if (isUp) moveDown()
            KeyEvent.KEYCODE_DPAD_UP -> if (isUp) moveUp()
            KeyEvent.KEYCODE_PAGE_DOWN -> if (isUp) moveDown()
            KeyEvent.KEYCODE_PAGE_UP -> if (isUp) moveUp()
            KeyEvent.KEYCODE_MENU -> if (isUp) activity.toggleMenu()
            else -> return false
        }
        return true
    }

    override fun handleGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.source and InputDevice.SOURCE_CLASS_POINTER != 0) {
            when (event.action) {
                MotionEvent.ACTION_SCROLL -> {
                    if (event.getAxisValue(MotionEvent.AXIS_VSCROLL) < 0.0f) {
                        moveDown()
                    } else {
                        moveUp()
                    }
                    return true
                }
            }
        }
        return false
    }
}
