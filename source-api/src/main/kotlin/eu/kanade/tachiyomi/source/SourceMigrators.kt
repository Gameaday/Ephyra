package eu.kanade.tachiyomi.source

/**
 * The [SourceMigrator]s of an extension, named by its `tachiyomix.migratorClass` metadata.
 *
 * @since tachiyomix 1.7
 */
@Suppress("Unused")
interface SourceMigrators {
    operator fun invoke(): List<SourceMigrator>
}
