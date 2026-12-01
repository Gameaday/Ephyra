package ephyra.domain.network

/**
 * Domain-owned replacement for [eu.kanade.tachiyomi.network.HttpException].
 * Exception that handles HTTP codes considered not successful by OkHttp.
 * Use it to have a standardized error message in the app across the extensions.
 */
class DomainHttpException(val code: Int) : IllegalStateException("HTTP error $code")
