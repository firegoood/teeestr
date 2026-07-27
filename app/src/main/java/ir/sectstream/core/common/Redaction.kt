package ir.sectstream.core.common

import ir.sectstream.core.model.UrlPolicy

/**
 * Redaction of secrets from anything that can leave the process.
 *
 * The brief treats resolved playback and download URLs as temporary or signed secrets: they must
 * not reach logs, analytics, crash reports, automatic clipboard operations or diagnostics.
 *
 * Every diagnostic and log call site routes through this object. It is pure and unit-tested.
 */
public object Redaction {

    private const val REDACTED = "«حذف‌شده»"

    /**
     * Query parameter names that commonly carry credentials or signatures.
     * Matching is case-insensitive and substring-based, because CDNs use many spellings
     * (`token`, `access_token`, `X-Amz-Signature`, `hash`, `md5`, `expires`, ...).
     *
     * Every hint must be at least three characters. Short fragments such as "e" or "st" are
     * deliberately excluded here: as substrings they match innocuous catalog parameters like
     * `page`, `type` and `order`, which would make redaction so noisy that real diagnostics
     * become unreadable. Those short names are handled as *exact* matches in
     * [isSensitiveParameterName] instead.
     */
    private val SENSITIVE_PARAM_HINTS = listOf(
        "token", "sig", "signature", "key", "secret", "password", "passwd", "pwd",
        "auth", "session", "cookie", "hash", "md5", "expires", "expiry",
        "credential", "policy", "nonce", "otp", "bearer", "jwt",
    )

    /**
     * Short parameter names that are sensitive only as an exact match.
     *
     * These are the abbreviated signed-token parameters used by several CDNs
     * (`?st=<signature>&e=<expiry>`). `s` is included as well: on this source it is the search
     * query, and redacting a user's search term from logs is a privacy improvement, whereas
     * failing to redact a signature would be a security defect. The asymmetry of cost makes
     * over-redaction the correct default here.
     */
    private val SENSITIVE_EXACT_NAMES = setOf("s", "e", "st", "sig", "sk", "ak")

    /**
     * Reduces a media URL to a non-sensitive shape: scheme, host and a coarse path shape.
     *
     * Never returns the query string, never returns path leaf names (which sometimes embed
     * signed tokens). Safe for diagnostics and structured logs.
     */
    public fun safeUrlSummary(url: String?): String {
        if (url.isNullOrBlank()) return REDACTED
        val parts = UrlPolicy.parse(url) ?: return REDACTED
        val segments = parts.path.split('/').filter { it.isNotEmpty() }
        val shape = when {
            segments.isEmpty() -> "/"
            else -> "/" + segments.dropLast(1).joinToString("/") { "*" } + (if (segments.size > 1) "/" else "") + "*"
        }
        return "${parts.scheme}://${parts.host}$shape"
    }

    /** Host only. Useful for allowlist diagnostics without leaking the resource. */
    public fun safeHost(url: String?): String {
        if (url.isNullOrBlank()) return REDACTED
        return UrlPolicy.hostOf(url) ?: REDACTED
    }

    /**
     * Redacts sensitive query parameter values in an arbitrary string while leaving structure
     * readable. Used for defence in depth when a message may embed a URL.
     */
    public fun redactQueryParameters(text: String): String {
        if (text.isEmpty()) return text
        val builder = StringBuilder(text.length)
        var index = 0
        while (index < text.length) {
            val amp = text.indexOf('&', index)
            val eq = text.indexOf('=', index)
            if (eq == -1 || (amp != -1 && amp < eq)) {
                val end = if (amp == -1) text.length else amp + 1
                builder.append(text, index, end)
                index = end
                continue
            }
            val nameStart = maxOf(
                text.lastIndexOf('&', eq).let { if (it == -1) index else it + 1 },
                text.lastIndexOf('?', eq).let { if (it == -1) index else it + 1 },
                index,
            )
            builder.append(text, index, nameStart)
            val name = text.substring(nameStart, eq)
            val valueEnd = if (amp == -1) text.length else amp
            builder.append(name).append('=')
            if (isSensitiveParameterName(name)) {
                builder.append(REDACTED)
            } else {
                builder.append(text, eq + 1, valueEnd)
            }
            index = valueEnd
        }
        return builder.toString()
    }

    /** True when a query parameter name looks like it carries a secret. */
    public fun isSensitiveParameterName(name: String): Boolean {
        val normalized = name.trim().lowercase().trim('?', '&')
        if (normalized.isEmpty()) return false
        if (normalized in SENSITIVE_EXACT_NAMES) return true
        return SENSITIVE_PARAM_HINTS.any { hint -> normalized.contains(hint) }
    }

    /**
     * Sanitises a throwable message for user-visible or shareable diagnostics: strips any
     * embedded absolute URL down to a host, and redacts query parameters.
     */
    public fun safeErrorMessage(raw: String?): String {
        if (raw.isNullOrBlank()) return "نامشخص"
        val urlPattern = Regex("""https?://[^\s"'<>]+""")
        val withoutUrls = urlPattern.replace(raw) { match -> safeUrlSummary(match.value) }
        return redactQueryParameters(withoutUrls).take(MAX_MESSAGE_LENGTH)
    }

    private const val MAX_MESSAGE_LENGTH = 300
}
