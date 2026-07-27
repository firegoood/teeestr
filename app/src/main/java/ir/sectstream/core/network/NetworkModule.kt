package ir.sectstream.core.network

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import ir.sectstream.BuildConfig
import ir.sectstream.core.model.HostAllowlist
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton

/** Marks the single shared OkHttp client used for HTML, media and images. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
public annotation class SourceHttpClient

/** Configuration for the active source, injected so the base URL is never hard-coded in logic. */
public data class SourceConfig(
    public val sourceId: String,
    public val baseUrl: String,
    public val allowlist: HostAllowlist,
    public val parserVersion: Int,
) {
    public val host: String
        get() = ir.sectstream.core.model.UrlPolicy.hostOf(baseUrl).orEmpty()
}

/**
 * One shared OkHttp stack for the whole app.
 *
 * Timeouts are generous because the source's own latency was observed above ten seconds.
 * Concurrency against the HTML host is capped at two, and headers are attached only for
 * allowlisted hosts so nothing leaks to third parties.
 */
@Module
@InstallIn(SingletonComponent::class)
public object NetworkModule {

    private const val CONNECT_TIMEOUT_SECONDS = 15L
    private const val READ_TIMEOUT_SECONDS = 45L
    private const val WRITE_TIMEOUT_SECONDS = 45L
    private const val CALL_TIMEOUT_SECONDS = 60L

    private const val MAX_REQUESTS = 12
    private const val MAX_REQUESTS_PER_HOST = 6

    private const val CONNECTION_POOL_SIZE = 8
    private const val CONNECTION_KEEP_ALIVE_MINUTES = 5L

    private const val CACHE_SIZE_BYTES = 32L * 1024 * 1024

    @Provides
    @Singleton
    public fun provideSourceConfig(): SourceConfig = SourceConfig(
        sourceId = BuildConfig.SOURCE_ID,
        baseUrl = BuildConfig.SOURCE_BASE_URL,
        // The CDN host is discovered from resolved links at runtime and validated against this
        // list; only the source host itself is trusted by default.
        allowlist = HostAllowlist.of(
            ir.sectstream.core.model.UrlPolicy.hostOf(BuildConfig.SOURCE_BASE_URL).orEmpty(),
        ),
        parserVersion = BuildConfig.PARSER_CONTRACT_VERSION,
    )

    @Provides
    @Singleton
    public fun provideHttpCache(@ApplicationContext context: Context): Cache =
        Cache(File(context.cacheDir, "http"), CACHE_SIZE_BYTES)

    @Provides
    @Singleton
    @SourceHttpClient
    public fun provideOkHttpClient(
        cache: Cache,
        config: SourceConfig,
    ): OkHttpClient {
        val dispatcher = Dispatcher().apply {
            maxRequests = MAX_REQUESTS
            maxRequestsPerHost = MAX_REQUESTS_PER_HOST
        }

        return OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(CONNECTION_POOL_SIZE, CONNECTION_KEEP_ALIVE_MINUTES, TimeUnit.MINUTES))
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(false)
            .cache(cache)
            // Politeness: never more than two concurrent requests to the HTML host.
            .addInterceptor(HostConcurrencyInterceptor(config.host, permits = 2))
            .addInterceptor(SourceHeadersInterceptor(config))
            .addNetworkInterceptor(RedirectValidationInterceptor(config))
            .apply {
                if (BuildConfig.VERBOSE_LOGGING) {
                    addInterceptor(RedactingLoggingInterceptor())
                }
            }
            .build()
    }
}
