package ephyra.feature.manga.interactor

import ephyra.core.common.extension.runExtensionCall
import ephyra.core.common.preference.TriState
import ephyra.core.common.util.system.logcat
import ephyra.domain.chapter.interactor.FilterChaptersForDownload
import ephyra.domain.chapter.interactor.SetMangaDefaultChapterFlags
import ephyra.domain.chapter.interactor.SetReadStatus
import ephyra.domain.chapter.interactor.SyncChaptersWithSource
import ephyra.domain.chapter.interactor.UpdateChapter
import ephyra.domain.chapter.model.Chapter
import ephyra.domain.chapter.model.ChapterUpdate
import ephyra.domain.download.service.DownloadManager
import ephyra.domain.library.service.LibraryPreferences
import ephyra.domain.manga.interactor.SetMangaChapterFlags
import ephyra.domain.manga.interactor.UpdateManga
import ephyra.domain.manga.model.Manga
import ephyra.presentation.core.util.system.asLegacySource
import ephyra.presentation.core.util.system.getMangaDetails
import ephyra.presentation.core.util.system.isLocalOrStub
import ephyra.presentation.core.util.system.legacyId
import ephyra.presentation.core.util.system.name
import ephyra.source.api.SourceGateway
import ephyra.source.bridge.toDomainManga
import ephyra.source.bridge.toSChapter
import ephyra.source.bridge.toSManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import logcat.LogPriority
import javax.inject.Inject

class MangaChapterInteractor @Inject constructor(
    private val setMangaChapterFlags: SetMangaChapterFlags,
    private val setMangaDefaultChapterFlags: SetMangaDefaultChapterFlags,
    private val setReadStatus: SetReadStatus,
    private val updateChapter: UpdateChapter,
    private val updateManga: UpdateManga,
    private val libraryPreferences: LibraryPreferences,
    private val filterChaptersForDownload: FilterChaptersForDownload,
    private val syncChaptersWithSource: SyncChaptersWithSource,
    private val downloadManager: DownloadManager,
) {
    suspend fun setUnreadFilter(manga: Manga, state: TriState) {
        val flag = when (state) {
            TriState.DISABLED -> Manga.SHOW_ALL
            TriState.ENABLED_IS -> Manga.CHAPTER_SHOW_UNREAD
            TriState.ENABLED_NOT -> Manga.CHAPTER_SHOW_READ
        }
        setMangaChapterFlags.awaitSetUnreadFilter(manga, flag)
    }

    suspend fun setDownloadedFilter(manga: Manga, state: TriState) {
        val flag = when (state) {
            TriState.DISABLED -> Manga.SHOW_ALL
            TriState.ENABLED_IS -> Manga.CHAPTER_SHOW_DOWNLOADED
            TriState.ENABLED_NOT -> Manga.CHAPTER_SHOW_NOT_DOWNLOADED
        }
        setMangaChapterFlags.awaitSetDownloadedFilter(manga, flag)
    }

    suspend fun setBookmarkedFilter(manga: Manga, state: TriState) {
        val flag = when (state) {
            TriState.DISABLED -> Manga.SHOW_ALL
            TriState.ENABLED_IS -> Manga.CHAPTER_SHOW_BOOKMARKED
            TriState.ENABLED_NOT -> Manga.CHAPTER_SHOW_NOT_BOOKMARKED
        }
        setMangaChapterFlags.awaitSetBookmarkFilter(manga, flag)
    }

    suspend fun setDisplayMode(manga: Manga, mode: Long) {
        setMangaChapterFlags.awaitSetDisplayMode(manga, mode)
    }

    suspend fun setSorting(manga: Manga, sort: Long) {
        setMangaChapterFlags.awaitSetSortingModeOrFlipOrder(manga, sort)
    }

    suspend fun bookmarkChapters(chapters: List<Chapter>, bookmarked: Boolean) {
        chapters
            .filterNot { it.bookmark == bookmarked }
            .map { ChapterUpdate(id = it.id, bookmark = bookmarked) }
            .let { updateChapter.awaitAll(it) }
    }

    suspend fun markChaptersRead(chapters: List<Chapter>, read: Boolean) {
        setReadStatus.await(
            read = read,
            chapters = chapters.toTypedArray(),
        )
    }

    fun deleteChapters(chapters: List<Chapter>, manga: Manga, source: SourceGateway) {
        downloadManager.deleteChapters(chapters, manga, source)
    }

    fun downloadChapters(chapters: List<Chapter>, manga: Manga) {
        downloadManager.downloadChapters(manga, chapters)
    }

    suspend fun filterChaptersForDownload(manga: Manga, chapters: List<Chapter>): List<Chapter> {
        return filterChaptersForDownload.await(manga, chapters)
    }

    suspend fun syncChaptersWithSource(
        chapters: List<Chapter>,
        manga: Manga,
        source: SourceGateway,
        manualFetch: Boolean,
    ): List<Chapter> {
        val sManga = manga.toSManga()
        val sChapters = chapters.map { it.toSChapter() }
        val update = runCatching {
            // Use the legacy source for the extension call. Fetch details only: the chapter
            // list is fetched once by syncChaptersWithSource.await below (via getUnits), so
            // also requesting chapters here would hit the source twice for the same list.
            val legacySource = source.asLegacySource()
                ?: throw IllegalStateException("Cannot sync chapters with non-legacy source")
            runExtensionCall(sourceName = legacySource.name) {
                legacySource.getMangaUpdate(
                    manga = sManga,
                    chapters = sChapters,
                    fetchDetails = true,
                    fetchChapters = false,
                )
            }
        }.onSuccess { updateResult ->
            runCatching {
                val domainManga = updateResult.manga().toDomainManga(source.legacyId ?: 0L)
                updateManga.awaitUpdateFromSource(manga, domainManga, manualFetch = manualFetch)
            }.onFailure { e ->
                logcat(LogPriority.WARN, e) {
                    "Failed to update manga details from source '${source.name}'"
                }
            }
        }.getOrElse { e ->
            logcat(LogPriority.ERROR, e) { "Failed to fetch chapter update from source '${source.name}'" }
            if (manualFetch) throw e
            // Background refresh: fall back to the currently known local chapters so an
            // offline/broken source never wipes the chapter list.
            SMangaUpdate(sManga, sChapters)
        }
        return syncChaptersWithSource.await(
            source,
            manga,
            manualFetch,
            Pair(0, 0),
        )
    }

    suspend fun setCurrentSettingsAsDefault(manga: Manga, applyToExisting: Boolean) {
        libraryPreferences.setChapterSettingsDefault(manga)
        if (applyToExisting) {
            setMangaDefaultChapterFlags.awaitAll()
        }
    }

    suspend fun resetToDefaultSettings(manga: Manga) {
        setMangaDefaultChapterFlags.await(manga)
    }
}
