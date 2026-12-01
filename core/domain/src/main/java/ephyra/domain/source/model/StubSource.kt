package ephyra.domain.source.model

import ephyra.domain.source.model.legacy.LegacyFilterList
import ephyra.domain.source.model.legacy.LegacyMangasPage
import ephyra.domain.source.model.legacy.LegacyPage
import ephyra.domain.source.model.legacy.LegacySChapter
import ephyra.domain.source.model.legacy.LegacySManga
import ephyra.domain.source.model.legacy.LegacySMangaUpdate
import ephyra.domain.source.model.legacy.LegacySource

class StubSource(
    override val id: Long,
    override val lang: String,
    override val name: String,
) : LegacySource {

    private val isInvalid: Boolean = name.isBlank() || lang.isBlank()

    override val supportsLatest: Boolean = false

    override fun getFilterList(): LegacyFilterList = LegacyFilterList.EMPTY

    override suspend fun getPopularManga(page: Int): LegacyMangasPage =
        throw SourceNotInstalledException()

    override suspend fun getLatestUpdates(page: Int): LegacyMangasPage =
        throw SourceNotInstalledException()

    override suspend fun getSearchManga(
        page: Int,
        query: String,
        filters: LegacyFilterList,
    ): LegacyMangasPage =
        throw SourceNotInstalledException()

    override suspend fun getMangaUpdate(
        manga: LegacySManga,
        chapters: List<LegacySChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): LegacySMangaUpdate = throw SourceNotInstalledException()

    override suspend fun getMangaDetails(manga: LegacySManga): LegacySManga =
        throw SourceNotInstalledException()

    override suspend fun getChapterList(manga: LegacySManga): List<LegacySChapter> =
        throw SourceNotInstalledException()

    override suspend fun getPageList(chapter: LegacySChapter): List<LegacyPage> =
        throw SourceNotInstalledException()

    override fun toString(): String =
        if (!isInvalid) "$name (${lang.uppercase()})" else id.toString()

    companion object {
        fun from(source: LegacySource): StubSource {
            return StubSource(id = source.id, lang = source.lang, name = source.name)
        }
    }
}

class SourceNotInstalledException : Exception()
