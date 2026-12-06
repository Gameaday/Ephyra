package ephyra.domain.source.repository

import ephyra.domain.source.model.StubSourceInfo
import kotlinx.coroutines.flow.Flow

interface StubSourceRepository {
    fun subscribeAll(): Flow<List<StubSourceInfo>>

    suspend fun getStubSource(id: Long): StubSourceInfo?

    suspend fun upsertStubSource(id: Long, lang: String, name: String)
}
