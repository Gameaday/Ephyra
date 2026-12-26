package eu.kanade.tachiyomi.source.model

import kotlinx.coroutines.runBlocking

/**
 * The result of an update: a manga and its chapters (plus optional related manga), each obtainable
 * on demand.
 *
 * Mirrors upstream `tachiyomix 1.7` (`SMangaUpdate` with `related`), while preserving the legacy
 * 2-arg constructor and hidden blocking accessors (`getManga()` / `getChapters()`) for extensions
 * compiled against earlier ABIs.
 *
 * @see <a href="https://github.com/mihonapp/tachiyomix">tachiyomix</a> for the upstream shape.
 */
@Suppress("Unused")
class SMangaUpdate(
    val manga: suspend () -> SManga,
    val chapters: suspend () -> List<SChapter>,
    val related: (suspend () -> List<SManga>)? = null,
) {
    /** Both parts already fetched (with optional related manga). */
    constructor(
        manga: SManga,
        chapters: List<SChapter>,
        related: List<SManga>? = null,
    ) : this({ manga }, { chapters }, related?.let { list -> suspend { list } })

    /** Details fetched, chapters deferred to their own endpoint (with optional related manga). */
    constructor(
        manga: SManga,
        chapters: suspend () -> List<SChapter>,
        related: (suspend () -> List<SManga>)? = null,
    ) : this({ manga }, chapters, related)

    @Deprecated("Use the constructor with related instead", level = DeprecationLevel.HIDDEN)
    constructor(manga: SManga, chapters: List<SChapter>) : this(manga, chapters, null)

    @Deprecated("Use the suspend API instead", level = DeprecationLevel.HIDDEN)
    @JvmName("getManga")
    fun getMangaLegacy(): SManga = blockingAwait(manga)

    @Deprecated("Use the suspend API instead", level = DeprecationLevel.HIDDEN)
    @JvmName("getChapters")
    fun getChaptersLegacy(): List<SChapter> = blockingAwait(chapters)

    private fun <T> blockingAwait(block: suspend () -> T): T = runBlocking { block() }
}
