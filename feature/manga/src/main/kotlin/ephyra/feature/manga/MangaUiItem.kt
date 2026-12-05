package ephyra.feature.manga

import ephyra.core.common.preference.TriState
import ephyra.domain.manga.model.Manga
import ephyra.domain.manga.model.MangaCover
import ephyra.source.local.LocalSource
import java.time.Instant

/**
 * What a manga screen renders — a domain-free value snapshot.
 *
 * The screen, header, and dialogs take this, never a [Manga]: every field is a
 * value, and the only domain-resident field is [cover], the image request key
 * (the `HistoryUiItem`/`LibraryItem` precedent). [MangaViewModel] maps domain
 * to this at the state boundary.
 */
data class MangaUiItem(
    val id: Long,
    val title: String,
    val author: String?,
    val artist: String?,
    val description: String?,
    val genre: List<String>?,
    val status: Long,
    val thumbnailUrl: String?,
    val favorite: Boolean,
    val canonicalId: String?,
    val coverLastModified: Long,
    val sourceStatus: Int,
    val source: Long,
    val fetchInterval: Int,
    val dateAdded: Long,
    val lastUpdate: Long,
    val initialized: Boolean,
    val lockedFields: Long,
    val notes: String,
    val deadSince: Long?,
    val unreadFilter: TriState,
    val bookmarkedFilter: TriState,
    val sorting: Long,
    val downloadedFilterRaw: Long,
    val expectedNextUpdate: Instant?,
    val displayMode: Long,
) {
    /** The real local-source check (`source == 0L`), not the badge flag. */
    val isLocal: Boolean get() = source == LocalSource.ID

    /** The cover request in the shape `MangaCoverKeyer` keys on. */
    val cover: MangaCover
        get() = MangaCover(
            mangaId = id,
            sourceId = source,
            isMangaFavorite = favorite,
            url = thumbnailUrl,
            lastModified = coverLastModified,
        )
}

/** Maps a domain [Manga] to the UI snapshot. Pure; no Android, no services. */
fun Manga.toUiItem(): MangaUiItem = MangaUiItem(
    id = id,
    title = title,
    author = author,
    artist = artist,
    description = description,
    genre = genre,
    status = status,
    thumbnailUrl = thumbnailUrl,
    favorite = favorite,
    canonicalId = canonicalId,
    coverLastModified = coverLastModified,
    sourceStatus = sourceStatus,
    source = source,
    fetchInterval = fetchInterval,
    dateAdded = dateAdded,
    lastUpdate = lastUpdate,
    initialized = initialized,
    lockedFields = lockedFields,
    notes = notes,
    deadSince = deadSince,
    unreadFilter = unreadFilter,
    bookmarkedFilter = bookmarkedFilter,
    sorting = sorting,
    downloadedFilterRaw = downloadedFilterRaw,
    expectedNextUpdate = expectedNextUpdate,
    displayMode = displayMode,
)
