package ephyra.feature.manga

import ephyra.domain.chapter.model.Chapter

/**
 * What a chapter row renders — a domain-free value snapshot.
 *
 * The chapter list takes this, never a [Chapter]; [MangaViewModel] maps at the
 * state boundary (the `HistoryUiItem`/`LibraryItem`/`MangaUiItem` precedent).
 */
data class ChapterUiItem(
    val id: Long,
    val name: String,
    val url: String,
    val chapterNumber: Double,
    val scanlator: String?,
    val read: Boolean,
    val bookmark: Boolean,
    val lastPageRead: Long,
    val dateUpload: Long,
)

/** Maps a domain [Chapter] to the UI snapshot. Pure. */
fun Chapter.toUiItem(): ChapterUiItem = ChapterUiItem(
    id = id,
    name = name,
    url = url,
    chapterNumber = chapterNumber,
    scanlator = scanlator,
    read = read,
    bookmark = bookmark,
    lastPageRead = lastPageRead,
    dateUpload = dateUpload,
)
