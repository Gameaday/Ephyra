package ephyra.feature.reader.loader

import android.app.Application
import android.net.Uri
import com.hippo.unifile.UniFile
import ephyra.core.archive.archiveReader
import ephyra.core.download.DownloadProvider
import ephyra.domain.download.service.DownloadManager
import ephyra.domain.manga.model.Manga
import ephyra.feature.reader.model.PageResource
import ephyra.feature.reader.model.PageState
import ephyra.feature.reader.model.ReaderChapter
import ephyra.feature.reader.model.ReaderPage
import ephyra.source.api.SourceGateway

internal class DownloadPageLoader(
    private val chapter: ReaderChapter,
    private val manga: Manga,
    private val source: SourceGateway,
    private val downloadManager: DownloadManager,
    private val downloadProvider: DownloadProvider,
    private val context: Application,
) : PageLoader() {

    @Volatile
    private var archivePageLoader: ArchivePageLoader? = null

    override var isLocal: Boolean = true

    override suspend fun getPages(): List<ReaderPage> {
        check(!isRecycled)
        val dbChapter = chapter.chapter
        val chapterPath = downloadProvider.findChapterDir(
            dbChapter.name,
            dbChapter.scanlator,
            dbChapter.url,
            manga.title,
            source,
        )
        return if (chapterPath?.isFile == true) {
            getPagesFromArchive(chapterPath)
        } else {
            getPagesFromDirectory()
        }
    }

    override fun recycle() {
        super.recycle()
        archivePageLoader?.recycle()
    }

    private suspend fun getPagesFromArchive(file: UniFile): List<ReaderPage> {
        val loader = ArchivePageLoader(file.archiveReader(context)).also { archivePageLoader = it }
        return loader.getPages()
    }

    private fun getPagesFromDirectory(): List<ReaderPage> {
        val pages = downloadManager.buildPageList(
            source,
            manga,
            chapter.chapter,
        )
        return pages.map { page ->
            ReaderPage(
                page.index,
                page.url,
                page.imageUrl,
                PageResource().apply {
                    stream = {
                        requireNotNull(
                            context.contentResolver.openInputStream(
                                page.uri?.let {
                                    Uri.parse(it)
                                } ?: Uri.EMPTY,
                            ),
                        ) {
                            "Could not open input stream for page URI: ${page.uri}"
                        }
                    }
                },
            ).apply {
                status = PageState.Ready
            }
        }
    }

    override suspend fun loadPage(page: ReaderPage) {
        check(!isRecycled)
        archivePageLoader?.loadPage(page)
    }
}
