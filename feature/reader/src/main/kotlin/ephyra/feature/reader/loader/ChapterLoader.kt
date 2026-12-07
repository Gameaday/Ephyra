package ephyra.feature.reader.loader

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import ephyra.core.archive.archiveReader
import ephyra.core.archive.epubReader
import ephyra.core.common.i18n.stringResource
import ephyra.core.common.util.lang.withIOContext
import ephyra.core.common.util.system.DeviceUtil
import ephyra.core.common.util.system.logcat
import ephyra.core.download.DownloadProvider
import ephyra.domain.chapter.service.ChapterCache
import ephyra.domain.download.service.DownloadManager
import ephyra.domain.download.service.DownloadPreferences
import ephyra.domain.manga.model.Manga
import ephyra.feature.reader.model.PageByteStoreOwner
import ephyra.feature.reader.model.ReaderChapter
import ephyra.feature.reader.viewer.render.BitmapSliceCache
import ephyra.presentation.core.util.system.asHttpSource
import ephyra.presentation.core.util.system.asLocalSource
import ephyra.presentation.core.util.system.asStubSource
import ephyra.source.api.SourceGateway
import ephyra.source.bridge.toSChapter
import ephyra.source.local.LocalSource
import ephyra.source.local.io.Format
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.online.HttpSource

/**
 * Loader used to retrieve the [PageLoader] for a given chapter.
 */
class ChapterLoader(
    private val context: Application,
    private val downloadManager: DownloadManager,
    private val downloadProvider: DownloadProvider,
    private val manga: Manga,
    private val source: SourceGateway,
    private val downloadPreferences: DownloadPreferences,
    private val chapterCache: ChapterCache,
) {

    // Computed once and reused for every chapter loaded in this session.
    private val performanceTier by lazy { DeviceUtil.performanceTier(context) }

    /**
     * This app's heap ceiling in MB, read once per loader.
     *
     * `getMemoryClass()` is the per-app limit, not the device's RAM, and it is what the page byte
     * budget derives from. Guarded because a lookup failure would otherwise throw out of chapter
     * load: a slightly conservative budget is the right degradation, whereas a reader that cannot
     * open a chapter is not.
     */
    private val memoryClassMb by lazy {
        runCatching {
            (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).memoryClass
        }.getOrDefault(DEFAULT_MEMORY_CLASS_MB)
    }

    /**
     * Unified page pre-processor shared with [HttpPageLoader] so that both immediate
     * (downloaded / local) and incremental (online) filtering use the same pipeline.
     */
    private val preProcessor by lazy { ReaderPagePreProcessor(downloadPreferences) }

    /**
     * Assigns the chapter's page loader and loads the its pages. Returns immediately if the chapter
     * is already loaded.
     *
     * @param chapter the chapter to load.
     * @param isPreloadOnly when `true` the chapter is being preloaded speculatively before the
     *   reader actually navigates to it. The underlying [HttpPageLoader] will be created with a
     *   single background worker so it cannot compete with the active chapter's downloads for
     *   network bandwidth.
     */
    suspend fun loadChapter(chapter: ReaderChapter, isPreloadOnly: Boolean = false) {
        // Attach the chapter's bounded page-byte working set on the way in, so every chapter the
        // reader will ever show has one and no write site can end up caching to the unbounded page
        // field. The store is chapter-scoped, so a previous chapter's bytes cannot survive into this
        // one; a chapter loaded twice keeps the store it already had rather than dropping retained
        // bytes and forcing a re-read.
        if (chapter.byteStore == null) {
            chapter.byteStore = PageByteStoreOwner(memoryClassMb)
        }
        // Attach the chapter's bounded decoded-slice working set on the same way in, for the same
        // reason: every chapter the reader will show gets one, so no render path can end up decoding
        // per composition forever. Chapter-scoped, so a previous chapter's pixels cannot survive into
        // this one; a chapter loaded twice keeps the cache it already had.
        if (chapter.sliceCache == null) {
            chapter.sliceCache = BitmapSliceCache(memoryClassMb)
        }

        if (chapterIsReady(chapter)) {
            // The chapter's page list is already available. If it was previously loaded by a
            // preload-only (single-worker) HttpPageLoader and is now being activated as the
            // current reading chapter, promote it to the full worker count so downloads are no
            // longer throttled by the background-preload bandwidth cap.
            if (!isPreloadOnly) {
                chapter.pageLoader?.promoteToActive()
            }
            return
        }

        chapter.state = ReaderChapter.State.Loading
        withIOContext {
            logcat { "Loading pages for ${chapter.chapter.name}" }
            try {
                val loader = getPageLoader(chapter, isPreloadOnly)
                chapter.pageLoader = loader

                val pages = loader.getPages()
                    .onEach { it.chapter = chapter }

                if (pages.isEmpty()) {
                    throw Exception(context.stringResource(ephyra.app.core.common.R.string.page_list_empty_error))
                }

                // Run the unified pre-processing pipeline on pages that already have
                // image streams (downloaded / local). Online pages are checked
                // incrementally in HttpPageLoader.internalLoadPage() via the same
                // preProcessor instance.
                preProcessor.processLoadedPages(pages)

                // If the chapter is partially read and starting page was not explicitly requested,
                // set the starting page to the last the user read.
                if (!chapter.startingAtBeginning && !chapter.startFromEnd &&
                    !chapter.chapter.read && chapter.requestedPage == 0 &&
                    chapter.chapter.lastPageRead > 0
                ) {
                    chapter.requestedPage = chapter.chapter.lastPageRead.toInt()
                }

                chapter.state = ReaderChapter.State.Loaded(pages)
            } catch (e: Throwable) {
                chapter.state = ReaderChapter.State.Error(e)
                // Don't re-throw: error is captured in state; callers check state, not exceptions
            }
        }
    }

    /**
     * Checks [chapter] to be loaded based on present pages and loader in addition to state.
     */
    private fun chapterIsReady(chapter: ReaderChapter): Boolean {
        return chapter.state is ReaderChapter.State.Loaded && chapter.pageLoader != null
    }

    /**
     * Returns the page loader to use for this [chapter].
     */
    private suspend fun getPageLoader(chapter: ReaderChapter, isPreloadOnly: Boolean = false): PageLoader {
        // Ensure the DownloadCache has finished reading its on-disk snapshot before we query
        // it. On the fast path (every call after the first disk-cache load) this is a single
        // deferred check with no suspension. On a cold start where the reader is opened before
        // the disk-cache read completes, we suspend here briefly rather than querying an empty
        // map and incorrectly routing to HttpPageLoader for a downloaded chapter.
        downloadManager.awaitCacheReady()
        val dbChapter = chapter.chapter
        val isDownloaded = downloadManager.isChapterDownloaded(
            dbChapter.name,
            dbChapter.scanlator,
            dbChapter.url,
            manga.title,
            manga.source,
        )
        // Check for downloaded chapters first
        if (isDownloaded) {
            return DownloadPageLoader(
                chapter,
                manga,
                source,
                downloadManager,
                downloadProvider,
                context,
            )
        }

        // Check for local source formats
        val localFormat = source.asLocalSource()?.getFormat(chapter.chapter.toSChapter())
        if (localFormat != null) {
            return when (localFormat) {
                is Format.Directory -> DirectoryPageLoader(localFormat.file)
                is Format.Archive -> ArchivePageLoader(localFormat.file.archiveReader(context))
                is Format.Epub -> EpubPageLoader(localFormat.file.epubReader(context))
            }
        }

        // Check for HTTP source
        source.asHttpSource()?.let { httpSource ->
            return HttpPageLoader(
                chapter,
                httpSource,
                chapterCache = chapterCache,
                performanceTier = performanceTier,
                isPreloadOnly = isPreloadOnly,
                preProcessor = preProcessor,
            )
        }

        // Check for stub source
        source.asStubSource()?.let { stubSource ->
            error(
                context.stringResource(ephyra.app.core.common.R.string.source_not_installed, stubSource.name),
            )
        }

        // Fallback
        error(context.stringResource(ephyra.app.core.common.R.string.loader_not_implemented_error))
    }

    private companion object {
        /**
         * Heap class assumed when the platform lookup fails.
         *
         * Android's documented minimum large-heap-free class is 16 MB and the common floor is
         * 48-64 MB; 128 MB is a mid-range value. The budget policy clamps and scales from whatever
         * arrives, so this only decides how conservative a degraded device is — it never produces
         * an unusable cache.
         */
        const val DEFAULT_MEMORY_CLASS_MB = 128
    }
}
