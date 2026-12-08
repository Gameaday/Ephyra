package ephyra.domain.manga.model

import ephyra.source.api.SourceContentItem
import ephyra.source.api.SourceId

fun SourceContentItem.toDomainManga(): Manga {
    val sourceId = sourceId.value
    return Manga.create().copy(
        url = url,
        title = title,
        artist = artist,
        author = author,
        description = description,
        genre = genres,
        status = status?.toLongOrNull() ?: 0L,
        thumbnailUrl = thumbnailUrl,
        updateStrategy =
        metadata["updateStrategy"]?.let { UpdateStrategy.valueOf(it) } ?: UpdateStrategy.ONLY_FETCH_ONCE,
        initialized = metadata["initialized"]?.toBoolean() ?: false,
        // `SourceId` is a stable string ("legacy:123" for extension sources), not the
        // legacy numeric space the domain's `source` field still uses. Parsing the raw
        // value as a number gave every gateway result source -1, so global-search hits
        // resolved to a missing source and could not load details/chapters/covers on open.
        source = sourceId.removePrefix("legacy:").toLongOrNull() ?: -1L,
    )
}
