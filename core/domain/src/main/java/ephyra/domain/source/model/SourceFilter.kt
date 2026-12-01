package ephyra.domain.source.model

import ephyra.domain.source.model.legacy.LegacyFilter
import ephyra.domain.source.model.legacy.LegacyFilterList

/**
 * Domain model for source search/browse filters.
 * Wraps the legacy [LegacyFilterList] to avoid leaking legacy types into the domain layer.
 */
data class SourceFilter(
    val filters: List<LegacyFilter<*>> = emptyList(),
) : List<LegacyFilter<*>> by filters {

    constructor(vararg filters: LegacyFilter<*>) : this(if (filters.isNotEmpty()) filters.asList() else emptyList())

    companion object {
        val EMPTY = SourceFilter()
    }

    /**
     * Converts to the legacy [LegacyFilterList] for interop with paging sources.
     */
    fun toLegacyFilterList(): LegacyFilterList = LegacyFilterList(filters)

    /**
     * Creates a [SourceFilter] from a legacy [LegacyFilterList].
     */
    fun fromLegacyFilterList(filterList: LegacyFilterList): SourceFilter = SourceFilter(filterList.list)
}
