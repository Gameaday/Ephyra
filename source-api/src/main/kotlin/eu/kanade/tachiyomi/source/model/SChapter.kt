@file:Suppress("PropertyName")

package eu.kanade.tachiyomi.source.model

import kotlinx.serialization.json.JsonObject
import java.io.Serializable
import kotlin.time.Instant

interface SChapter : Serializable {

    var url: String

    var name: String

    /**
     * Thumbnail image of the chapter.
     *
     * `null` if the source has none for it.
     *
     * @see Thumbnail
     * @since tachiyomix 1.7
     */
    var thumbnail: Thumbnail?

    /** Volume number in string form. `null` for unnumbered volumes. */
    var volume: String?

    /**
     * Chapter number as a float. Deprecated upstream in favour of [number].
     * Backed by [number] in [SChapterImpl].
     */
    @Deprecated("Provide SChapter.number instead")
    var chapter_number: Float

    /**
     * Chapter number in string form — `"1"`, `"1.5"`, `"1a"`, `"-1"`, or `"nan"`.
     *
     * @see volume
     * @since tachiyomix 1.7
     */
    var number: String?

    /**
     * Single scanlator. Deprecated upstream in favour of [scanlators].
     * Backed by [scanlators] in [SChapterImpl].
     */
    @Deprecated("Provide SChapter.scanlators instead")
    var scanlator: String?

    /** Scanlation groups, as the list the source actually reports. */
    var scanlators: List<String>

    var date_upload: Long

    /**
     * BCP 47 tag for the chapter's content language. `null` means "same as the manga's".
     *
     * @see eu.kanade.tachiyomi.source.Source.language
     * @see SManga.language
     * @since tachiyomix 1.7
     */
    var language: String?

    /**
     * Access state of the chapter. Defaults to [ContentAccess.Open].
     *
     * @see note
     * @since tachiyomix 1.7
     */
    var contentAccess: ContentAccess

    /**
     * Legacy lock flag kept for `tachiyomix 1.7.0-pr1` compatibility.
     * Prefer [contentAccess] instead.
     */
    @Deprecated("Provide SChapter.contentAccess instead")
    var locked: Boolean

    /** Free-form note shown alongside the chapter — availability dates, and so on. */
    var note: String?

    /**
     * Counts for the chapter. Defaults to [Stats] with all counts unknown.
     *
     * @since tachiyomix 1.7
     */
    var stats: Stats

    /**
     * Whether the chapter has background music. Defaults to `false`.
     *
     * @see Page.musicKey
     * @since tachiyomix 1.7
     */
    var hasMusic: Boolean

    /**
     * Extra metadata associated with the chapter.
     *
     * The JSON object is not visible to users and is intended for internal or source-specific
     * purposes. Apps may define their own namespaced keys (e.g., `"ephyra.*"`) for sources to
     * populate.
     *
     * @since tachiyomix 1.6
     */
    var memo: JsonObject

    fun copyFrom(other: SChapter) {
        name = other.name
        url = other.url
        date_upload = other.date_upload
        volume = other.volume
        number = other.number
        scanlators = other.scanlators
        language = other.language
        contentAccess = other.contentAccess
        note = other.note
        stats = other.stats
        hasMusic = other.hasMusic
        memo = other.memo
        thumbnail = other.thumbnail
    }

    /**
     * The chapter number, preferring the string form and treating `"nan"` as absent.
     */
    @Suppress("DEPRECATION")
    fun effectiveNumber(): String? =
        number?.takeUnless { it.isBlank() || it == "nan" }
            ?: chapter_number.takeIf { it > 0f }?.toString()

    /**
     * The scanlation group, preferring the list form.
     */
    @Suppress("DEPRECATION")
    fun effectiveScanlator(): String? =
        scanlators.firstOrNull() ?: scanlator?.takeIf(String::isNotBlank)

    /**
     * Thumbnail image of a chapter.
     *
     * @property url Absolute URL of the image.
     * @property aspectRatio Width divided by height of the image. The app clamps it between `0.5` and `2.0`.
     * @since tachiyomix 1.7
     */
    class Thumbnail(
        val url: String,
        val aspectRatio: Double = 1.0,
    )

    /**
     * Counts for a chapter on the source. A count is `null` if the source does not provide it.
     *
     * @property views Number of times the chapter was viewed or read.
     * @property likes Number of likes the chapter received.
     * @since tachiyomix 1.7
     */
    data class Stats(
        val views: Long? = null,
        val likes: Long? = null,
    )

    sealed interface ContentAccess {
        /** Readable without unlocking. */
        data object Open : ContentAccess

        /** Unlocked by the user. */
        data object Unlocked : ContentAccess

        /** Needs unlocking before it can be read. */
        data object Locked : ContentAccess

        /** Locked, and unlocks on its own at [unlockAt]. */
        data class Scheduled(val unlockAt: Instant) : ContentAccess
    }

    companion object {
        fun create(): SChapter {
            return SChapterImpl()
        }
    }
}
