package ephyra.source.bridge

import ephyra.domain.chapter.model.Chapter
import eu.kanade.tachiyomi.source.model.SChapter

/**
 * Boundary conversion from the domain [Chapter] to the legacy extension ABI's [SChapter].
 *
 * The reverse conversion is deliberately absent: the domain reads chapters through the target
 * `SourceContentUnit` contract, so a legacy inbound chapter mapper would be dead code.
 */
fun Chapter.toSChapter(): SChapter {
    return SChapter.create().also {
        it.url = url
        it.name = name
        it.date_upload = dateUpload
        it.chapter_number = chapterNumber.toFloat()
        it.scanlator = scanlator
    }
}
