package ephyra.feature.manga

import ephyra.domain.manga.model.MangaWithChapterCount

/**
 * A duplicate-series row — a domain-free value snapshot.
 *
 * The duplicate dialog takes this, never a [MangaWithChapterCount]; the
 * ViewModel maps back to the domain by id (the `HistoryUiItem` precedent).
 */
data class DuplicateMangaUiItem(
    val manga: MangaUiItem,
    val chapterCount: Int,
)

/** Maps a domain [MangaWithChapterCount] to the UI snapshot. Pure. */
fun MangaWithChapterCount.toUiItem(): DuplicateMangaUiItem = DuplicateMangaUiItem(
    manga = manga.toUiItem(),
    chapterCount = chapterCount.toInt(),
)
