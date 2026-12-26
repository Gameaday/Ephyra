package eu.kanade.tachiyomi.source

import eu.kanade.tachiyomi.source.model.SManga

/**
 * A step that moves library entries into the extension's source with [sourceId].
 *
 * @since tachiyomix 1.7
 * @see SourceMigrators
 */
interface SourceMigrator {

    val version: Int

    val sourceId: Long

    val fromSourceIds: Set<Long> get() = emptySet()

    suspend fun migrate(entries: List<Entry>): List<SManga?>

    class Entry(val sourceId: Long, val manga: SManga)
}
