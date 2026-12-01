package ephyra.domain.source.model.legacy

import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.Source

/**
 * Mappers for Source/SourceGateway boundary types.
 * Actual wrapping is done via LegacySourceAdapter in source-api module.
 */
object LegacySourceMappers {

    fun Source.toDomain(): LegacySource {
        throw UnsupportedOperationException("Use LegacySourceAdapter for wrapping")
    }

    fun LegacySource.toLegacy(): Source {
        throw UnsupportedOperationException("Use LegacySourceAdapter for wrapping")
    }

    fun CatalogueSource.toDomain(): LegacyCatalogueSource {
        throw UnsupportedOperationException("Use LegacySourceAdapter for wrapping")
    }

    fun LegacyCatalogueSource.toLegacy(): CatalogueSource {
        throw UnsupportedOperationException("Use LegacySourceAdapter for wrapping")
    }
}
