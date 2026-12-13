package ephyra.feature.browse.source.globalsearch

import ephyra.domain.manga.model.Manga

/**
 * All user intents for screens backed by [SearchViewModel].
 * [SearchViewModel.onEvent] is the sole external mutation entry-point.
 *
 * Value-returning accessors remain public:
 *   • `getEnabledSources()` — override-able list accessor
 * Stored-result snapshots live in `State.resultMangaUpdates` — state-down, no composable accessors.
 */
sealed interface SearchScreenEvent {
    data class UpdateSearchQuery(val query: String?) : SearchScreenEvent
    data class SetSourceFilter(val filter: SourceFilter) : SearchScreenEvent
    data object ToggleFilterResults : SearchScreenEvent
    data object Search : SearchScreenEvent
    data class SetMigrateDialog(val currentId: Long, val target: Manga) : SearchScreenEvent
    data object ClearDialog : SearchScreenEvent
}
