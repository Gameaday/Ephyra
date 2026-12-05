package ephyra.core.download

import android.content.Context
import ephyra.core.common.i18n.stringResource
import ephyra.core.common.storage.extension
import ephyra.core.common.util.lang.launchIO
import ephyra.core.common.util.system.ImageUtil
import ephyra.core.common.util.system.logcat
import ephyra.domain.category.interactor.GetCategories
import ephyra.domain.chapter.interactor.GetChapter
import ephyra.domain.chapter.model.Chapter
import ephyra.domain.download.model.Download
import ephyra.domain.download.model.DownloadPage
import ephyra.domain.download.service.DownloadPreferences
import ephyra.domain.library.service.LibraryPreferences
import ephyra.domain.manga.interactor.GetManga
import ephyra.domain.manga.model.Manga
import ephyra.domain.source.service.SourceManager
import ephyra.source.api.LegacySourceGateway
import ephyra.source.api.SourceGateway
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import logcat.LogPriority
import java.util.HashSet
import javax.inject.Provider
import ephyra.domain.download.service.DownloadManager as IDownloadManager

/**
 * This class is used to manage chapter downloads in the application. It must be instantiated once
 * and retrieved through dependency injection. You can use this class to queue new chapters or query
 * downloaded chapters.
 */
class DownloadManager(
    private val context: Context,
    private val provider: DownloadProvider,
    private val cache: DownloadCache,
    private val getCategories: GetCategories,
    private val getManga: GetManga,
    private val getChapter: GetChapter,
    private val sourceManagerProvider: Provider<SourceManager>,
    private val downloadPreferences: DownloadPreferences,
    private val libraryPreferences: LibraryPreferences,
    private val downloader: Downloader,
    private val pendingDeleter: DownloadPendingDeleter,
) : IDownloadManager {

    private val sourceManager get() = sourceManagerProvider.get()

    private val scope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO,
    )

    override val isRunning: Boolean
        get() = downloader.isRunning

    override val queueState
        get() = downloader.queueState

    // For use by DownloadService only
    fun downloaderStart() = downloader.start()
    fun downloaderStop(reason: String? = null) = downloader.stop(reason)

    override val isDownloaderRunning
        get() = DownloadJob.isRunningFlow(context)

    val isRunningFlow: Flow<Boolean>
        get() = downloader.isRunningFlow

    /**
     * Tells the downloader to begin downloads.
     */
    override fun startDownloads() {
        if (downloader.isRunning) return

        if (DownloadJob.isRunning(context)) {
            downloader.start()
        } else {
            DownloadJob.start(context, downloadPreferences.downloadOnlyOverWifi().getSync())
        }
    }

    /**
     * Tells the downloader to pause downloads.
     */
    override fun pauseDownloads() {
        downloader.pause()
        downloader.stop()
    }

    /**
     * Empties the download queue.
     */
    override fun clearQueue() {
        downloader.clearQueue()
        downloader.stop()
    }

    /**
     * Returns the download from queue if the chapter is queued for download
     * else it will return null which means that the chapter is not queued for download
     *
     * @param chapterId the chapter to check.
     */
    override fun getQueuedDownloadOrNull(chapterId: Long): Download? {
        return queueState.value.find { it.chapter.id == chapterId }
    }

    override suspend fun startDownloadNow(chapterId: Long) {
        val existingDownload = getQueuedDownloadOrNull(chapterId)
        // If not in queue try to start a new download
        val toAdd = existingDownload ?: Download.fromChapterId(chapterId, getChapter, getManga, sourceManager) ?: return
        queueState.value.toMutableList().apply {
            existingDownload?.let { remove(it) }
            add(0, toAdd)
            reorderQueue(this)
        }
        startDownloads()
    }

    /**
     * Reorders the download queue.
     *
     * @param downloads value to set the download queue to
     */
    override fun reorderQueue(downloads: List<Download>) {
        downloader.updateQueue(downloads)
    }

    /**
     * Tells the downloader to enqueue the given list of chapters.
     *
     * @param manga the manga of the chapters.
     * @param chapters the list of chapters to enqueue.
     * @param autoStart whether to start the downloader after enqueing the chapters.
     */
    override fun downloadChapters(manga: Manga, chapters: List<Chapter>, autoStart: Boolean) {
        downloader.queueChapters(manga, chapters, autoStart)
    }

    /**
     * Tells the downloader to enqueue the given list of downloads at the start of the queue.
     *
     * @param downloads the list of downloads to enqueue.
     */
    override fun addDownloadsToStartOfQueue(downloads: List<Download>) {
        if (downloads.isEmpty()) return
        queueState.value.toMutableList().apply {
            addAll(0, downloads)
            reorderQueue(this)
        }
        if (!DownloadJob.isRunning(context)) startDownloads()
    }

    /**
     * Builds the page list of a downloaded chapter.
     *
     * @param source the source of the chapter.
     * @param manga the manga of the chapter.
     * @param chapter the downloaded chapter.
     * @return the list of pages from the chapter.
     */
    override fun buildPageList(source: SourceGateway, manga: Manga, chapter: Chapter): List<DownloadPage> {
        val legacySource =
            (source as? LegacySourceGateway)?.delegate
                ?: throw IllegalStateException("Expected LegacySourceGateway for buildPageList")
        val chapterDir = provider.findChapterDir(chapter.name, chapter.scanlator, chapter.url, manga.title, source)
        val files = chapterDir?.listFiles().orEmpty()
            .filter { it.isFile && ImageUtil.isImage(it.name) { it.openInputStream() } }

        if (files.isEmpty()) {
            throw Exception(context.stringResource(ephyra.app.core.common.R.string.page_list_empty_error))
        }

        return files.sortedBy { it.name }
            .mapIndexed { i, file ->
                DownloadPage(
                    index = i,
                    url = "",
                    status = DownloadPage.Status.Ready,
                    uri = file.uri.toString(),
                )
            }
    }

    /**
     * Suspends until the [DownloadCache] has finished reading its on-disk snapshot. Returns
     * immediately on every call after the initial disk-cache load has completed (i.e. the
     * overhead is a single deferred check on the fast path). Callers that must make a reliable
     * [isChapterDownloaded] query before the cache has been populated by a background renewal
     * should await this first.
     */
    override suspend fun awaitCacheReady() = cache.awaitCacheReady()

    /**
     * Returns true if the chapter is downloaded.
     *
     * @param chapterName the name of the chapter to query.
     * @param chapterScanlator scanlator of the chapter to query
     * @param chapterUrl the url of the chapter to query
     * @param mangaTitle the title of the manga to query.
     * @param sourceId the id of the source of the chapter.
     */
    override fun isChapterDownloaded(
        chapterName: String,
        chapterScanlator: String?,
        chapterUrl: String,
        mangaTitle: String,
        sourceId: Long,
    ): Boolean {
        return cache.isChapterDownloaded(chapterName, chapterScanlator, chapterUrl, mangaTitle, sourceId)
    }

    /**
     * Returns the amount of downloaded chapters.
     */
    override fun getDownloadCount(): Int {
        return cache.getTotalDownloadCount()
    }

    /**
     * Returns the amount of downloaded chapters for a manga.
     *
     * @param manga the manga to check.
     */
    override fun getDownloadCount(manga: Manga): Int {
        return cache.getDownloadCount(manga)
    }

    override fun cancelQueuedDownloads(downloads: List<Download>) {
        removeFromDownloadQueue(downloads.map { it.chapter })
    }

    /**
     * Deletes the directories of a list of downloaded chapters.
     *
     * @param chapters the list of chapters to delete.
     * @param manga the manga of the chapters.
     * @param source the source of the chapters.
     */
    override fun deleteChapters(chapters: List<Chapter>, manga: Manga, source: SourceGateway) {
        val providerRef = provider
        val cacheRef = cache
        val downloaderRef = downloader
        val queueStateRef = queueState
        scope.launchIO {
            val filteredChapters = getChaptersToDelete(chapters, manga)
            if (filteredChapters.isEmpty()) {
                return@launchIO
            }

            // removeFromDownloadQueue needs downloader and queueState
            val wasRunning = downloaderRef.isRunning
            if (wasRunning) {
                downloaderRef.pause()
            }
            downloaderRef.removeFromQueue(filteredChapters)
            if (wasRunning) {
                if (queueStateRef.value.isEmpty()) {
                    downloaderRef.stop()
                } else {
                    downloaderRef.start()
                }
            }

            val legacySource =
                (source as? LegacySourceGateway)?.delegate
                    ?: throw IllegalStateException("Expected LegacySourceGateway for deleteChapters")
            val (mangaDir, chapterDirs) = providerRef.findChapterDirs(filteredChapters, manga, source)
            chapterDirs.forEach { it.delete() }
            cacheRef.removeChapters(filteredChapters, manga)

            // Delete manga directory if empty
            if (mangaDir?.listFiles()?.isEmpty() == true) {
                // Call the non-suspend deleteManga logic directly
                providerRef.findMangaDir(manga.title, source)?.delete()
                cacheRef.removeManga(manga)

                // Delete source directory if empty
                val sourceDir = providerRef.findSourceDir(source)
                if (sourceDir?.listFiles()?.isEmpty() == true) {
                    sourceDir.delete()
                    cacheRef.removeSource(source)
                }
            }
        }
    }

    /**
     * Deletes the directory of a downloaded manga.
     *
     * @param manga the manga to delete.
     * @param source the source of the manga.
     * @param removeQueued whether to also remove queued downloads.
     */
    override fun deleteManga(manga: Manga, source: SourceGateway, removeQueued: Boolean) {
        val providerRef = provider
        val cacheRef = cache
        val downloaderRef = downloader
        val queueStateRef = queueState
        scope.launchIO {
            val legacySource =
                (source as? LegacySourceGateway)?.delegate
                    ?: throw IllegalStateException("Expected LegacySourceGateway for deleteManga")
            if (removeQueued) {
                val wasRunning = downloaderRef.isRunning
                if (wasRunning) {
                    downloaderRef.pause()
                }
                downloaderRef.removeFromQueue(manga)
                if (wasRunning) {
                    if (queueStateRef.value.isEmpty()) {
                        downloaderRef.stop()
                    } else {
                        downloaderRef.start()
                    }
                }
            }
            providerRef.findMangaDir(manga.title, source)?.delete()
            cacheRef.removeManga(manga)

            // Delete source directory if empty
            val sourceDir = providerRef.findSourceDir(source)
            if (sourceDir?.listFiles()?.isEmpty() == true) {
                sourceDir.delete()
                cacheRef.removeSource(source)
            }
        }
    }

    private fun removeFromDownloadQueue(chapters: List<Chapter>) {
        val wasRunning = downloader.isRunning
        if (wasRunning) {
            downloader.pause()
        }

        downloader.removeFromQueue(chapters)

        if (wasRunning) {
            if (queueState.value.isEmpty()) {
                downloader.stop()
            } else {
                downloader.start()
            }
        }
    }

    /**
     * Adds a list of chapters to be deleted later.
     *
     * @param chapters the list of chapters to delete.
     * @param manga the manga of the chapters.
     */
    override suspend fun enqueueChaptersToDelete(chapters: List<Chapter>, manga: Manga) {
        pendingDeleter.addChapters(getChaptersToDelete(chapters, manga), manga)
    }

    override suspend fun deletePendingChapters() {
        val pendingChapters = pendingDeleter.getPendingChapters()
        for ((manga, chapters) in pendingChapters) {
            val gateway = sourceManager.get(manga.source) ?: continue
            val legacySource =
                (gateway as? LegacySourceGateway)?.delegate
                    ?: throw IllegalStateException("Expected LegacySourceGateway for deletePendingChapters")
            deleteChapters(chapters, manga, gateway)
        }
    }

    /**
     * Renames source download folder
     *
     * @param oldSource the old source.
     * @param newSource the new source.
     */
    override fun renameSource(oldSource: SourceGateway, newSource: SourceGateway) {
        val legacyOldSource =
            (oldSource as? LegacySourceGateway)?.delegate
                ?: throw IllegalStateException("Expected LegacySourceGateway for renameSource")
        val legacyNewSource =
            (newSource as? LegacySourceGateway)?.delegate
                ?: throw IllegalStateException("Expected LegacySourceGateway for renameSource")
        val oldFolder = provider.findSourceDir(oldSource) ?: return
        val newName = provider.getSourceDirName(newSource)

        if (oldFolder.name == newName) return

        val capitalizationChanged = oldFolder.name.equals(newName, ignoreCase = true)
        if (capitalizationChanged) {
            val tempName = newName + Downloader.TMP_DIR_SUFFIX
            if (!oldFolder.renameTo(tempName)) {
                logcat(LogPriority.ERROR) { "Failed to rename source download folder: $oldFolder" }
                return
            }
        }

        if (!oldFolder.renameTo(newName)) {
            logcat(LogPriority.ERROR) { "Failed to rename source download folder: $oldFolder" }
        }
    }

    /**
     * Renames manga download folder
     *
     * @param manga the manga
     * @param newTitle the new manga title.
     */
    override suspend fun renameManga(manga: Manga, newTitle: String) {
        val gateway = sourceManager.getOrStub(manga.source)
        val legacySource =
            (gateway as? LegacySourceGateway)?.delegate
                ?: throw IllegalStateException("Expected LegacySourceGateway for renameManga")
        val oldFolder = provider.findMangaDir(manga.title, gateway) ?: return
        val newName = provider.getMangaDirName(newTitle)

        if (oldFolder.name == newName) return

        // just to be safe, don't allow downloads for this manga while renaming it
        downloader.removeFromQueue(manga)

        val capitalizationChanged = oldFolder.name.equals(newName, ignoreCase = true)
        if (capitalizationChanged) {
            val tempName = newName + Downloader.TMP_DIR_SUFFIX
            if (!oldFolder.renameTo(tempName)) {
                logcat(LogPriority.ERROR) { "Failed to rename manga download folder: $oldFolder" }
                return
            }
        }

        if (oldFolder.renameTo(newName)) {
            cache.renameManga(manga, oldFolder, newTitle)
        } else {
            logcat(LogPriority.ERROR) { "Failed to rename manga download folder: $oldFolder" }
        }
    }

    /**
     * Renames an already downloaded chapter
     *
     * @param source the source of the manga.
     * @param manga the manga of the chapter.
     * @param oldChapter the existing chapter with the old name.
     * @param newChapter the target chapter with the new name.
     */
    override suspend fun renameChapter(source: SourceGateway, manga: Manga, oldChapter: Chapter, newChapter: Chapter) {
        val legacySource =
            (source as? LegacySourceGateway)?.delegate
                ?: throw IllegalStateException("Expected LegacySourceGateway for renameChapter")
        val oldNames = provider.getValidChapterDirNames(oldChapter.name, oldChapter.scanlator, oldChapter.url)
        val mangaDir = provider.getMangaDir(manga.title, source).getOrElse { e ->
            logcat(LogPriority.ERROR, e) { "Manga download folder doesn't exist. Skipping renaming after source sync" }
            return
        }

        // Assume there's only 1 version of the chapter name formats present
        val oldDownload = oldNames.asSequence()
            .mapNotNull { mangaDir.findFile(it) }
            .firstOrNull() ?: return

        val disallowNonAscii = libraryPreferences.disallowNonAsciiFilenames().get()
        var newName = provider.getChapterDirName(
            newChapter.name,
            newChapter.scanlator,
            newChapter.url,
            disallowNonAscii,
        )
        if (oldDownload.isFile && oldDownload.extension == "cbz") {
            newName += ".cbz"
        }

        if (oldDownload.name == newName) return

        if (oldDownload.renameTo(newName)) {
            cache.removeChapter(oldChapter, manga)
            cache.addChapter(newName, mangaDir, manga)
        } else {
            logcat(LogPriority.ERROR) { "Could not rename downloaded chapter: ${oldNames.joinToString()}" }
        }
    }

    private suspend fun getChaptersToDelete(chapters: List<Chapter>, manga: Manga): List<Chapter> {
        // Retrieve the categories that are set to exclude from being deleted on read
        val categoriesToExclude = downloadPreferences.removeExcludeCategories().get().mapTo(HashSet(), String::toLong)

        val categoriesForManga = getCategories.await(manga.id)
            .map { it.id }
            .ifEmpty { listOf(0) }
        val filteredCategoryManga = if (categoriesForManga.any { it in categoriesToExclude }) {
            chapters.filterNot { it.read }
        } else {
            chapters
        }

        return if (!downloadPreferences.removeBookmarkedChapters().get()) {
            filteredCategoryManga.filterNot { it.bookmark }
        } else {
            filteredCategoryManga
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun statusFlow(): Flow<Download> = queueState
        .flatMapLatest { downloads ->
            downloads
                .map { download ->
                    download.statusFlow.drop(1).map { download }
                }
                .merge()
        }
        .onStart {
            emitAll(
                queueState.value.filter { download -> download.status == Download.State.DOWNLOADING }.asFlow(),
            )
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun progressFlow(): Flow<Download> = queueState
        .flatMapLatest { downloads ->
            downloads
                .map { download ->
                    download.progressFlow.drop(1).map { download }
                }
                .merge()
        }
        .onStart {
            emitAll(
                queueState.value.filter { download -> download.status == Download.State.DOWNLOADING }
                    .asFlow(),
            )
        }
}
