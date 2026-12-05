package ephyra.source.bridge

import ephyra.domain.manga.model.Manga
import ephyra.domain.manga.model.UpdateStrategy
import eu.kanade.tachiyomi.source.model.SManga

/**
 * Boundary conversions between the domain [Manga] and the legacy extension ABI's [SManga].
 *
 * They live here, not in `core:domain`, so the domain model does not import the extension ABI.
 * This module depends on both sides and nothing the domain depends on depends on it, so the
 * module graph stays acyclic.
 */
fun Manga.toSManga(): SManga = SManga.create().also {
    it.url = url
    it.title = title
    it.artist = artist
    it.author = author
    it.description = description
    it.genre = genre.orEmpty().joinToString()
    it.status = status.toInt()
    it.thumbnail_url = thumbnailUrl
    it.initialized = initialized
    it.update_strategy = updateStrategy.toSourceModel()
}

fun Manga.copyFrom(other: SManga): Manga {
    val author = other.author ?: author
    val artist = other.artist ?: artist
    val description = other.description ?: description
    val genres = if (other.genre != null) {
        other.effectiveGenres()
    } else {
        genre
    }
    val thumbnailUrl = other.thumbnail_url ?: thumbnailUrl
    return this.copy(
        author = author,
        artist = artist,
        description = description,
        genre = genres,
        thumbnailUrl = thumbnailUrl,
        status = other.status.toLong(),
        updateStrategy = other.update_strategy.toDomainModel(),
        initialized = other.initialized && initialized,
    )
}

/** Bridge for the legacy search path that still returns [SManga]. */
fun SManga.toDomainManga(sourceId: Long): Manga {
    return Manga.create().copy(
        url = url,
        title = title,
        artist = artist,
        author = author,
        description = description,
        genre = effectiveGenres(),
        status = status.toLong(),
        thumbnailUrl = thumbnail_url,
        updateStrategy = update_strategy.toDomainModel(),
        initialized = initialized,
        source = sourceId,
    )
}

internal fun UpdateStrategy.toSourceModel(): eu.kanade.tachiyomi.source.model.UpdateStrategy =
    when (this) {
        UpdateStrategy.ALWAYS_UPDATE -> eu.kanade.tachiyomi.source.model.UpdateStrategy.ALWAYS_UPDATE
        UpdateStrategy.ONLY_FETCH_ONCE -> eu.kanade.tachiyomi.source.model.UpdateStrategy.ONLY_FETCH_ONCE
    }

internal fun eu.kanade.tachiyomi.source.model.UpdateStrategy.toDomainModel(): UpdateStrategy =
    when (this) {
        eu.kanade.tachiyomi.source.model.UpdateStrategy.ALWAYS_UPDATE -> UpdateStrategy.ALWAYS_UPDATE
        eu.kanade.tachiyomi.source.model.UpdateStrategy.ONLY_FETCH_ONCE -> UpdateStrategy.ONLY_FETCH_ONCE
    }
