package ephyra.feature.library

import ephyra.domain.content.model.ContentType
import ephyra.domain.manga.model.MangaCover
import ephyra.source.local.LocalSource

/**
 * What a library row renders — a domain-free value snapshot.
 *
 * The grids and list take this, never a domain model: every field is already in
 * display form, and the ViewModel's filter/sort pipeline reads the same values.
 * The only domain-resident field is [cover], the image request key (the
 * `HistoryUiItem` precedent).
 */
data class LibraryItem(
    val id: Long,
    val title: String,
    val subtitle: String?,
    val coverUrl: String?,
    val isFavorite: Boolean,
    val genres: List<String>?,
    val canonicalId: String?,
    val coverLastModified: Long,
    val sourceStatus: Int,
    val source: Long,
    val author: String?,
    val artist: String?,
    val description: String?,
    val status: Long,
    val fetchInterval: Int,
    val contentType: ContentType,
    val categories: List<Long>,
    val lastRead: Long,
    val lastUpdate: Long,
    val totalChapters: Long,
    val latestUpload: Long,
    val chapterFetchedAt: Long,
    val dateAdded: Long,
    val hasStarted: Boolean,
    val hasBookmarks: Boolean,
    val downloadCount: Long = -1,
    val unreadCount: Long = -1,
    val isLocal: Boolean = false,
    val sourceLanguage: String = "",
    val sourceId: Long = 0L,
    val sourceName: String = "",
) {
    /**
     * The cover request for this entry, in the shape `MangaCoverKeyer` keys on.
     *
     * Built here because the list, compact grid and comfortable grid all built the identical
     * five-argument block inline, and a field dropped from one copy would silently change only
     * that layout's cache key.
     */
    val cover: MangaCover
        get() = MangaCover(
            mangaId = id,
            sourceId = source,
            isMangaFavorite = isFavorite,
            url = coverUrl,
            lastModified = coverLastModified,
        )

    /**
     * Checks if a query matches the manga
     *
     * @param constraint the query to check.
     * @return true if the manga matches.
     */
    fun matches(constraint: String): Boolean {
        if (constraint.startsWith("id:", true)) {
            return id == constraint.substringAfter("id:").toLongOrNull()
        } else if (constraint.startsWith("src:", true)) {
            val querySource = constraint.substringAfter("src:")
            return if (querySource.equals(LOCAL_SOURCE_ID_ALIAS, ignoreCase = true)) {
                sourceId == LocalSource.ID
            } else {
                sourceId == querySource.toLongOrNull()
            }
        }
        return title.contains(constraint, true) ||
            (author?.contains(constraint, true) ?: false) ||
            (artist?.contains(constraint, true) ?: false) ||
            (description?.contains(constraint, true) ?: false) ||
            constraint.split(",").map { it.trim() }.all { subconstraint ->
                checkNegatableConstraint(subconstraint) {
                    sourceName.contains(it, true) ||
                        (genres?.any { genre -> genre.equals(it, true) } ?: false)
                }
            }
    }

    /**
     * Checks a predicate on a negatable constraint. If the constraint starts with a minus character,
     * the minus is stripped and the result of the predicate is inverted.
     *
     * @param constraint the argument to the predicate. Inverts the predicate if it starts with '-'.
     * @param predicate the check to be run against the constraint.
     * @return !predicate(x) if constraint = "-x", otherwise predicate(constraint)
     */
    private fun checkNegatableConstraint(
        constraint: String,
        predicate: (String) -> Boolean,
    ): Boolean {
        return if (constraint.startsWith("-")) {
            !predicate(constraint.substringAfter("-").trimStart())
        } else {
            predicate(constraint)
        }
    }

    companion object {
        private const val LOCAL_SOURCE_ID_ALIAS = "local"
    }
}
