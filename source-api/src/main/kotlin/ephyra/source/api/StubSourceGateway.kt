package ephyra.source.api

import ephyra.domain.content.model.ContentType

/**
 * A native [SourceGateway] for a source that is known but whose extension is not installed.
 *
 * This replaces the legacy `StubSource : Source` placeholder for every layer except the legacy
 * source manager, which must still register a raw `Source` in its fleet map (it uses
 * `LegacyStubSource` from `:source-bridge` for that). The descriptor carries the stub's identity
 * so a caller can still name it; every operation reports [SourceNotInstalledException] as a
 * permanent failure, matching the legacy placeholder's "throw on use" contract.
 */
class StubSourceGateway(
    id: Long,
    lang: String,
    name: String,
) : SourceGateway {
    override val descriptor: SourceDescriptor = SourceDescriptor(
        id = SourceId("legacy:$id"),
        displayName = name.ifBlank { "Source $id" },
        kind = SourceKind.LEGACY_COMPATIBILITY,
        revision = 1L,
        capabilities = emptySet(),
        compatibilityLevel = SourceCompatibilityLevel.LEGACY,
        contentTypes = setOf(ContentType.MANGA),
        legacyId = id,
        language = lang.ifBlank { null },
    )

    override suspend fun search(request: SourceSearchRequest): SourceResult<SourcePage<SourceContentItem>> =
        notInstalled()

    override suspend fun getDetails(reference: ContentReference): SourceResult<SourceContentItem> =
        notInstalled()

    override suspend fun getUnits(reference: ContentReference): SourceResult<SourcePage<SourceContentUnit>> =
        notInstalled()

    override suspend fun getResources(reference: UnitReference): SourceResult<List<SourceResource>> =
        notInstalled()

    private fun <T> notInstalled(): SourceResult<T> =
        SourceResult.PermanentFailure("Source not installed", SourceNotInstalledException())
}
