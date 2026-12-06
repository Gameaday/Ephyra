package ephyra.domain.source.model

import ephyra.domain.manga.model.Manga

fun Manga.isLocal(): Boolean = source == 0L

fun Source.isLocal(): Boolean = id == 0L
