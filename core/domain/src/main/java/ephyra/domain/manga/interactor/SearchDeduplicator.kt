package ephyra.domain.manga.interactor

import ephyra.source.api.SourceContentItem

/**
 * Pure URL de-duplication for source search results.
 *
 * A single catalogue can return the same work twice (a re-listing, a mirror entry);
 * keeping both produces duplicate rows. This keeps the **first** occurrence of each
 * URL and drops the rest, preserving order.
 *
 * Extracted from [UnifiedSearchEngine.searchSource] so the rule is named and testable
 * on the JVM (R-004: move dedup into pure domain). It is deliberately URL-only — title
 * fuzzy matching is a separate, cross-source concern owned by [SearchResultMerger].
 */
fun dedupeByUrl(items: List<SourceContentItem>): List<SourceContentItem> {
    if (items.size <= 1) return items
    val seen = HashSet<String>(items.size)
    return items.filter { seen.add(it.url) }
}
