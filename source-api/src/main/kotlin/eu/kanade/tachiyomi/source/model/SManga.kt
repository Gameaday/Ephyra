@file:Suppress("PropertyName")

package eu.kanade.tachiyomi.source.model

import kotlinx.serialization.json.JsonObject
import java.io.Serializable

interface SManga : Serializable {

    var url: String

    var title: String

    /**
     * Alternative titles for the manga.
     *
     * This list can include official translations, romanizations,
     * or other titles the series is known by in different regions or languages.
     *
     * @since tachiyomix 1.7
     */
    var altTitles: List<String>

    var thumbnail_url: String?

    /**
     * URL of the manga's banner image.
     *
     * Typically, a wide image shown in headers or detailed views.
     * May be `null` if the source does not provide one.
     *
     * @since tachiyomix 1.7
     */
    var banner: String?

    var artist: String?

    var author: String?

    var status: Int

    /**
     * Primary language of the manga.
     *
     * Expected to be a valid IETF BCP 47 language tag, for example:
     * * `"en"` → English
     * * `"en-US"` → English (United States)
     * * `"zh-Hant"` → Traditional Chinese
     * * `"es-419"` → Spanish (Latin America)
     * * `"mul"` → Multiple languages
     * * `"und"` → Undetermined
     *
     * If `Source.language` is not `"mul"`, any non-null value must match it.
     * A `null` value should be treated as `Source.language`.
     *
     * @see eu.kanade.tachiyomi.source.Source.language
     * @see SChapter.language
     * @since tachiyomix 1.7
     */
    var language: String?

    /**
     * Language the manga was originally published in.
     *
     * Expected to be a valid IETF BCP 47 language tag, following the same format as [language].
     * `null` if unknown.
     *
     * @see language
     * @since tachiyomix 1.7
     */
    var originalLanguage: String?

    /**
     * Age-based content rating of the manga.
     *
     * `null` if unknown.
     *
     * @since tachiyomix 1.7
     */
    var contentRating: ContentRating?

    /**
     * Source-provided rating of the manga.
     *
     * `null` if the source has no rating for it.
     *
     * @see Rating
     * @since tachiyomix 1.7
     */
    var rating: Rating?

    /**
     * Legacy percentile rating score kept for `tachiyomix 1.7.0-pr1` compatibility.
     * Prefer [rating] instead.
     */
    @Deprecated("Provide SManga.rating instead")
    var score: Int?

    var description: String?

    /**
     * Single-genre string. Deprecated upstream in favour of [genres]; kept because extensions
     * compiled against older APIs still assign it. Backed by [genres] in [SMangaImpl].
     */
    @Deprecated("Provide SManga.genres instead")
    var genre: String?

    /**
     * Genres, as the list the source actually reports.
     *
     * @since tachiyomix 1.7
     */
    var genres: List<String>

    /**
     * Links to other sites about the manga, such as its official site or where to buy it.
     *
     * @see ExternalLink
     * @since tachiyomix 1.7
     */
    var externalLinks: List<ExternalLink>

    /**
     * Labelled information about the manga that has no property of its own. Defaults to an empty list.
     *
     * @see ExtraInfo
     * @since tachiyomix 1.7
     */
    var extraInfo: List<ExtraInfo>

    /**
     * Ids of the manga on trackers, keyed by tracker.
     *
     * Only include trackers the source knows the id for. Defaults to an empty map.
     *
     * @see Tracker
     * @since tachiyomix 1.7
     */
    var trackers: Map<Tracker, String>

    /**
     * Counts for the whole manga. Defaults to [Stats] with all counts unknown.
     *
     * @since tachiyomix 1.7
     */
    var stats: Stats

    /**
     * Preferred reading mode provided by the source, or the majority from the source.
     *
     * Leave it `null` if the source provides entries of various modes and doesn't provide explicit data.
     *
     * @since tachiyomix 1.7
     */
    var readingMode: ReadingMode?

    var update_strategy: UpdateStrategy

    var initialized: Boolean

    /**
     * Extra metadata associated with the manga.
     *
     * The JSON object is not visible to users and is intended for internal or source-specific
     * purposes. Apps may define their own namespaced keys (e.g., `"ephyra.*"`) for sources to
     * populate.
     *
     * @since tachiyomix 1.6
     */
    var memo: JsonObject

    @Suppress("DEPRECATION")
    fun effectiveGenres(): List<String>? {
        if (genres.isNotEmpty()) return genres
        if (genre.isNullOrBlank()) return null
        return genre?.split(", ")?.map { it.trim() }?.filterNot { it.isBlank() }?.distinct()
    }

    @Suppress("DEPRECATION")
    fun copy() = create().also {
        it.url = url
        it.title = title
        it.altTitles = altTitles
        it.artist = artist
        it.author = author
        it.description = description
        it.genres = genres
        it.status = status
        it.thumbnail_url = thumbnail_url
        it.banner = banner
        it.language = language
        it.originalLanguage = originalLanguage
        it.contentRating = contentRating
        it.rating = rating
        it.score = score
        it.externalLinks = externalLinks
        it.extraInfo = extraInfo
        it.trackers = trackers
        it.stats = stats
        it.readingMode = readingMode
        it.update_strategy = update_strategy
        it.initialized = initialized
        it.memo = memo
    }

    /**
     * Rating of a manga on the source.
     *
     * @property score Percentile score, between 0 and 100.
     * @property votes Number of ratings behind [score], `null` if unknown.
     * @since tachiyomix 1.7
     */
    class Rating(
        val score: Int,
        val votes: Int? = null,
    )

    /**
     * Link to another site about a manga.
     *
     * @property label What the link is, shown to the user as given.
     * @property url Absolute URL of the link.
     * @property language Language of the linked site, as an IETF BCP 47 tag like [SManga.language].
     * `null` if unknown or not tied to a language.
     * @since tachiyomix 1.7
     */
    class ExternalLink(
        val label: String,
        val url: String,
        val language: String? = null,
    )

    /**
     * Entry of [SManga.extraInfo].
     *
     * @property label What the value is, shown to the user as given.
     * @property value Value of the entry, shown to the user as given.
     * @since tachiyomix 1.7
     */
    class ExtraInfo(
        val label: String,
        val value: String,
    )

    /**
     * Trackers a source can give the manga's id for in [SManga.trackers].
     *
     * @since tachiyomix 1.7
     */
    enum class Tracker {
        AniList,
        Bangumi,
        Comick,
        Hikka,
        Kitsu,
        MangaBaka,
        MangaUpdates,
        MyAnimeList,
        Shikimori,
        AnimePlanet,
        NovelUpdates,
    }

    /**
     * Counts for a manga on the source. A count is `null` if the source does not provide it.
     *
     * @property views Number of times the manga was viewed or read.
     * @property likes Number of likes the manga received.
     * @property followers Number of users following the manga, such as subscribers or bookmarks.
     * @since tachiyomix 1.7
     */
    data class Stats(
        val views: Long? = null,
        val likes: Long? = null,
        val followers: Long? = null,
    )

    enum class ContentRating {
        /** Suitable for all ages. */
        Everyone,

        /** Suitable for teens. May contain violence, suggestive themes or strong language. */
        Teen,

        /** Suitable for mature readers. May contain intense violence, gore, sexual content or strong language. */
        Mature,

        /** Suitable for adults only. */
        Adults,
    }

    enum class ReadingMode {
        /** Pages read from right to left, as in most manga. */
        RightToLeft,

        /** Pages read from left to right, as in most comics. */
        LeftToRight,

        /** One continuous vertical strip, as in most webtoons. */
        LongStrip,
    }

    companion object {
        const val UNKNOWN = 0
        const val ONGOING = 1
        const val COMPLETED = 2
        const val LICENSED = 3
        const val PUBLISHING_FINISHED = 4

        /** The manga's publication stopped before its planned end. */
        const val CANCELLED = 5
        const val ON_HIATUS = 6

        /**
         * The source stopped releasing the manga, while its publication goes on.
         *
         * @since tachiyomix 1.7
         */
        const val DROPPED = 7

        /**
         * The manga is announced but hasn't started publishing.
         *
         * @since tachiyomix 1.7
         */
        const val UPCOMING = 8

        fun create(): SManga {
            return SMangaImpl()
        }
    }
}
