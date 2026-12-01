package ephyra.domain.source.model.legacy

/**
 * Domain-owned replacement for [eu.kanade.tachiyomi.source.model.SManga].
 */
data class LegacySManga(
    var url: String = "",
    var title: String = "",
    var artist: String? = null,
    var author: String? = null,
    var description: String? = null,
    var genre: String? = null,
    var genres: List<String> = emptyList(),
    var readingMode: ReadingMode? = null,
    var banner: String? = null,
    var altTitles: List<String> = emptyList(),
    var language: String? = null,
    var score: Int? = null,
    var contentRating: ContentRating = ContentRating.SAFE,
    var status: Int = 0,
    var thumbnail_url: String? = null,
    var update_strategy: LegacyUpdateStrategy = LegacyUpdateStrategy.ALWAYS_UPDATE,
    var initialized: Boolean = false,
    var memo: String = "{}",
) {
    fun effectiveGenres(): List<String>? {
        if (genres.isNotEmpty()) return genres
        if (genre.isNullOrBlank()) return null
        return genre?.split(", ")?.map { it.trim() }?.filterNot { it.isBlank() }?.distinct()
    }

    fun copy(): LegacySManga = create().also {
        it.url = url
        it.title = title
        it.artist = artist
        it.author = author
        it.description = description
        it.genre = genre
        it.genres = genres
        it.status = status
        it.thumbnail_url = thumbnail_url
        it.update_strategy = update_strategy
        it.initialized = initialized
        it.memo = memo
        it.banner = banner
        it.altTitles = altTitles
        it.language = language
        it.score = score
        it.contentRating = contentRating
        it.readingMode = readingMode
    }

    enum class ContentRating { SAFE, SUGGESTIVE, ADULT }
    enum class ReadingMode { RIGHT_TO_LEFT, LEFT_TO_RIGHT, LONG_STRIP }

    companion object {
        const val UNKNOWN = 0
        const val ONGOING = 1
        const val COMPLETED = 2
        const val LICENSED = 3
        const val PUBLISHING_FINISHED = 4
        const val CANCELLED = 5
        const val ON_HIATUS = 6

        fun create(): LegacySManga = LegacySManga()
    }
}

/**
 * Domain-owned replacement for [eu.kanade.tachiyomi.source.model.SMangaUpdate].
 */
class LegacySMangaUpdate(
    val manga: suspend () -> LegacySManga,
    val chapters: suspend () -> List<LegacySChapter>,
) {
    constructor(manga: LegacySManga, chapters: List<LegacySChapter>) : this({ manga }, { chapters })
    constructor(manga: LegacySManga, chapters: suspend () -> List<LegacySChapter>) : this({ manga }, chapters)

    @Deprecated("Use the suspend API instead")
    fun getMangaLegacy(): LegacySManga = kotlinx.coroutines.runBlocking { manga() }

    @Deprecated("Use the suspend API instead")
    fun getChaptersLegacy(): List<LegacySChapter> = kotlinx.coroutines.runBlocking { chapters() }
}

/**
 * Domain-owned replacement for [eu.kanade.tachiyomi.source.model.MangasPage].
 */
data class LegacyMangasPage(val mangas: List<LegacySManga>, val hasNextPage: Boolean)
