package ephyra.domain.chapter.model

import ephyra.domain.source.model.legacy.LegacySChapter
import ephyra.source.api.SourceContentUnit

data class Chapter(
    val id: Long,
    val mangaId: Long,
    val read: Boolean,
    val bookmark: Boolean,
    val lastPageRead: Long,
    val dateFetch: Long,
    val sourceOrder: Long,
    val url: String,
    val name: String,
    val dateUpload: Long,
    val chapterNumber: Double,
    val scanlator: String?,
    val lastModifiedAt: Long,
    val version: Long,
) {
    val isRecognizedNumber: Boolean
        get() = chapterNumber >= 0f

    fun copyFrom(other: Chapter): Chapter {
        return copy(
            name = other.name,
            url = other.url,
            dateUpload = other.dateUpload,
            chapterNumber = other.chapterNumber,
            scanlator = other.scanlator?.ifBlank { null },
        )
    }

    companion object {
        fun create() = Chapter(
            id = -1,
            mangaId = -1,
            read = false,
            bookmark = false,
            lastPageRead = 0,
            dateFetch = 0,
            sourceOrder = 0,
            url = "",
            name = "",
            dateUpload = -1,
            chapterNumber = -1.0,
            scanlator = null,
            lastModifiedAt = 0,
            version = 1,
        )
    }
}

/**
 * Converts a [SourceContentUnit] (from SourceGateway) to a domain [Chapter].
 * The [mangaId] and [sourceOrder] must be provided by the caller as they are
 * not part of the source's unit data.
 */
fun SourceContentUnit.toDomainChapter(mangaId: Long, sourceOrder: Long): Chapter {
    return Chapter(
        id = -1,
        mangaId = mangaId,
        read = false,
        bookmark = false,
        lastPageRead = 0,
        dateFetch = 0,
        sourceOrder = sourceOrder,
        url = url,
        name = title,
        dateUpload = dateUpload,
        chapterNumber = number,
        scanlator = scanlator,
        lastModifiedAt = 0,
        version = 1,
    )
}

/**
 * Bridge to legacy [LegacySChapter] extension API.
 * This should be removed once all extension dependencies are migrated to use [Chapter] directly.
 */
@Deprecated(
    message = "Use Chapter directly. This bridge exists only for legacy extension API compatibility.",
    replaceWith = ReplaceWith("/* Remove: extension API should accept Chapter directly */"),
)
fun Chapter.toLegacySChapter(): LegacySChapter {
    return LegacySChapter().also {
        it.url = url
        it.name = name
        it.date_upload = dateUpload
        it.chapter_number = chapterNumber.toFloat()
        it.scanlator = scanlator
    }
}

fun Chapter.copyFromLegacySChapter(sChapter: LegacySChapter): Chapter {
    return this.copy(
        name = sChapter.name,
        url = sChapter.url,
        dateUpload = sChapter.date_upload,
        chapterNumber = sChapter.chapter_number.toDouble(),
        scanlator = sChapter.scanlator?.ifBlank { null }?.trim(),
    )
}
