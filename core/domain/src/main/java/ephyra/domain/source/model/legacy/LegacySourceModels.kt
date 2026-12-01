package ephyra.domain.source.model.legacy

import ephyra.domain.content.model.ContentType
import kotlinx.serialization.Serializable

/**
 * Domain-owned replacement for [eu.kanade.tachiyomi.source.Source].
 * This interface mirrors the legacy extension ABI surface exactly so that
 * domain code can depend on it without importing the Tachiyomi package.
 */
interface LegacySource {

    val id: Long
    val name: String
    val lang: String
    val supportsLatest: Boolean

    fun getFilterList(): LegacyFilterList

    suspend fun getPopularManga(page: Int): LegacyMangasPage
    suspend fun getLatestUpdates(page: Int): LegacyMangasPage
    suspend fun getSearchManga(page: Int, query: String, filters: LegacyFilterList): LegacyMangasPage
    suspend fun getMangaUpdate(
        manga: LegacySManga,
        chapters: List<LegacySChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): LegacySMangaUpdate
    suspend fun getMangaDetails(manga: LegacySManga): LegacySManga
    suspend fun getChapterList(manga: LegacySManga): List<LegacySChapter>
    suspend fun getPageList(chapter: LegacySChapter): List<LegacyPage>
}

/**
 * Domain-owned replacement for [eu.kanade.tachiyomi.source.CatalogueSource].
 */
interface LegacyCatalogueSource : LegacySource {
    override val lang: String
    override val supportsLatest: Boolean
}

/**
 * Domain-owned replacement for [eu.kanade.tachiyomi.source.online.HttpSource].
 * Abstract base class for HTTP-based sources.
 */
abstract class LegacyHttpSource : LegacyCatalogueSource {

    protected open val network: Any = TODO("NetworkHelper not available in domain layer")

    abstract val baseUrl: String

    open fun getHomeUrl(): String = baseUrl

    open val versionId: Int = 1

    override val id: Long by lazy { generateId(name, lang, versionId) }

    open val headers: Any = TODO("Headers not available in domain layer")

    open val client: Any = TODO("OkHttpClient not available in domain layer")

    protected fun generateId(name: String, lang: String, versionId: Int): Long {
        val key = "${name.lowercase()}/$lang/$versionId"
        val bytes = java.security.MessageDigest.getInstance("MD5").digest(key.toByteArray())
        return (0..7).map { bytes[it].toLong() and 0xff shl 8 * (7 - it) }.reduce(Long::or) and Long.MAX_VALUE
    }

    protected open fun headersBuilder(): Any = TODO()

    override fun toString(): String = "$name (${lang.uppercase()})"

    override suspend fun getPopularManga(page: Int): LegacyMangasPage = TODO()
    override suspend fun getSearchManga(page: Int, query: String, filters: LegacyFilterList): LegacyMangasPage = TODO()
    override suspend fun getLatestUpdates(page: Int): LegacyMangasPage = TODO()

    override suspend fun getMangaUpdate(
        manga: LegacySManga,
        chapters: List<LegacySChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): LegacySMangaUpdate = TODO()

    override suspend fun getMangaDetails(manga: LegacySManga): LegacySManga = TODO()
    override suspend fun getChapterList(manga: LegacySManga): List<LegacySChapter> = TODO()
    override suspend fun getPageList(chapter: LegacySChapter): List<LegacyPage> = TODO()

    open suspend fun getImage(page: LegacyPage, existingSize: Long = 0L): Any = TODO()
    protected open fun imageRequest(page: LegacyPage): Any = TODO()

    protected fun LegacySChapter.setUrlWithoutDomain(url: String) {
        this.url = getUrlWithoutDomain(url)
    }

    protected fun LegacySManga.setUrlWithoutDomain(url: String) {
        this.url = getUrlWithoutDomain(url)
    }

    private fun getUrlWithoutDomain(orig: String): String {
        return try {
            val uri = java.net.URI(orig.replace(" ", "%20"))
            var out = uri.path
            if (uri.query != null) out += "?" + uri.query
            if (uri.fragment != null) out += "#" + uri.fragment
            out
        } catch (_: java.net.URISyntaxException) {
            orig
        }
    }

    open fun getMangaUrl(manga: LegacySManga): String = TODO()
    open fun getChapterUrl(chapter: LegacySChapter): String = TODO()
    open fun prepareNewChapter(chapter: LegacySChapter, manga: LegacySManga) {}
}
