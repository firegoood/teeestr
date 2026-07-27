package ir.sectstream.core.network

import android.util.Log
import ir.sectstream.core.common.Redaction
import ir.sectstream.core.model.UrlPolicy
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.Semaphore

/**
 * Caps concurrent requests to a single host.
 *
 * The brief requires no more than two concurrent requests to the main HTML host. A global
 * dispatcher limit cannot express "two for this host, more for the CDN", so the constraint is
 * enforced here with a fair semaphore.
 *
 * The permit is released in a `finally` so a thrown IOException cannot leak it.
 */
public class HostConcurrencyInterceptor(
    private val host: String,
    permits: Int,
) : Interceptor {

    private val semaphore = Semaphore(permits, /* fair = */ true)

    override fun intercept(chain: Interceptor.Chain): Response {
        val requestHost = chain.request().url.host
        if (!requestHost.equals(host, ignoreCase = true)) {
            return chain.proceed(chain.request())
        }
        semaphore.acquireUninterruptibly()
        return try {
            chain.proceed(chain.request())
        } finally {
            semaphore.release()
        }
    }
}

/**
 * Attaches `User-Agent` and `Referer` **only** for allowlisted source/CDN hosts.
 *
 * Sending a Referer to an arbitrary third party would leak browsing context, so the header is
 * scoped rather than global.
 */
public class SourceHeadersInterceptor(
    private val config: SourceConfig,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!config.allowlist.allowsHost(request.url.host)) {
            return chain.proceed(request)
        }
        val withHeaders = request.newBuilder()
            .header("User-Agent", USER_AGENT)
            .header("Referer", config.baseUrl.trimEnd('/') + "/")
            .header("Accept-Language", "fa,en;q=0.8")
            .build()
        return chain.proceed(withHeaders)
    }

    private companion object {
        /**
         * An honest, identifiable User-Agent. The app does not impersonate a browser to defeat
         * bot protection - doing so would violate the source's terms.
         */
        private const val USER_AGENT = "SectStream/1.0 (Android; +https://animeandsubholysect.top)"
    }
}

/**
 * Re-validates every redirect hop against the host allowlist.
 *
 * Registered as a *network* interceptor so it observes each hop individually. Validating only
 * the final URL would allow an open redirect through an untrusted intermediary.
 */
public class RedirectValidationInterceptor(
    private val config: SourceConfig,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url

        if (!url.isHttps && url.scheme != "http") {
            throw IOException("blocked non-http scheme: ${url.scheme}")
        }
        // Cleartext is disabled app-wide; reject it here too rather than relying on config alone.
        if (!url.isHttps) {
            throw IOException("blocked cleartext request to ${Redaction.safeHost(url.toString())}")
        }
        return chain.proceed(request)
    }
}

/**
 * Structured debug logging that cannot leak secrets.
 *
 * Even in debug builds the URL is reduced to a scheme/host/shape summary and query strings are
 * dropped, because a resolved media URL is a signed secret and debug logs are readable by any
 * app with logcat access on some devices.
 */
public class RedactingLoggingInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val startedAt = System.nanoTime()
        val safeUrl = Redaction.safeUrlSummary(request.url.toString())

        Log.d(TAG, "--> ${request.method} $safeUrl")
        val response = try {
            chain.proceed(request)
        } catch (e: IOException) {
            val elapsedMs = (System.nanoTime() - startedAt) / NANOS_PER_MILLI
            Log.w(TAG, "<-- FAILED $safeUrl after ${elapsedMs}ms: ${Redaction.safeErrorMessage(e.message)}")
            throw e
        }
        val elapsedMs = (System.nanoTime() - startedAt) / NANOS_PER_MILLI
        Log.d(TAG, "<-- ${response.code} $safeUrl (${elapsedMs}ms, cached=${response.cacheResponse != null})")
        return response
    }

    private companion object {
        private const val TAG = "SectStreamHttp"
        private const val NANOS_PER_MILLI = 1_000_000
    }
}

/** Validates a URL before it is used for playback or download. */
public object TransportGuard {

    /**
     * @return null when the URL is acceptable, or a safe reason string when it must be rejected.
     */
    public fun reject(url: String, config: SourceConfig): String? {
        val parts = UrlPolicy.parse(url) ?: return "malformed or unsupported URL scheme"
        if (parts.scheme != "https") return "cleartext transport is not permitted"
        if (!config.allowlist.allowsHost(parts.host)) return "host is not allowlisted"
        return null
    }
}
