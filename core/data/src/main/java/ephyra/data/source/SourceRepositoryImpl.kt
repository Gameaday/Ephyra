package ephyra.data.source

import androidx.paging.PagingSource
import androidx.paging.PagingState
import ephyra.data.room.daos.MangaDao
import ephyra.domain.manga.interactor.NetworkToLocalManga
import ephyra.domain.manga.model.Manga
import ephyra.domain.source.model.SourceFilter
import ephyra.domain.source.model.SourceWithCount
import ephyra.domain.source.repository.SourcePagingSource
import ephyra.domain.source.repository.SourceRepository
import ephyra.domain.source.service.SourceManager
import ephyra.source.api.LegacySourceGateway
import ephyra.source.api.SourceGateway
import ephyra.source.api.SourceKind
import ephyra.source.bridge.LegacyStubSource
import ephyra.source.bridge.toLegacyFilterList
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import ephyra.domain.source.model.Source as DomainSource

class SourceRepositoryImpl @Inject constructor(
    private val sourceManager: SourceManager,
    private val mangaDao: MangaDao,
    private val networkToLocalManga: NetworkToLocalManga,
) : SourceRepository {

    override fun getSources(): Flow<List<DomainSource>> {
        return sourceManager.catalogueSourceFlow.map { sources ->
            sources.map(::mapGatewayToDomainSource)
        }
    }

    override fun getOnlineSources(): Flow<List<DomainSource>> {
        return sourceManager.catalogueSourceFlow.map { sources ->
            sources
                // Every shipped source is a LEGACY_COMPATIBILITY gateway, so filtering on the
                // NATIVE kind alone returned nothing. A legacy gateway wrapping an online
                // delegate is an online source; the kind filter stays for native ones.
                .filter {
                    it.descriptor.kind == SourceKind.NATIVE ||
                        (it is LegacySourceGateway && it.delegate is HttpSource)
                }
                .map(::mapGatewayToDomainSource)
        }
    }

    override fun getSourcesWithFavoriteCount(): Flow<List<Pair<DomainSource, Long>>> {
        return combine(
            mangaDao.getSourceIdWithFavoriteCount(),
            sourceManager.catalogueSourceFlow,
        ) { sourceIdWithFavoriteCount, _ -> sourceIdWithFavoriteCount }
            .map { list ->
                list.map { (sourceId, count) ->
                    mapGatewayToDomainSource(sourceManager.getOrStub(sourceId)) to count
                }
            }
    }

    override fun getSourcesWithNonLibraryManga(): Flow<List<SourceWithCount>> {
        return mangaDao.getSourceIdsWithNonLibraryManga().map { list ->
            list.map { (sourceId, count) ->
                SourceWithCount(mapGatewayToDomainSource(sourceManager.getOrStub(sourceId)), count)
            }
        }
    }

    override fun search(
        sourceId: Long,
        query: String,
        filter: SourceFilter,
    ): SourcePagingSource {
        val gateway = sourceManager.get(sourceId) ?: return SourceSearchPagingSourceStub() as SourcePagingSource
        val legacySource = (gateway as? LegacySourceGateway)?.delegate
            ?: throw IllegalStateException("Expected LegacySourceGateway for search")
        val catalogueSource = legacySource as? CatalogueSource
            ?: throw IllegalStateException("Expected CatalogueSource for search")
        return SourceSearchPagingSource(catalogueSource, query, filter.toLegacyFilterList(), networkToLocalManga)
    }

    /**
     * The popular listing, through [LegacySourceGateway] rather than a downcast to
     * [CatalogueSource].
     *
     * The first of the three sibling methods here to stop depending on the legacy vocabulary. The
     * gateway is still *constructed* from a legacy source -- extensions are -- but nothing past this
     * line speaks `MangasPage` or `SManga`, so when the extension API goes, this method does not
     * change. Search and latest are the same shape and the same change.
     */
    override fun getPopular(sourceId: Long): SourcePagingSource {
        val gateway = sourceManager.get(sourceId) ?: return SourcePopularPagingSourceStub() as SourcePagingSource
        return SourcePopularPagingSource(
            gateway = gateway,
            sourceId = sourceId,
            networkToLocalManga = networkToLocalManga,
        )
    }

    override fun getLatest(sourceId: Long): SourcePagingSource {
        val gateway = sourceManager.get(sourceId) ?: return SourceLatestPagingSourceStub() as SourcePagingSource
        val legacySource = (gateway as? LegacySourceGateway)?.delegate
            ?: throw IllegalStateException("Expected LegacySourceGateway for latest")
        val catalogueSource = legacySource as? CatalogueSource
            ?: throw IllegalStateException("Expected CatalogueSource for latest")
        return SourceLatestPagingSource(catalogueSource, networkToLocalManga)
    }

    private fun mapGatewayToDomainSource(gateway: SourceGateway): DomainSource {
        // The descriptor id is the stable string identity ("legacy:123"), not the legacy numeric
        // space the domain model and every preference still key on: parsing it as a number gave
        // every source id -1, and the gateway *kind* name stood in for the language, so every
        // source claimed the same fake language that no enabled-language set contains — which is
        // what emptied the language-filtered Sources tab. Legacy identity and language live on
        // the delegate until the data cutover, exactly as the presentation-core adapters read
        // them (`legacyId`, `lang`).
        val legacy = gateway as? LegacySourceGateway
        return DomainSource(
            id = legacy?.delegate?.id
                ?: gateway.descriptor.id.value.toLongOrNull()
                ?: -1L,
            lang = legacy?.delegate?.lang ?: "",
            name = gateway.descriptor.displayName,
            supportsLatest = gateway.descriptor.capabilities.contains(
                ephyra.source.api.SourceCapability.LATEST,
            ),
            isStub = legacy?.delegate is LegacyStubSource,
        )
    }
}

// Stub paging sources for when source is not available
private class SourceSearchPagingSourceStub : PagingSource<Long, Manga>() {
    override suspend fun load(params: PagingSource.LoadParams<Long>): PagingSource.LoadResult<Long, Manga> {
        return PagingSource.LoadResult.Error(IllegalStateException("Source not available"))
    }
    override fun getRefreshKey(state: PagingState<Long, Manga>): Long? = null
}

private class SourcePopularPagingSourceStub : PagingSource<Long, Manga>() {
    override suspend fun load(params: PagingSource.LoadParams<Long>): PagingSource.LoadResult<Long, Manga> {
        return PagingSource.LoadResult.Error(IllegalStateException("Source not available"))
    }
    override fun getRefreshKey(state: PagingState<Long, Manga>): Long? = null
}

private class SourceLatestPagingSourceStub : PagingSource<Long, Manga>() {
    override suspend fun load(params: PagingSource.LoadParams<Long>): PagingSource.LoadResult<Long, Manga> {
        return PagingSource.LoadResult.Error(IllegalStateException("Source not available"))
    }
    override fun getRefreshKey(state: PagingState<Long, Manga>): Long? = null
}
