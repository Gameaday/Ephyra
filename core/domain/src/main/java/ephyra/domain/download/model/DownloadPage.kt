package ephyra.domain.download.model

import ephyra.core.common.util.network.ImageUrlPolicy

/**
 * Immutable snapshot of one page in a download.
 *
 * Replaces the mutable extension-ABI `Page` in the domain download path: the page's
 * address and load state are values, and progress is derived from the list rather than
 * mutated on a shared DTO (ROADMAP.md, "Architecture quarantine").
 */
data class DownloadPage(
    val index: Int,
    val url: String,
    val imageUrl: String? = null,
    val status: Status = Status.Queued,
    val progress: Int = 0,
    /** The downloaded file's URI as a string; parsed by the reader at the Android edge. */
    val uri: String? = null,
) {
    val isReady: Boolean get() = status == Status.Ready

    enum class Status { Queued, Loading, Downloading, Ready, Failed }
}

/**
 * A stored page list must be refetched when any page address can no longer be resolved
 * against the source's base URL. A populated `imageUrl` is judged on its own merits; an
 * empty one falls back to `url` (the MangaDex relative-path case, `DEF-027`).
 */
fun List<DownloadPage>.needsFreshPageList(baseUrl: String?): Boolean =
    any { page ->
        val populated = page.imageUrl
        val candidate = if (!populated.isNullOrEmpty()) populated else page.url
        !ImageUrlPolicy.isUsable(ImageUrlPolicy.resolve(candidate, baseUrl))
    }
