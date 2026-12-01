package ephyra.domain.download.model

import ephyra.domain.chapter.interactor.GetChapter
import ephyra.domain.chapter.model.Chapter
import ephyra.domain.manga.interactor.GetManga
import ephyra.domain.manga.model.Manga
import ephyra.domain.source.model.legacy.LegacyPage
import ephyra.domain.source.service.SourceManager
import ephyra.source.api.SourceGateway
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

data class Download(
    val source: SourceGateway,
    val manga: Manga,
    val chapter: Chapter,
) {
    var pages: List<LegacyPage>? = null

    val totalProgress: Int
        get() = pages?.sumOf(LegacyPage::progress) ?: 0

    val downloadedImages: Int
        get() = pages?.count { it.status == LegacyPage.State.READY } ?: 0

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
    val progressFlow = flow {
        if (pages == null) {
            emit(0)
            while (pages == null) {
                delay(50)
            }
        }

        val progressFlows = pages!!.map(LegacyPage::progressFlow)
        emitAll(combine(progressFlows) { it.average().toInt() })
    }
        .distinctUntilChanged()
        .debounce(50)

    val progress: Int
        get() {
            val pages = pages ?: return 0
            return pages.map(LegacyPage::progress).average().toInt()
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
