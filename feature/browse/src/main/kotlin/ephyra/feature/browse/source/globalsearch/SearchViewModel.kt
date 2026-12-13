package ephyra.feature.browse.source.globalsearch

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ephyra.core.common.di.IoDispatcher
import ephyra.core.common.extension.runExtensionCall
import ephyra.core.common.preference.toggle
import ephyra.domain.extension.service.ExtensionManager
import ephyra.domain.manga.interactor.GetManga
import ephyra.domain.manga.interactor.MergedSearchResult
import ephyra.domain.manga.interactor.NetworkToLocalManga
import ephyra.domain.manga.interactor.SearchResultMerger
import ephyra.domain.manga.interactor.SmartSourceSearchEngine
import ephyra.domain.manga.interactor.TitleNormalizer
import ephyra.domain.manga.interactor.UnifiedSearchEngine
import ephyra.domain.manga.model.Manga
import ephyra.domain.manga.model.toDomainManga
import ephyra.domain.source.service.SourceManager
import ephyra.domain.source.service.SourcePreferences
import ephyra.presentation.core.udf.BaseUdfViewModel
import ephyra.presentation.core.util.system.lang
import ephyra.presentation.core.util.system.legacyId
import ephyra.presentation.core.util.system.name
import ephyra.source.api.LegacySourceGateway
import ephyra.source.api.SourceGateway
import eu.kanade.tachiyomi.source.CatalogueSource
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.mutate
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Upper bound on concurrent per-source network searches during a global-search fan-out. */
private const val MAX_CONCURRENT_SOURCE_SEARCHES = 5

abstract class SearchViewModel(
    initialState: State = State(),
    private val sourcePreferences: SourcePreferences,
    protected val sourceManager: SourceManager,
    private val extensionManager: ExtensionManager,
    protected val networkToLocalManga: NetworkToLocalManga,
    private val getManga: GetManga,
    private val searchCache: GlobalSearchCache,
    protected val unifiedSearchEngine: UnifiedSearchEngine,
    // Injectable so a test can drive this on its own scheduler. `launchIO` is `launch(IO)`, a real
    // thread pool that `Dispatchers.setMain` and `advanceUntilIdle()` cannot reach, so a test could
    // only race it or sleep. Production is unchanged: `@IoDispatcher` binds `Dispatchers.IO`.
    // See `InjectableViewModelDispatcherTest` and `AboutViewModel.updateCheckDispatcher`.
    @IoDispatcher
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : BaseUdfViewModel<SearchViewModel.State, SearchScreenEvent, SearchEffect>(initialState) {

    private var searchJob: Job? = null

    // Live DB snapshots for the current result set, keyed by (source id, url). The UI reads them
    // through state (state-down/events-up); there is no composable accessor to subscribe through.
    private val mangaUpdateJobs = HashMap<Pair<Long, String>, Job>()

    private val enabledLanguages = sourcePreferences.enabledLanguages().getSync()

    private val disabledSourceIds = sourcePreferences.disabledSources().getSync()
        .mapNotNullTo(HashSet()) { it.toLongOrNull() }
    protected val pinnedSourceIds = sourcePreferences.pinnedSources().getSync()
        .mapNotNullTo(HashSet()) { it.toLongOrNull() }

    private var lastQuery: String? = null
    private var lastSourceFilter: SourceFilter? = null

    protected var extensionFilter: String? = null

    open val sortComparator = { map: Map<SourceGateway, SearchItemResult> ->
        val sortKeys = HashMap<Long, String>((map.size / 0.75f + 1).toInt())
        map.keys.forEach { sortKeys[it.legacyId ?: 0L] = "${it.name.lowercase()} (${it.lang})" }
        compareBy<SourceGateway>(
            { (map[it] as? SearchItemResult.Success)?.isEmpty ?: true },
            { (it.legacyId ?: 0L) !in pinnedSourceIds },
            { sortKeys.getValue(it.legacyId ?: 0L) },
        )
    }

    init {
        viewModelScope.launch {
            sourcePreferences.globalSearchFilterState().changes().collectLatest { filterState ->
                updateState { it.copy(onlyShowHasResults = filterState) }
            }
        }
    }

    open fun getEnabledSources(): List<SourceGateway> {
        val filtered: List<SourceGateway> = sourceManager.getCatalogueSources()
            .filter { it.lang in enabledLanguages && (it.legacyId ?: 0L) !in disabledSourceIds }
        val sortKeys = HashMap<Long, String>((filtered.size / 0.75f + 1).toInt())
        filtered.forEach { sortKeys[it.legacyId ?: 0L] = "${it.name.lowercase()} (${it.lang})" }
        return filtered.sortedWith(
            compareBy<SourceGateway>(
                { (it.legacyId ?: 0L) !in pinnedSourceIds },
                { sortKeys.getValue(it.legacyId ?: 0L) },
            ),
        )
    }

    private fun getSelectedSources(): List<SourceGateway> {
        val enabledSources = getEnabledSources()

        val filter = extensionFilter
        if (filter.isNullOrEmpty()) {
            return enabledSources
        }

        val enabledIds = enabledSources.mapTo(HashSet(enabledSources.size)) { it.legacyId ?: 0L }
        val result = mutableListOf<SourceGateway>()
        for (ext in extensionManager.installedExtensionsFlow.value) {
            if (ext.pkgName != filter) continue
            for (source in ext.sources) {
                if (source is CatalogueSource && source.id in enabledIds) {
                    result.add(LegacySourceGateway(source))
                }
            }
        }
        return result
    }

    override fun onEvent(event: SearchScreenEvent) {
        when (event) {
            is SearchScreenEvent.UpdateSearchQuery -> updateSearchQuery(event.query)
            is SearchScreenEvent.SetSourceFilter -> setSourceFilter(event.filter)
            is SearchScreenEvent.ToggleFilterResults -> toggleFilterResults()
            is SearchScreenEvent.Search -> search()
            is SearchScreenEvent.SetMigrateDialog -> setMigrateDialog(event.currentId, event.target)
            is SearchScreenEvent.ClearDialog -> clearDialog()
        }
    }

    protected fun updateSearchQuery(query: String?) {
        updateState { it.copy(searchQuery = query) }
    }

    protected fun setSourceFilter(filter: SourceFilter) {
        updateState { it.copy(sourceFilter = filter) }
        search()
    }

    protected fun toggleFilterResults() {
        viewModelScope.launch { sourcePreferences.globalSearchFilterState().toggle() }
    }

    protected open fun search() {
        val query = state.value.searchQuery
        val sourceFilter = state.value.sourceFilter

        if (query.isNullOrBlank()) return

        val sameQuery = this.lastQuery == query
        if (sameQuery && this.lastSourceFilter == sourceFilter) return

        this.lastQuery = query
        this.lastSourceFilter = sourceFilter

        searchJob?.cancel()

        val sources = getSelectedSources()

        // Serve a previous result set for the same query instantly (back-navigation
        // case); only sources missing from the cached map go back to Loading and are
        // re-fetched.
        val cached = searchCache.get(query)
        val itemsForSources: Map<SourceGateway, SearchItemResult> = if (cached != null) {
            sources.associateWith { source ->
                cached[source] ?: SearchItemResult.Loading
            }
        } else {
            sources.associateWith { SearchItemResult.Loading }
        }

        if (sameQuery) {
            val existingResults = state.value.items
            updateItems(
                sources
                    .associateWith { existingResults[it] ?: itemsForSources[it] ?: SearchItemResult.Loading }
                    .toPersistentMap(),
            )
        } else {
            updateItems(itemsForSources.toPersistentMap())
        }

        val needsNetwork = itemsForSources.values.any { it is SearchItemResult.Loading }
        if (!needsNetwork) return

        searchJob = viewModelScope.launch(ioDispatcher) {
            // Bound the fan-out so a search across many enabled sources does not fire
            // every source's network call at once (anti-block / API-abuse guard). The
            // per-source results still stream in as each completes.
            val semaphore = Semaphore(MAX_CONCURRENT_SOURCE_SEARCHES)
            sources.map { source ->
                async {
                    semaphore.withPermit {
                        if (state.value.items[source] is SearchItemResult.Loading) {
                            try {
                                val titles = searchSource(source, query)

                                if (isActive) {
                                    updateItem(source, SearchItemResult.Success(titles))
                                }
                            } catch (e: Throwable) {
                                if (e is kotlinx.coroutines.CancellationException) throw e
                                if (isActive) {
                                    updateItem(source, SearchItemResult.Error(e))
                                }
                            }
                        }
                    }
                }
            }
                .awaitAll()
        }
    }

    protected open suspend fun searchSource(
        source: SourceGateway,
        query: String,
    ): List<Manga> {
        return unifiedSearchEngine.searchSource(source, query)
    }

    private fun updateItems(items: PersistentMap<SourceGateway, SearchItemResult>) {
        updateState {
            it.copy(
                items = items
                    .toSortedMap(sortComparator(items))
                    .toPersistentMap(),
            )
        }
        reconcileMangaUpdates(items)
    }

    /**
     * Keeps one DB collector per current result manga so stored snapshots (library copies)
     * land in [State.resultMangaUpdates]; collectors for dropped results are cancelled.
     */
    private fun reconcileMangaUpdates(items: PersistentMap<SourceGateway, SearchItemResult>) {
        val wanted = HashSet<Pair<Long, String>>()
        items.values.forEach { result ->
            if (result !is SearchItemResult.Success) return@forEach
            result.result.forEach { manga ->
                val key = manga.source to manga.url
                wanted.add(key)
                if (key !in mangaUpdateJobs) {
                    mangaUpdateJobs[key] = viewModelScope.launch(ioDispatcher) {
                        getManga.subscribe(key.second, key.first).collect { stored ->
                            if (stored != null) {
                                updateState { state ->
                                    state.copy(resultMangaUpdates = state.resultMangaUpdates.put(key, stored))
                                }
                            }
                        }
                    }
                }
            }
        }
        val stale = mangaUpdateJobs.keys.filterNot { it in wanted }
        if (stale.isNotEmpty()) {
            stale.forEach { key -> mangaUpdateJobs.remove(key)?.cancel() }
            updateState { state ->
                state.copy(
                    resultMangaUpdates = state.resultMangaUpdates.mutate { map -> stale.forEach(map::remove) },
                )
            }
        }
    }

    private fun updateItem(source: SourceGateway, result: SearchItemResult) {
        val newItems = state.value.items.mutate {
            it[source] = result
        }
        updateItems(newItems)
        // Keep the cache warm as results stream in so re-entering the screen is instant.
        state.value.searchQuery?.let { query -> searchCache.put(query, newItems) }
    }

    protected fun setMigrateDialog(currentId: Long, target: Manga) {
        viewModelScope.launch(ioDispatcher) {
            val current = getManga.await(currentId) ?: return@launch
            updateState { it.copy(dialog = Dialog.Migrate(target, current)) }
        }
    }

    protected fun clearDialog() {
        updateState { it.copy(dialog = null) }
    }

    @Immutable
    data class State(
        val from: Manga? = null,
        val searchQuery: String? = null,
        // Defaults to All so a fresh search fans out across every enabled source.
        // PinnedOnly is intentionally opt-in only — it is exposed as a filter chip
        // for users who want to limit network fan-out to their pinned sources, but
        // defaulting to it meant users with no pinned sources got an empty result
        // set on every search (and on every suggestion-chip tap).
        val sourceFilter: SourceFilter = SourceFilter.All,
        val onlyShowHasResults: Boolean = false,
        val items: PersistentMap<SourceGateway, SearchItemResult> = persistentMapOf(),
        // Live library snapshots for the result set, keyed by (source id, url).
        val resultMangaUpdates: PersistentMap<Pair<Long, String>, Manga> = persistentMapOf(),
        val dialog: Dialog? = null,
    ) {
        val progress: Int = items.count { it.value !is SearchItemResult.Loading }
        val total: Int = items.size
        val filteredItems = if (!onlyShowHasResults) {
            items
        } else {
            items.filter { (_, result) ->
                result.isVisible(onlyShowHasResults)
            }
        }

        /**
         * Cross-source Smart-Merge view of all successful results: duplicates from
         * different catalogues collapsed into one entry with a source-count badge.
         */
        val mergedResults: List<MergedSearchResult> by lazy {
            SearchResultMerger.merge(
                items.values.filterIsInstance<SearchItemResult.Success>().flatMap { it.result },
                keyOf = { TitleNormalizer.forEquality(it.title) },
                sourceOf = { it.source },
            )
        }
    }

    @Immutable
    sealed interface Dialog {
        @Immutable
        data class Migrate(val target: Manga, val current: Manga) : Dialog
    }
}

/** Identity of a search-result manga's stored snapshot: the library copy it may gain. */
fun mangaUpdateKey(manga: Manga): Pair<Long, String> = manga.source to manga.url

enum class SourceFilter {
    All,
    PinnedOnly,
}

@Immutable
sealed interface SearchItemResult {
    @Immutable
    data object Loading : SearchItemResult

    @Immutable
    data class Error(
        val throwable: Throwable,
    ) : SearchItemResult

    @Immutable
    data class Success(
        val result: List<Manga>,
    ) : SearchItemResult {
        val isEmpty: Boolean
            get() = result.isEmpty()
    }

    fun isVisible(onlyShowHasResults: Boolean): Boolean {
        return !onlyShowHasResults || (this is Success && !this.isEmpty)
    }
}
