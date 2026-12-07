package ephyra.feature.reader.model

import ephyra.core.common.util.system.logcat
import ephyra.domain.chapter.model.Chapter
import ephyra.feature.reader.loader.PageLoader
import ephyra.feature.reader.viewer.render.BitmapSliceCache
import kotlinx.coroutines.flow.MutableStateFlow

class ReaderChapter(var chapter: Chapter) {

    val stateFlow = MutableStateFlow<State>(State.Wait)
    var state: State
        get() = stateFlow.value
        set(value) {
            stateFlow.value = value
        }

    val pages: List<ReaderPage>?
        get() = (state as? State.Loaded)?.pages

    var pageLoader: PageLoader? = null

    /**
     * The id of the manga this chapter belongs to, for per-series reader settings.
     *
     * Forwarded rather than reached through `chapter.mangaId` at the call site because the reader
     * holds a `ReaderChapter`, and `ReaderChapter.chapter` is the domain `Chapter` — so the
     * call-site form is a confusing double hop for a value the smart-merge bounds are keyed on.
     */
    val mangaId: Long
        get() = chapter.mangaId

    /**
     * The chapter's bounded page-byte working set, or null before the reader supplies one.
     *
     * Chapter-scoped so [clear] is the whole teardown: no stale chapter's bytes survive into the
     * next one, and disposal cannot leave a store alive. Null until the ViewModel constructs it
     * (it needs the `Application` for the heap class) and null in tests and previews, where the
     * write sites fall back to the page's own payload handle exactly as before.
     *
     * The store bounds the *array*; it is the owner's eviction callback that clears the bytes on
     * the page's [ReaderPage.resource] handle, so a bounded store and a retained page can never
     * disagree.
     */
    var byteStore: PageByteStoreOwner? = null

    /**
     * The chapter's bounded decoded-slice working set, or null before the reader supplies one.
     *
     * Chapter-scoped like [byteStore] so [releaseSliceCache] is the whole teardown: no stale
     * chapter's decoded pixels survive into the next one, and disposal cannot leave a cache alive.
     * Null until the loader constructs it (it needs the heap class) and null in tests and previews,
     * where [PagePixelSurface] falls back to decoding per composition exactly as before.
     *
     * The byte store bounds the *encoded* array; this bounds the *decoded* `Bitmap`s that region
     * slicing produces — the allocation that actually exhausts the heap on a long strip.
     */
    var sliceCache: BitmapSliceCache? = null

    /**
     * Caches [bytes] for [page] through this chapter's store, if one exists.
     *
     * Returns the same array either way, so a call site reads exactly as before. What changes is
     * whether the bytes are *retained*: when the store declines them the page's handle is left
     * empty, and the array becomes unreachable as soon as the caller lets go of it.
     */
    fun cacheBytes(page: ReaderPage, bytes: ByteArray): ByteArray =
        byteStore?.retain(page, bytes) ?: bytes.also { page.resource.cachedBytes = it }

    /** Pins the window around [index] of [pageCount]. No-op without a store. */
    fun pinViewport(index: Int, pageCount: Int) {
        byteStore?.pinViewportAt(index, pageCount)
    }

    /** Drops the chapter's retained bytes and every pin. Called on disposal. */
    fun releaseByteStore() {
        byteStore?.clear()
    }

    /** Drops the chapter's retained decoded slices. Called on disposal, before the page list goes. */
    fun releaseSliceCache() {
        sliceCache?.clear()
    }

    var requestedPage: Int = 0
    var startingAtBeginning: Boolean = false
    var startFromEnd: Boolean = false

    private var references = 0

    fun ref() {
        references++
    }

    fun unref() {
        references--
        if (references == 0) {
            if (pageLoader != null) {
                logcat { "Recycling chapter ${chapter.name}" }
            }
            pageLoader?.recycle()
            pageLoader = null
            startingAtBeginning = false
            startFromEnd = false
            // Release the bounded working set before the pages go, so eviction clears each page's
            // own reference while the page list is still reachable. Dropping the store afterwards
            // would leave the arrays alive on the pages with nothing left to explain them.
            releaseByteStore()
            // Drop the decoded-slice working set alongside the encoded bytes: both are chapter-scoped
            // caches, and both must be released before the page list drops so no allocation outlives
            // the chapter that owns it.
            releaseSliceCache()
            // Drop every heavy page payload (bytes + merges + measured dims) before
            // dropping the page list so all allocations become unreachable for the next
            // GC; ART reclaims the pixel buffers, so no explicit recycling is required
            // (recycling while Compose holds a snapshot crashes). This is the boundary
            // disposal that keeps long sessions from pinning every visited chapter:
            // the active chapter is untouched, so in-chapter scrolling never re-downloads.
            // The payload lives on the page's resource handle (Stage 4), so the disposal
            // clears through the handle — the page itself holds only identity and metadata.
            (state as? State.Loaded)?.pages?.forEach { page ->
                page.resource.clearLoadedImage()
            }
            state = State.Wait
        }
    }

    sealed interface State {
        data object Wait : State
        data object Loading : State
        data class Error(val error: Throwable) : State
        data class Loaded(val pages: List<ReaderPage>) : State
    }
}
