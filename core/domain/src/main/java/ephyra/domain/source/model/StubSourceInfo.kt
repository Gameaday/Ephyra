package ephyra.domain.source.model

/**
 * The domain's view of a source that is known (from an installed extension's catalogue or the
 * database) but whose extension is not currently installed.
 *
 * A plain data model: the legacy `Source` placeholder (`LegacyStubSource`) and the native
 * `StubSourceGateway` live in the bridge and `source-api` layers, so the domain never implements
 * or names the extension ABI.
 */
data class StubSourceInfo(
    val id: Long,
    val lang: String,
    val name: String,
)
