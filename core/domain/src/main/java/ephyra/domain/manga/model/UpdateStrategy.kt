package ephyra.domain.manga.model

import ephyra.domain.source.model.legacy.LegacyUpdateStrategy

/**
 * Whether a library entry is fetched on every library update.
 *
 * Owned by the domain rather than the extension ABI so `Manga` does not depend on
 * `source-api`. Declaration order matches `eu.kanade.tachiyomi.source.model.UpdateStrategy`
 * exactly, because Room persists it as an ordinal and backups carry it by name.
 */
enum class UpdateStrategy {
    ALWAYS_UPDATE,
    ONLY_FETCH_ONCE,
}

/** The ABI value for [this], for handing a manga back to a source. */
internal fun UpdateStrategy.toSourceModel(): LegacyUpdateStrategy =
    when (this) {
        UpdateStrategy.ALWAYS_UPDATE -> LegacyUpdateStrategy.ALWAYS_UPDATE
        UpdateStrategy.ONLY_FETCH_ONCE -> LegacyUpdateStrategy.ONLY_FETCH_ONCE
    }

/** The domain value for [this], as read from a source. */
internal fun LegacyUpdateStrategy.toDomainModel(): UpdateStrategy =
    when (this) {
        LegacyUpdateStrategy.ALWAYS_UPDATE -> UpdateStrategy.ALWAYS_UPDATE
        LegacyUpdateStrategy.ONLY_FETCH_ONCE -> UpdateStrategy.ONLY_FETCH_ONCE
    }
