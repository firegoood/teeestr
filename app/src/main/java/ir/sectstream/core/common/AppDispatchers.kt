package ir.sectstream.core.common

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import javax.inject.Singleton

/**
 * Injected dispatchers.
 *
 * Hard-coding `Dispatchers.IO` inside a repository makes it untestable and hides main-thread
 * violations, so every component takes this instead. Detekt's `InjectDispatcher` rule enforces it.
 */
public data class AppDispatchers(
    /** Network, file IO, ContentResolver, Room. */
    public val io: CoroutineDispatcher,
    /** HTML parsing, regex, hashing, sorting, grouping. */
    public val default: CoroutineDispatcher,
    public val main: CoroutineDispatcher,
    /** Reserved for a genuinely blocking, uncancellable call. Used sparingly. */
    public val unconfined: CoroutineDispatcher,
)

@Module
@InstallIn(SingletonComponent::class)
public object DispatchersModule {

    @Provides
    @Singleton
    public fun provideAppDispatchers(): AppDispatchers = AppDispatchers(
        io = Dispatchers.IO,
        default = Dispatchers.Default,
        main = Dispatchers.Main.immediate,
        unconfined = Dispatchers.Unconfined,
    )
}

/**
 * Injectable clock.
 *
 * Time-dependent logic (link expiry, retry backoff, schedule windows, progress throttling) is
 * only testable when time is injected. Detekt forbids direct `System.currentTimeMillis()` calls
 * outside this file.
 */
public fun interface Clock {
    public fun nowMillis(): Long
}

@Module
@InstallIn(SingletonComponent::class)
public object ClockModule {

    @Provides
    @Singleton
    @Suppress("ForbiddenMethodCall")
    public fun provideClock(): Clock = Clock { System.currentTimeMillis() }
}
