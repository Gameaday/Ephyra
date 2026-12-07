package ephyra.domain.manga.interactor

import ephyra.domain.manga.model.Manga

/**
 * Cross-source result merger — the search-side application of Smart Merge.
 *
 * Multiple catalogues frequently expose the same series (a Mihon APK extension and an
 * Ephyra JS profile for the same site, or aggregators). [merge] collapses entries that
 * refer to the same work into a single [MergedResult] so users see one row with
 * a "merged from N sources" badge instead of near-duplicate rows.
 *
 * Matching is deliberately conservative:
 *  - exact match on [TitleNormalizer.forEquality] (aggressive normalization), or
 *  - near-identical titles ([TitleNormalizer.isFuzzyMatch], Jaro-Winkler >= [FUZZY_THRESHOLD]).
 *
 * The algorithm is **generic** over the item type ([keyOf] / [sourceOf] supply the two facts
 * it needs), so it is not tied to [Manga] — the R-004 "generalize" step. [MergedSearchResult]
 * is the [Manga] specialization the legacy search path uses.
 *
 * Pure JVM logic: fully unit-testable, no Android or network dependencies.
 */
object SearchResultMerger {

    /** Two titles at or above this Jaro-Winkler similarity are treated as the same work. */
    const val FUZZY_THRESHOLD = 0.97

    /**
     * Merges results from every source into deduplicated entries.
     *
     * Entries matched to more sources sort first (highest confidence), preserving
     * first-seen order otherwise so the UI stays stable between searches.
     *
     * [keyOf] is the normalized-title key (empty means "never fuzzy-merge"); [sourceOf] is the
     * source identity used to keep same-source duplicates distinct.
     */
    fun <T> merge(
        results: List<T>,
        keyOf: (T) -> String,
        sourceOf: (T) -> Long,
    ): List<MergedResult<T>> {
        if (results.size <= 1) {
            return results.map { MergedResult(it, listOf(sourceOf(it)), keyOf(it)) }
        }

        val merged = ArrayList<Builder<T>>(results.size)
        for (item in results) {
            val key = keyOf(item)
            val source = sourceOf(item)
            if (key.isEmpty()) {
                merged.add(Builder(item, mutableListOf(source), key))
                continue
            }
            val existing = merged.firstOrNull { candidate ->
                sourceOf(candidate.item) != source &&
                    (
                        candidate.key == key ||
                            TitleNormalizer.isFuzzyMatch(candidate.key, key, FUZZY_THRESHOLD)
                        )
            }
            if (existing != null) {
                existing.sourceIds.add(source)
            } else {
                merged.add(Builder(item, mutableListOf(source), key))
            }
        }
        return merged.sortedWith(
            compareByDescending<Builder<T>> { it.sourceIds.size }
                .thenBy { builder -> results.indexOfFirst { candidate -> candidate === builder.item } },
        ).map { MergedResult(it.item, it.sourceIds.toList(), it.key) }
    }

    /** Mutable accumulator used only inside [merge]; converted to an immutable [MergedResult]. */
    private class Builder<T>(
        val item: T,
        val sourceIds: MutableList<Long>,
        val key: String,
    )
}

/**
 * A single search row: the representative item plus the IDs of every source whose
 * result was merged into it. `sourceIds.size > 1` enables the "merged" badge in the UI.
 *
 * Immutable: [sourceIds] is a `List`, not a mutable one, so a merged row cannot be
 * mutated after construction (UDF-friendly value type).
 */
data class MergedResult<T>(
    val item: T,
    val sourceIds: List<Long>,
    val normalizedKey: String,
)

/** The [Manga] specialization the legacy search path uses. */
typealias MergedSearchResult = MergedResult<Manga>
