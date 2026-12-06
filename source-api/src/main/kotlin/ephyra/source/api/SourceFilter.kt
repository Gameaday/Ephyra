package ephyra.source.api

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

/**
 * Source-layer model for search/browse filters.
 *
 * Wraps the legacy [FilterList] so the domain and feature layers depend on a `source-api` type
 * rather than the extension ABI directly. It lives here, beside [SourceGateway] and
 * [SourceDescriptor], because a filter tree is a source-layer concept; the domain consumes it
 * through [ephyra.domain.source.repository.SourceRepository] without importing
 * `eu.kanade.tachiyomi.source.*` itself.
 */
data class SourceFilter(
    val filters: List<Filter<*>> = emptyList(),
) : List<Filter<*>> by filters {

    constructor(vararg filters: Filter<*>) : this(if (filters.isNotEmpty()) filters.asList() else emptyList())

    companion object {
        val EMPTY = SourceFilter()
    }

    /**
     * Converts to the legacy [FilterList] for interop with paging sources.
     */
    fun toLegacyFilterList(): FilterList = FilterList(filters)
}
