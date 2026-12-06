package ephyra.domain.source.model

/**
 * Source-layer model for search/browse filters.
 *
 * An immutable list of [DomainFilter] nodes. It lives in the domain (beside the source
 * repository contract) and never names the extension ABI; conversion to/from the legacy
 * `FilterList` lives in `:source-bridge`.
 */
data class SourceFilter(
    val filters: List<DomainFilter> = emptyList(),
) : List<DomainFilter> by filters {

    constructor(vararg filters: DomainFilter) : this(if (filters.isNotEmpty()) filters.asList() else emptyList())

    companion object {
        val EMPTY = SourceFilter()
    }
}
