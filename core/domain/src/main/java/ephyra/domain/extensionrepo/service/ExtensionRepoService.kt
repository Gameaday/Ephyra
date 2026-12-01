package ephyra.domain.extensionrepo.service

import ephyra.core.common.util.lang.withIOContext
import ephyra.core.common.util.system.logcat
import ephyra.domain.extensionrepo.model.ExtensionRepo
import ephyra.domain.network.DomainHttpException
import ephyra.domain.network.GET
import ephyra.domain.network.awaitSuccess
import ephyra.domain.network.parseAs
import kotlinx.serialization.json.Json
import logcat.LogPriority

class ExtensionRepoService(
    private val client: okhttp3.OkHttpClient,
    private val json: Json,
) {

    suspend fun fetchRepoDetails(
        repo: String,
    ): ExtensionRepo? {
        return withIOContext {
            try {
                with(json) {
                    client.newCall(GET("$repo/repo.json"))
                        .awaitSuccess()
                        .parseAs<ExtensionRepoMetaDto>()
                        .toExtensionRepo(baseUrl = repo)
                }
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to fetch repo details" }
                null
            }
        }
    }
}
