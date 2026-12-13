package ephyra.feature.manga.presentation.components

/**
 * UI-level source health for the manga detail banner — a domain-free value.
 *
 * The banner takes this, never the domain [ephyra.domain.manga.model.SourceStatus];
 * the screen maps the flattened [MangaUiItem.sourceStatus] int at the call site
 * (the `HistoryUiItem`/`LibraryItem`/`MangaUiItem` precedent).
 */
enum class SourceHealth(val value: Int) {
    HEALTHY(0),
    DEGRADED(1),
    DEAD(2),
    REPLACED(3),
    ;

    companion object {
        fun fromValue(value: Int): SourceHealth = entries.firstOrNull { it.value == value } ?: HEALTHY
    }
}
