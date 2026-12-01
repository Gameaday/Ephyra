package ephyra.domain.extension.interactor

import ephyra.domain.extension.model.Extension
import ephyra.domain.source.model.legacy.LegacySource
import ephyra.domain.source.service.SourcePreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class GetExtensionSources(
    private val preferences: SourcePreferences,
) {

    fun subscribe(extension: Extension.Installed): Flow<List<ExtensionSourceItem>> {
        val isMultiSource = extension.sources.size > 1
        val isMultiLangSingleSource =
            isMultiSource && extension.sources.map { it.name }.distinct().size == 1

        return preferences.disabledSources().changes().map { disabledSources ->
            val disabledIds = disabledSources.mapNotNullTo(HashSet()) { it.toLongOrNull() }
            fun LegacySource.isEnabled() = id !in disabledIds

            extension.sources
                .map { source ->
                    ExtensionSourceItem(
                        source = source,
                        enabled = source.isEnabled(),
                        labelAsName = isMultiSource && !isMultiLangSingleSource,
                    )
                }
        }
    }
}

data class ExtensionSourceItem(
    val source: LegacySource,
    val enabled: Boolean,
    val labelAsName: Boolean,
)
