package ephyra.domain.migration.usecases

import ephyra.core.common.util.system.logcat
import ephyra.domain.category.interactor.GetCategories
import ephyra.domain.category.interactor.SetMangaCategories
import ephyra.domain.chapter.interactor.GetChaptersByMangaId
import ephyra.domain.chapter.interactor.SyncChaptersWithSource
import ephyra.domain.chapter.interactor.UpdateChapter
import ephyra.domain.chapter.model.toChapterUpdate
import ephyra.domain.chapter.service.ChapterNumber
import ephyra.domain.download.service.DownloadManager
import ephyra.domain.manga.interactor.UpdateManga
import ephyra.domain.manga.model.Manga
import ephyra.domain.manga.model.MangaUpdate
import ephyra.domain.manga.model.hasCustomCover
import ephyra.domain.manga.model.toLegacySManga
import ephyra.domain.manga.service.CoverCache
import ephyra.domain.migration.models.MigrationFlag
import ephyra.domain.source.service.SourceManager
import ephyra.domain.source.service.SourcePreferences
import ephyra.domain.track.interactor.GetTracks
import ephyra.domain.track.interactor.InsertTrack
import ephyra.domain.track.service.EnhancedTracker
import ephyra.domain.track.service.TrackerManager
import ephyra.source.api.LegacySourceGateway
import ephyra.source.api.SourceGateway
import kotlinx.coroutines.CancellationException
import logcat.LogPriority
import java.time.Instant

class MigrateMangaUseCase(
    private val sourcePreferences: SourcePreferences,
    private val trackerManager: TrackerManager,
    private val sourceManager: SourceManager,
    private val downloadManager: DownloadManager,
    private val updateManga: UpdateManga,
    private val getChaptersByMangaId: GetChaptersByMangaId,
    private val syncChaptersWithSource: SyncChaptersWithSource,
    private val updateChapter: UpdateChapter,
    private val getCategories: GetCategories,
    private val setMangaCategories: SetMangaCategories,
    private val getTracks: GetTracks,
    private val insertTrack: InsertTrack,
    private val coverCache: CoverCache,
) {

    suspend operator fun invoke(current: Manga, target: Manga, replace: Boolean) {
        val targetGateway = sourceManager.get(target.source) ?: sourceManager.getOrStub(target.source)
        val currentGateway = sourceManager.get(current.source) ?: sourceManager.getOrStub(current.source)
        val flags = sourcePreferences.migrationFlags().get()
        val enhancedServices = trackerManager.loggedInTrackers().filterIsInstance<EnhancedTracker>()

        try {
            // ADR-0017: the profile path (JS scrapers and heuristic sources) is deleted, so
            // every reachable source is a CatalogueSource. A target that is not a
            // CatalogueSource is a stub the manager could not resolve: it has no chapter
            // provider, and syncing an empty chapter list would delete the target's existing
            // chapters, so the migration completes without touching them.
            if (targetGateway.descriptor.capabilities.contains(ephyra.source.api.SourceCapability.CATALOG)) {
                try {
                    syncChaptersWithSource.await(targetGateway, target)
                } catch (e: Exception) {
                    logcat(LogPriority.WARN, e) {
                        "Chapter sync failed during migration to '${target.title}'; chapters may be incomplete"
                    }
                }
            }

            // Update chapters read, bookmark and dateFetch
            if (MigrationFlag.CHAPTER in flags) {
                val prevMangaChapters = getChaptersByMangaId.await(current.id)
                val mangaChapters = getChaptersByMangaId.await(target.id)

                val maxChapterRead = prevMangaChapters
                    .filter { it.read }
                    .maxOfOrNull { it.chapterNumber }

                val updatedMangaChapters = mangaChapters.map { mangaChapter ->
                    var updatedChapter = mangaChapter
                    if (updatedChapter.isRecognizedNumber) {
                        val prevChapter = prevMangaChapters
                            .find {
                                it.isRecognizedNumber &&
                                    ChapterNumber.sameChapterNumber(it.chapterNumber, updatedChapter.chapterNumber)
                            }

                        if (prevChapter != null) {
                            updatedChapter = updatedChapter.copy(
                                dateFetch = prevChapter.dateFetch,
                                bookmark = prevChapter.bookmark,
                            )
                        }

                        if (maxChapterRead != null &&
                            ChapterNumber.hasReached(updatedChapter.chapterNumber, maxChapterRead)
                        ) {
                            updatedChapter = updatedChapter.copy(read = true)
                        }
                    }

                    updatedChapter
                }

                val chapterUpdates = updatedMangaChapters.map { it.toChapterUpdate() }
                updateChapter.awaitAll(chapterUpdates)
            }

            // Update categories
            if (MigrationFlag.CATEGORY in flags) {
                val categoryIds = getCategories.await(current.id).map { it.id }
                setMangaCategories.await(target.id, categoryIds)
            }

            // Update track
            getTracks.await(current.id).mapNotNull { track ->
                val updatedTrack = track.copy(mangaId = target.id)

                val legacyCurrentSource = (currentGateway as? LegacySourceGateway)?.delegate
                val legacyTargetSource = (targetGateway as? LegacySourceGateway)?.delegate

                val service = legacyCurrentSource?.let { src ->
                    enhancedServices.firstOrNull { tracker -> tracker.isTrackFrom(updatedTrack, current, src) }
                }

                if (service != null && legacyTargetSource != null) {
                    service.migrateTrack(updatedTrack, target, legacyTargetSource)
                } else {
                    updatedTrack
                }
            }
                .takeIf { it.isNotEmpty() }
                ?.let { insertTrack.awaitAll(it) }

            // Delete downloaded
            if (MigrationFlag.REMOVE_DOWNLOAD in flags && currentGateway != null) {
                downloadManager.deleteManga(current, currentGateway)
            }

            // Update custom cover (recheck if custom cover exists)
            if (MigrationFlag.CUSTOM_COVER in flags && current.hasCustomCover(coverCache)) {
                coverCache.getCustomCoverFile(current)?.inputStream()?.use { input ->
                    coverCache.setCustomCoverToCache(target, input)
                }
                // The cache key is (identity; coverLastModified) with no filesystem probe
                // (audit P2), so the revision must move whenever the bytes move — the
                // invariant every other custom-cover mutation upholds (`editCover`,
                // `deleteCustomCover`). Previously the keyer's per-request `exists()` probe
                // masked the missing bump; without it, a migrated custom cover would keep
                // serving the target's previous cover bytes from memory cache.
                updateManga.awaitUpdateCoverLastModified(target.id)
            }

            val currentMangaUpdate = MangaUpdate(
                id = current.id,
                favorite = false,
                dateAdded = 0,
            )
                .takeIf { replace }
            val targetMangaUpdate = MangaUpdate(
                id = target.id,
                favorite = true,
                chapterFlags = current.chapterFlags,
                viewerFlags = current.viewerFlags,
                dateAdded = if (replace) current.dateAdded else Instant.now().toEpochMilli(),
                notes = if (MigrationFlag.NOTES in flags) current.notes else null,
            )

            updateManga.awaitAll(listOfNotNull(currentMangaUpdate, targetMangaUpdate))
        } catch (e: Throwable) {
            // The contract: migration never throws to the caller. But this catch used to be
            // SILENT — any step failure (chapter sync, categories, tracks, covers, the
            // final favorite/flag writes) made migration quietly do nothing while the
            // progress dialog completed and the screen navigated back. The failure is now
            // outcome data the log shows, so a device report is diagnosable.
            if (e is CancellationException) {
                throw e
            }
            logcat(LogPriority.ERROR, e) {
                "Migration of '" + current.title + "' to '" + target.title +
                    "' failed part-way; library state may be partially migrated"
            }
        }
    }
}
