package ephyra.domain.source.model.legacy

import kotlinx.serialization.Serializable

/**
 * Domain-owned replacement for [eu.kanade.tachiyomi.source.model.Page].
 */
@Serializable
data class LegacyPage(
    val index: Int,
    val url: String = "",
    var imageUrl: String? = null,
    var uri: String? = null,
) {
    val number: Int get() = index + 1

    enum class State {
        QUEUE,
        LOAD_PAGE,
        DOWNLOAD_IMAGE,
        READY,
    }
}

/**
 * Domain-owned replacement for [eu.kanade.tachiyomi.source.model.SChapter].
 */
data class LegacySChapter(
    var url: String = "",
    var name: String = "",
    var date_upload: Long = 0L,
    var chapter_number: Float = 0f,
    var number: String? = null,
    var volume: String? = null,
    var scanlator: String? = null,
    var scanlators: List<String> = emptyList(),
    var language: String? = null,
    var locked: Boolean = false,
    var note: String? = null,
) {
    fun effectiveNumber(): String? = number ?: chapter_number.takeIf { it > 0f }?.toString()

    fun copyFrom(other: LegacySChapter) {
        url = other.url
        name = other.name
        date_upload = other.date_upload
        chapter_number = other.chapter_number
        scanlator = other.scanlator
        number = other.number
        volume = other.volume
        scanlators = other.scanlators
        language = other.language
        locked = other.locked
        note = other.note
    }

    companion object {
        fun create(): LegacySChapter = LegacySChapter()
    }
}
