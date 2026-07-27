package ir.sectstream.core.common

/**
 * Structured result and error model.
 *
 * Non-negotiable rule 9: "Never collapse exceptions into a raw empty list. Model Loading,
 * Content, Empty, Offline/Stale, and Error with Retry as distinct states."
 *
 * Every failure therefore carries a *category*, so the UI can offer the right recovery action
 * and so diagnostics remain meaningful without leaking secrets.
 */
public sealed interface SourceResult<out T> {
    public data class Success<T>(val data: T, val meta: ResponseMeta = ResponseMeta.EMPTY) : SourceResult<T>
    public data class Failure(val error: SourceError) : SourceResult<Nothing>

    public val isSuccess: Boolean get() = this is Success

    public fun getOrNull(): T? = (this as? Success)?.data

    public inline fun <R> map(transform: (T) -> R): SourceResult<R> = when (this) {
        is Success -> Success(transform(data), meta)
        is Failure -> this
    }

    public inline fun onSuccess(action: (T) -> Unit): SourceResult<T> {
        if (this is Success) action(data)
        return this
    }

    public inline fun onFailure(action: (SourceError) -> Unit): SourceResult<T> {
        if (this is Failure) action(error)
        return this
    }
}

/** Cache-relevant response metadata used for conditional requests and stale-while-revalidate. */
public data class ResponseMeta(
    val etag: String? = null,
    val lastModified: String? = null,
    val fromCache: Boolean = false,
    val fetchedAt: Long = 0,
) {
    public companion object {
        public val EMPTY: ResponseMeta = ResponseMeta()
    }
}

/**
 * Failure categories.
 *
 * Each maps to a distinct UI state and recovery affordance. No variant carries a URL, a token or
 * a query string - see [Redaction].
 */
public sealed interface SourceError {

    /** No usable connectivity. Retryable; the UI shows cached content with a stale banner. */
    public data object Offline : SourceError

    /** The request timed out. Retryable. */
    public data object Timeout : SourceError

    /** Transport failure. [safeDetail] is redacted. */
    public data class Network(val safeDetail: String) : SourceError

    /** HTTP 429 or an explicit rate-limit response. */
    public data class RateLimited(val retryAfterMillis: Long?) : SourceError

    /**
     * The source requires a signed-in account.
     *
     * This is a first-class state, not an error to be retried: the app disables the dependent
     * capability and explains why. It never attempts to bypass the gate.
     */
    public data object AuthorizationRequired : SourceError

    public data object NotFound : SourceError

    /** The document was fetched but did not match the parser contract. */
    public data class ParseFailure(
        val parserVersion: Int,
        val documentKind: String,
        val missingFields: List<String>,
    ) : SourceError

    /** The capability is not available for this source (e.g. REST types absent). */
    public data class Unsupported(val reason: String) : SourceError

    public data class Server(val statusCode: Int) : SourceError

    public data class Unknown(val safeDetail: String) : SourceError

    /** Stable, non-sensitive category string for diagnostics and persistence. */
    public val category: String
        get() = when (this) {
            Offline -> "offline"
            Timeout -> "timeout"
            is Network -> "network"
            is RateLimited -> "rate_limited"
            AuthorizationRequired -> "authorization_required"
            NotFound -> "not_found"
            is ParseFailure -> "parse_failure"
            is Unsupported -> "unsupported"
            is Server -> "server_$statusCode"
            is Unknown -> "unknown"
        }

    /** Whether retrying without user intervention could plausibly succeed. */
    public val isRetryable: Boolean
        get() = when (this) {
            Offline, Timeout, is Network, is RateLimited -> true
            is Server -> statusCode in 500..599 || statusCode == 408
            AuthorizationRequired, NotFound, is ParseFailure, is Unsupported, is Unknown -> false
        }
}

/**
 * Structured parser health, emitted on every parse.
 *
 * Contains no URLs, no query strings and no tokens, so it is safe to surface in the diagnostics
 * screen and safe to share (F-42).
 */
public data class ParserHealth(
    val parserVersion: Int,
    val documentKind: String,
    val selectorFailures: List<String>,
    val missingFields: List<String>,
    val itemCount: Int,
    val durationMs: Long,
) {
    public val isHealthy: Boolean get() = selectorFailures.isEmpty() && missingFields.isEmpty()

    /** Human-readable, guaranteed secret-free summary. */
    public fun summary(): String = buildString {
        append("v").append(parserVersion).append(' ').append(documentKind)
        append(" items=").append(itemCount)
        if (selectorFailures.isNotEmpty()) {
            append(" selectorFailures=").append(selectorFailures.joinToString(","))
        }
        if (missingFields.isNotEmpty()) {
            append(" missing=").append(missingFields.joinToString(","))
        }
        append(" in ").append(durationMs).append("ms")
    }

    public companion object {
        public const val KIND_CATALOG: String = "catalog"
        public const val KIND_SEARCH: String = "search"
        public const val KIND_SERIES_DETAIL: String = "series_detail"
        public const val KIND_MOVIE_DETAIL: String = "movie_detail"
        public const val KIND_PLAYER: String = "player"
    }
}

/** Collects selector hits and misses during a parse without allocating on the happy path. */
public class ParserHealthCollector(
    private val parserVersion: Int,
    private val documentKind: String,
    private val startedAtMillis: Long,
) {
    private val selectorFailures = mutableListOf<String>()
    private val missingFields = mutableListOf<String>()

    public fun selectorMissed(name: String) {
        if (name !in selectorFailures) selectorFailures += name
    }

    public fun fieldMissing(name: String) {
        if (name !in missingFields) missingFields += name
    }

    public fun build(itemCount: Int, nowMillis: Long): ParserHealth = ParserHealth(
        parserVersion = parserVersion,
        documentKind = documentKind,
        selectorFailures = selectorFailures.toList(),
        missingFields = missingFields.toList(),
        itemCount = itemCount,
        durationMs = (nowMillis - startedAtMillis).coerceAtLeast(0),
    )
}

/** A parsed payload together with its health report. */
public data class ParsedDocument<T>(
    val value: T,
    val health: ParserHealth,
)
