package ephyra.source.api

/**
 * Signals that a source's backing extension is not installed.
 *
 * Thrown by the legacy `StubSource` placeholder and reported by [StubSourceGateway] as a
 * permanent failure. Lives in `source-api` so both the gateway and the callers that format the
 * error (the library updater, the exception formatter) can name it without the domain or the
 * presentation layer importing the extension ABI.
 */
class SourceNotInstalledException : Exception()
