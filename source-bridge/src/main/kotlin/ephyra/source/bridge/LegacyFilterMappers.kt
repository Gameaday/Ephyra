package ephyra.source.bridge

import ephyra.domain.source.model.DomainFilter
import ephyra.domain.source.model.SourceFilter
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

/**
 * Boundary conversions between the domain [SourceFilter]/[DomainFilter] tree and the legacy
 * extension ABI's [FilterList]/[Filter]. They live here, not in `core:domain`, so the domain
 * filter model never imports the extension ABI.
 */

fun FilterList.toSourceFilter(): SourceFilter =
    SourceFilter(list.map { it.toDomainFilter() })

fun SourceFilter.toLegacyFilterList(): FilterList =
    FilterList(filters.map { it.toLegacyFilter() })

private fun Filter<*>.toDomainFilter(): DomainFilter = when (this) {
    is Filter.Header -> DomainFilter.Header(name)
    is Filter.Separator -> DomainFilter.Separator(name)
    is Filter.Select<*> -> DomainFilter.Select(name, values.map { it?.toString() ?: "" }, state)
    is Filter.Text -> DomainFilter.Text(name, state)
    is Filter.CheckBox -> DomainFilter.CheckBox(name, state)
    is Filter.TriState -> DomainFilter.TriState(name, state)
    is Filter.Sort -> DomainFilter.Sort(
        name = name,
        options = values.toList(),
        state = state?.let { DomainFilter.Sort.Selection(it.index, it.ascending) },
    )
    is Filter.Group<*> -> DomainFilter.Group(
        name = name,
        filters = state.filterIsInstance<Filter<*>>().map { it.toDomainFilter() },
    )
}

private fun DomainFilter.toLegacyFilter(): Filter<*> = when (this) {
    is DomainFilter.Header -> Filter.Header(name)
    is DomainFilter.Separator -> Filter.Separator(name)
    is DomainFilter.Select -> object : Filter.Select<String>(name, options.toTypedArray(), state) {}
    is DomainFilter.Text -> object : Filter.Text(name, state) {}
    is DomainFilter.CheckBox -> object : Filter.CheckBox(name, state) {}
    is DomainFilter.TriState -> object : Filter.TriState(name, state) {}
    is DomainFilter.Sort -> object : Filter.Sort(
        name,
        options.toTypedArray(),
        state?.let { Filter.Sort.Selection(it.index, it.ascending) },
    ) {}
    is DomainFilter.Group -> object : Filter.Group<Filter<*>>(name, filters.map { it.toLegacyFilter() }) {}
}
