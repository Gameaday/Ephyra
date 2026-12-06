package ephyra.source.bridge

import ephyra.source.api.SourceNotInstalledException
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate

/**
 * The legacy [Source] placeholder for a source whose extension is not installed.
 *
 * Lives here, not in `core:domain`, so the domain never implements the extension ABI. The legacy
 * source manager registers one of these in its fleet map (so `getOrStub` can hand back a raw
 * `Source`); every other layer holds the stub as a [ephyra.source.api.StubSourceGateway] or a
 * [ephyra.domain.source.model.StubSourceInfo]. Every operation throws
 * [SourceNotInstalledException], exactly as the old domain `StubSource` did.
 */
class LegacyStubSource(
    override val id: Long,
    override val lang: String,
    override val name: String,
) : Source {

    private val isInvalid: Boolean = name.isBlank() || lang.isBlank()

    override val supportsLatest: Boolean = false

    override suspend fun getPopularManga(page: Int): MangasPage = throw SourceNotInstalledException()

    override suspend fun getLatestUpdates(page: Int): MangasPage = throw SourceNotInstalledException()

    override suspend fun getSearchManga(page: Int, query: String, filters: FilterList): MangasPage =
        throw SourceNotInstalledException()

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = throw SourceNotInstalledException()

    override suspend fun getMangaDetails(manga: SManga): SManga = throw SourceNotInstalledException()

    override suspend fun getChapterList(manga: SManga): List<SChapter> = throw SourceNotInstalledException()

    override suspend fun getPageList(chapter: SChapter): List<Page> = throw SourceNotInstalledException()

    override fun toString(): String =
        if (!isInvalid) "$name (${lang.uppercase()})" else id.toString()

    companion object {
        fun from(source: Source): LegacyStubSource =
            LegacyStubSource(id = source.id, lang = source.lang, name = source.name)
    }
}
