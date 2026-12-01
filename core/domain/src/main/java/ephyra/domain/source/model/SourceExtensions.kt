package ephyra.domain.source.model

import ephyra.domain.manga.model.Manga
import ephyra.domain.source.model.legacy.LegacySource

fun Manga.isLocal(): Boolean = source == 0L

fun LegacySource.isLocal(): Boolean = id == 0L

fun LegacySource.isLocalOrStub(): Boolean = isLocal() || this is StubSource

fun Source.isLocal(): Boolean = id == 0L
