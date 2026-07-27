package ir.sectstream.core.model

/**
 * URL parsing, canonicalisation and security policy.
 *
 * Deliberately dependency-free (no `android.net.Uri`, no OkHttp `HttpUrl`) for three reasons:
 *
 *  1. it is security-critical and must be unit-testable on a plain JVM,
 *  2. `android.net.Uri` is a stub in local unit tests and silently returns null,
 *  3. it lets the authoring environment actually execute these tests - see
 *     docs/VERIFICATION_STATUS.md.
 *
 * Percent-encoded Persian slugs are preserved verbatim. The source uses them heavily, e.g.
 * `/series/%d8%a7%d8%b1%d8%a8%d8%a7%d8%a8%d8%a7%d9%86-%da%a9%d9%87%d9%86-ancient-lords/`.
 * Decoding and re-encoding such a slug would change identity, so it is never done.
 */
public object UrlPolicy {

    private const val HTTPS = "https"
    private const val HTTP = "http"

    /** Schemes permitted for playback and download URLs. */
    private val ALLOWED_SCHEMES = setOf(HTTP, HTTPS)

    /**
     * Minimal split of an absolute URL. Kept internal to this object so no caller writes its own
     * ad-hoc URL string handling.
     */
    public data class Parts(
        val scheme: String,
        val host: String,
        val port: Int?,
        val path: String,
        val query: String?,
    )

    /**
     * Parses an absolute http(s) URL. Returns null for relative URLs, unknown schemes, or
     * anything malformed. Never throws.
     */
    public fun parse(url: String): Parts? {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return null

        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = trimmed.substring(0, schemeEnd).lowercase()
        if (scheme !in ALLOWED_SCHEMES) return null

        val rest = trimmed.substring(schemeEnd + 3)
        if (rest.isEmpty()) return null

        // Strip the fragment: it never affects identity or transport.
        val withoutFragment = rest.substringBefore('#')

        val authorityEnd = withoutFragment.indexOfFirst { it == '/' || it == '?' }
        val authority = if (authorityEnd == -1) withoutFragment else withoutFragment.substring(0, authorityEnd)
        val remainder = if (authorityEnd == -1) "" else withoutFragment.substring(authorityEnd)

        if (authority.isEmpty()) return null
        // Reject embedded credentials outright: they must never appear in a media URL.
        if (authority.contains('@')) return null

        val hostPart: String
        val port: Int?
        val colon = authority.lastIndexOf(':')
        if (colon != -1 && authority.indexOf(']') < colon) {
            hostPart = authority.substring(0, colon)
            val parsedPort = authority.substring(colon + 1).toIntOrNull() ?: return null
            if (parsedPort !in 1..65535) return null
            port = parsedPort
        } else {
            hostPart = authority
            port = null
        }

        val host = hostPart.lowercase().removeSuffix(".")
        if (host.isEmpty() || host.contains(' ')) return null

        val path = remainder.substringBefore('?').ifEmpty { "/" }
        val query = remainder.substringAfter('?', missingDelimiterValue = "").ifEmpty { null }

        return Parts(scheme = scheme, host = host, port = port, path = path, query = query)
    }

    /** Path of an absolute URL, or the input itself when it is already a bare path. */
    public fun pathOf(url: String): String {
        val parsed = parse(url)
        if (parsed != null) return parsed.path
        // Already a path (possibly relative).
        return url.trim().substringBefore('#').substringBefore('?')
    }

    /** Host of an absolute URL, lower-cased, or null. */
    public fun hostOf(url: String): String? = parse(url)?.host

    /** True when the URL uses an allowed scheme and parses. */
    public fun hasAllowedScheme(url: String): Boolean = parse(url) != null

    /**
     * Resolves a possibly-relative href against a base URL and canonicalises it.
     *
     * Canonical form: absolute, scheme+host lower-cased, no fragment, no query for detail URLs,
     * exactly one trailing slash. Percent-encoding in the path is left untouched.
     *
     * Returns null when the result would not be a usable absolute http(s) URL.
     */
    public fun resolveCanonicalDetailUrl(baseUrl: String, href: String): String? {
        val raw = href.trim()
        if (raw.isEmpty()) return null
        if (raw.startsWith("#")) return null
        val lower = raw.lowercase()
        if (lower.startsWith("javascript:") || lower.startsWith("data:") || lower.startsWith("mailto:")) return null

        val base = parse(baseUrl) ?: return null

        val absolute: Parts = when {
            raw.contains("://") -> parse(raw) ?: return null
            raw.startsWith("//") -> parse("${base.scheme}:$raw") ?: return null
            raw.startsWith("/") -> base.copy(path = raw.substringBefore('#').substringBefore('?'), query = null)
            else -> {
                val basePath = base.path.substringBeforeLast('/', missingDelimiterValue = "")
                val joined = "$basePath/${raw.substringBefore('#').substringBefore('?')}"
                base.copy(path = normalizeDotSegments(joined), query = null)
            }
        }

        // A detail URL carries no query string.
        val path = normalizeDotSegments(absolute.path)
        if (path.isEmpty() || path == "/") return null

        val withTrailingSlash = if (path.endsWith("/")) path else "$path/"
        val portSuffix = absolute.port
            ?.takeIf { !isDefaultPort(absolute.scheme, it) }
            ?.let { ":$it" }
            .orEmpty()

        return "${absolute.scheme}://${absolute.host}$portSuffix$withTrailingSlash"
    }

    private fun isDefaultPort(scheme: String, port: Int): Boolean =
        (scheme == HTTP && port == 80) || (scheme == HTTPS && port == 443)

    /** Resolves `.` and `..` segments without decoding percent-escapes. */
    internal fun normalizeDotSegments(path: String): String {
        if (!path.contains("./")) {
            return path
        }
        val leadingSlash = path.startsWith("/")
        val trailingSlash = path.endsWith("/")
        val out = ArrayDeque<String>()
        for (segment in path.split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> if (out.isNotEmpty()) out.removeLast()
                else -> out.addLast(segment)
            }
        }
        val joined = out.joinToString("/")
        return buildString {
            if (leadingSlash) append('/')
            append(joined)
            if (trailingSlash && joined.isNotEmpty()) append('/')
        }
    }
}

/**
 * Host allowlist for media transport.
 *
 * The brief requires validating the initial **and final redirect** host of a resolved playback
 * or download URL against a configurable source/CDN allowlist. This type is that allowlist.
 *
 * Matching is exact host or a dot-suffix subdomain match. A naive `endsWith` is deliberately
 * avoided: it would let `evil-example.com` pass a rule for `example.com`.
 */
public class HostAllowlist(hosts: Collection<String>) {

    private val normalized: Set<String> = hosts
        .asSequence()
        .map { it.trim().lowercase().removePrefix(".").removeSuffix(".") }
        .filter { it.isNotEmpty() }
        .toSet()

    public val hosts: Set<String> get() = normalized

    public fun isEmpty(): Boolean = normalized.isEmpty()

    /** True when [host] is allowlisted exactly or as a subdomain of an allowlisted host. */
    public fun allowsHost(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        val candidate = host.trim().lowercase().removeSuffix(".")
        if (candidate.isEmpty()) return false
        if (candidate in normalized) return true
        return normalized.any { allowed -> candidate.endsWith(".$allowed") }
    }

    /** True when [url] parses, uses an allowed scheme, and its host is allowlisted. */
    public fun allowsUrl(url: String): Boolean {
        val parts = UrlPolicy.parse(url) ?: return false
        return allowsHost(parts.host)
    }

    /**
     * Validates an entire redirect chain, first hop to final destination.
     *
     * A chain is only acceptable when **every** hop is allowlisted; validating just the final
     * URL would permit an open redirect through an untrusted intermediary.
     */
    public fun allowsChain(urls: List<String>): Boolean =
        urls.isNotEmpty() && urls.all { allowsUrl(it) }

    public companion object {
        public fun of(vararg hosts: String): HostAllowlist = HostAllowlist(hosts.toList())
    }
}
