package ephyra.feature.manga

import ephyra.domain.download.model.Download

enum class ChapterDownloadState { NOT_DOWNLOADED, QUEUE, DOWNLOADING, DOWNLOADED, ERROR }

fun Download.State.toUiState(): ChapterDownloadState =
    when (this) {
        Download.State.NOT_DOWNLOADED -> ChapterDownloadState.NOT_DOWNLOADED
        Download.State.QUEUE -> ChapterDownloadState.QUEUE
        Download.State.DOWNLOADING -> ChapterDownloadState.DOWNLOADING
        Download.State.DOWNLOADED -> ChapterDownloadState.DOWNLOADED
        Download.State.ERROR -> ChapterDownloadState.ERROR
    }
