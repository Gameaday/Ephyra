package ephyra.domain.download.model

import ephyra.domain.chapter.interactor.GetChapter
import ephyra.domain.chapter.model.Chapter
import ephyra.domain.manga.interactor.GetManga
import ephyra.domain.manga.model.Manga
import ephyra.domain.source.service.SourceManager
import ephyra.source.api.SourceGateway
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

data class Download(
    val source: SourceGateway,
    val manga: Manga,
    val chapter: Chapter,
) {
    @Transient
    private val _pages = MutableStateFlow<List<DownloadPage>>(emptyList())

    /** The page list as an observable snapshot; empty until the pages are built. */
    val pages: StateFlow<List<DownloadPage>> = _pages.asStateFlow()

    fun setPages(pages: List<DownloadPage>) {
        _pages.value = pages
    }

    /** Copy-on-write update of one page; the list is never mutated in place. */
    fun updatePage(index: Int, transform: (DownloadPage) -> DownloadPage) {
        _pages.value = _pages.value.map { if (it.index == index) transform(it) else it }
    }

    val totalProgress: Int
        get() = _pages.value.sumOf { it.progress }

    val downloadedImages: Int
        get() = _pages.value.count { it.isReady }

    @Transient
    private val _statusFlow = MutableStateFlow(State.NOT_DOWNLOADED)

    @Transient
    val statusFlow = _statusFlow.asStateFlow()
    var status: State
        get() = _statusFlow.value
        set(status) {
            _statusFlow.value = status
        }

    @Transient
    val progressFlow = _pages
        .map { pages -> if (pages.isEmpty()) 0 else pages.sumOf { it.progress } / pages.size }
        .distinctUntilChanged()
        .debounce(50)

    val progress: Int
        get() {
            val pages = _pages.value
            if (pages.isEmpty()) return 0
            return pages.sumOf { it.progress } / pages.size
        }

    enum class State(val value: Int) {
        NOT_DOWNLOADED(0),
        QUEUE(1),
        DOWNLOADING(2),
        DOWNLOADED(3),
        ERROR(4),
    }

    companion object {
        suspend fun fromChapterId(
            chapterId: Long,
            getChapter: GetChapter,
            getManga: GetManga,
            sourceManager: SourceManager,
        ): Download? {
            val chapter = getChapter.await(chapterId) ?: return null
            val manga = getManga.await(chapter.mangaId) ?: return null
            val gateway = sourceManager.get(manga.source) ?: return null

            return Download(gateway, manga, chapter)
        }
    }
}
