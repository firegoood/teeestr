package ir.sectstream.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import ir.sectstream.core.model.QualityPreference
import ir.sectstream.core.model.ScheduleWindow
import ir.sectstream.core.model.TimeOfDay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * All persisted settings, exposed as Flow.
 *
 * SharedPreferences is forbidden by the brief; this is Preferences DataStore. Every setting here
 * is consumed by the feature it controls - none is decorative.
 *
 * Corruption handling is configured where the DataStore is created (see DataStoreModule): a
 * corrupt file is replaced with defaults rather than crashing the app on launch.
 */
@Singleton
public class SettingsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {

    public val settings: Flow<AppSettings> = dataStore.data
        .map { prefs -> prefs.toAppSettings() }
        .distinctUntilChanged()

    // --- playback ------------------------------------------------------------

    public suspend fun setDefaultQuality(value: QualityPreference) {
        dataStore.edit { it[Keys.DEFAULT_QUALITY] = value.wire }
    }

    public suspend fun setAutoPlayNext(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_PLAY_NEXT] = enabled }
    }

    public suspend fun setResumePlayback(enabled: Boolean) {
        dataStore.edit { it[Keys.RESUME_PLAYBACK] = enabled }
    }

    public suspend fun setPlaybackSpeed(speed: Float) {
        dataStore.edit { it[Keys.PLAYBACK_SPEED] = speed.coerceIn(MIN_SPEED, MAX_SPEED) }
    }

    public suspend fun setSubtitleScale(scale: Float) {
        dataStore.edit { it[Keys.SUBTITLE_SCALE] = scale.coerceIn(MIN_SUBTITLE_SCALE, MAX_SUBTITLE_SCALE) }
    }

    public suspend fun setSubtitleStyle(style: SubtitleStyle) {
        dataStore.edit { it[Keys.SUBTITLE_STYLE] = style.name }
    }

    public suspend fun setRespectSystemCaptions(enabled: Boolean) {
        dataStore.edit { it[Keys.RESPECT_SYSTEM_CAPTIONS] = enabled }
    }

    // --- downloads -----------------------------------------------------------

    public suspend fun setDefaultDownloader(value: DownloaderChoice) {
        dataStore.edit { it[Keys.DEFAULT_DOWNLOADER] = value.name }
    }

    public suspend fun setMaxConcurrentDownloads(value: Int) {
        dataStore.edit { it[Keys.MAX_CONCURRENT] = value.coerceIn(MIN_CONCURRENT, MAX_CONCURRENT) }
    }

    public suspend fun setSegmentCount(value: Int) {
        val allowed = ALLOWED_SEGMENT_COUNTS.minByOrNull { kotlin.math.abs(it - value) } ?: DEFAULT_SEGMENTS
        dataStore.edit { it[Keys.SEGMENT_COUNT] = allowed }
    }

    public suspend fun setDownloadDestination(value: DownloadDestinationChoice) {
        dataStore.edit { it[Keys.DOWNLOAD_DESTINATION] = value.name }
    }

    public suspend fun setSafTreeUri(uri: String?) {
        dataStore.edit { prefs ->
            if (uri == null) prefs.remove(Keys.SAF_TREE_URI) else prefs[Keys.SAF_TREE_URI] = uri
        }
    }

    public suspend fun setScheduleEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.SCHEDULE_ENABLED] = enabled }
    }

    /**
     * Persists a schedule window.
     *
     * A window whose start equals its end is treated as always-open by [ScheduleWindow], so no
     * validation rejects it; a truly invalid time simply cannot be constructed.
     */
    public suspend fun setScheduleWindow(start: TimeOfDay, end: TimeOfDay) {
        dataStore.edit { prefs ->
            prefs[Keys.SCHEDULE_START] = start.toWire()
            prefs[Keys.SCHEDULE_END] = end.toWire()
        }
    }

    public suspend fun setRequiresUnmetered(enabled: Boolean) {
        dataStore.edit { it[Keys.REQUIRES_UNMETERED] = enabled }
    }

    public suspend fun setRequiresCharging(enabled: Boolean) {
        dataStore.edit { it[Keys.REQUIRES_CHARGING] = enabled }
    }

    public suspend fun setPauseOnLowBattery(enabled: Boolean) {
        dataStore.edit { it[Keys.PAUSE_ON_LOW_BATTERY] = enabled }
    }

    public suspend fun setMinimumFreeBytes(bytes: Long) {
        dataStore.edit { it[Keys.MIN_FREE_BYTES] = bytes.coerceAtLeast(0) }
    }

    // --- appearance ----------------------------------------------------------

    public suspend fun setTheme(value: ThemeChoice) {
        dataStore.edit { it[Keys.THEME] = value.name }
    }

    public suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    public suspend fun setReducedMotion(value: ReducedMotionChoice) {
        dataStore.edit { it[Keys.REDUCED_MOTION] = value.name }
    }

    public suspend fun setLanguage(tag: String) {
        dataStore.edit { it[Keys.LANGUAGE] = tag }
    }

    // --- notifications -------------------------------------------------------

    public suspend fun setNewEpisodeNotifications(enabled: Boolean) {
        dataStore.edit { it[Keys.NEW_EPISODE_NOTIFICATIONS] = enabled }
    }

    public suspend fun setNotificationPermissionRequested(requested: Boolean) {
        dataStore.edit { it[Keys.NOTIFICATION_PERMISSION_REQUESTED] = requested }
    }

    private fun Preferences.toAppSettings(): AppSettings = AppSettings(
        defaultQuality = QualityPreference.fromWire(this[Keys.DEFAULT_QUALITY]),
        autoPlayNext = this[Keys.AUTO_PLAY_NEXT] ?: true,
        resumePlayback = this[Keys.RESUME_PLAYBACK] ?: true,
        playbackSpeed = this[Keys.PLAYBACK_SPEED] ?: 1.0f,
        subtitleScale = this[Keys.SUBTITLE_SCALE] ?: 1.0f,
        subtitleStyle = enumOrDefault(this[Keys.SUBTITLE_STYLE], SubtitleStyle.OUTLINE),
        respectSystemCaptions = this[Keys.RESPECT_SYSTEM_CAPTIONS] ?: true,
        defaultDownloader = enumOrDefault(this[Keys.DEFAULT_DOWNLOADER], DownloaderChoice.ASK),
        maxConcurrentDownloads = (this[Keys.MAX_CONCURRENT] ?: DEFAULT_CONCURRENT)
            .coerceIn(MIN_CONCURRENT, MAX_CONCURRENT),
        segmentCount = (this[Keys.SEGMENT_COUNT] ?: DEFAULT_SEGMENTS)
            .let { stored -> if (stored in ALLOWED_SEGMENT_COUNTS) stored else DEFAULT_SEGMENTS },
        downloadDestination = enumOrDefault(this[Keys.DOWNLOAD_DESTINATION], DownloadDestinationChoice.APP_STORAGE),
        safTreeUri = this[Keys.SAF_TREE_URI],
        scheduleEnabled = this[Keys.SCHEDULE_ENABLED] ?: false,
        scheduleWindow = ScheduleWindow(
            start = TimeOfDay.fromWire(this[Keys.SCHEDULE_START]) ?: DEFAULT_SCHEDULE_START,
            end = TimeOfDay.fromWire(this[Keys.SCHEDULE_END]) ?: DEFAULT_SCHEDULE_END,
        ),
        requiresUnmetered = this[Keys.REQUIRES_UNMETERED] ?: true,
        requiresCharging = this[Keys.REQUIRES_CHARGING] ?: false,
        pauseOnLowBattery = this[Keys.PAUSE_ON_LOW_BATTERY] ?: true,
        minimumFreeBytes = this[Keys.MIN_FREE_BYTES] ?: DEFAULT_MIN_FREE_BYTES,
        theme = enumOrDefault(this[Keys.THEME], ThemeChoice.BRAND_DARK),
        dynamicColor = this[Keys.DYNAMIC_COLOR] ?: false,
        reducedMotion = enumOrDefault(this[Keys.REDUCED_MOTION], ReducedMotionChoice.FOLLOW_SYSTEM),
        language = this[Keys.LANGUAGE] ?: "fa",
        newEpisodeNotifications = this[Keys.NEW_EPISODE_NOTIFICATIONS] ?: false,
        notificationPermissionRequested = this[Keys.NOTIFICATION_PERMISSION_REQUESTED] ?: false,
    )

    /** Tolerates an unknown persisted enum name instead of throwing on a downgrade. */
    private inline fun <reified T : Enum<T>> enumOrDefault(stored: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == stored } ?: fallback

    private object Keys {
        val DEFAULT_QUALITY = stringPreferencesKey("default_quality")
        val AUTO_PLAY_NEXT = booleanPreferencesKey("auto_play_next")
        val RESUME_PLAYBACK = booleanPreferencesKey("resume_playback")
        val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
        val SUBTITLE_SCALE = floatPreferencesKey("subtitle_scale")
        val SUBTITLE_STYLE = stringPreferencesKey("subtitle_style")
        val RESPECT_SYSTEM_CAPTIONS = booleanPreferencesKey("respect_system_captions")

        val DEFAULT_DOWNLOADER = stringPreferencesKey("default_downloader")
        val MAX_CONCURRENT = intPreferencesKey("max_concurrent_downloads")
        val SEGMENT_COUNT = intPreferencesKey("segment_count")
        val DOWNLOAD_DESTINATION = stringPreferencesKey("download_destination")
        val SAF_TREE_URI = stringPreferencesKey("saf_tree_uri")
        val SCHEDULE_ENABLED = booleanPreferencesKey("schedule_enabled")
        val SCHEDULE_START = stringPreferencesKey("schedule_start")
        val SCHEDULE_END = stringPreferencesKey("schedule_end")
        val REQUIRES_UNMETERED = booleanPreferencesKey("requires_unmetered")
        val REQUIRES_CHARGING = booleanPreferencesKey("requires_charging")
        val PAUSE_ON_LOW_BATTERY = booleanPreferencesKey("pause_on_low_battery")
        val MIN_FREE_BYTES = longPreferencesKey("minimum_free_bytes")

        val THEME = stringPreferencesKey("theme")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val REDUCED_MOTION = stringPreferencesKey("reduced_motion")
        val LANGUAGE = stringPreferencesKey("language")

        val NEW_EPISODE_NOTIFICATIONS = booleanPreferencesKey("new_episode_notifications")
        val NOTIFICATION_PERMISSION_REQUESTED = booleanPreferencesKey("notification_permission_requested")
    }

    public companion object {
        public const val MIN_CONCURRENT: Int = 1
        public const val MAX_CONCURRENT: Int = 4
        public const val DEFAULT_CONCURRENT: Int = 2

        public val ALLOWED_SEGMENT_COUNTS: List<Int> = listOf(1, 2, 4, 6, 8)
        public const val DEFAULT_SEGMENTS: Int = 4

        public const val MIN_SPEED: Float = 0.25f
        public const val MAX_SPEED: Float = 3.0f
        public const val MIN_SUBTITLE_SCALE: Float = 0.5f
        public const val MAX_SUBTITLE_SCALE: Float = 2.5f

        public const val DEFAULT_MIN_FREE_BYTES: Long = 500L * 1024 * 1024

        public val DEFAULT_SCHEDULE_START: TimeOfDay = TimeOfDay(23, 0)
        public val DEFAULT_SCHEDULE_END: TimeOfDay = TimeOfDay(7, 0)
    }
}

/** Immutable snapshot of every persisted setting. */
public data class AppSettings(
    val defaultQuality: QualityPreference,
    val autoPlayNext: Boolean,
    val resumePlayback: Boolean,
    val playbackSpeed: Float,
    val subtitleScale: Float,
    val subtitleStyle: SubtitleStyle,
    val respectSystemCaptions: Boolean,
    val defaultDownloader: DownloaderChoice,
    val maxConcurrentDownloads: Int,
    val segmentCount: Int,
    val downloadDestination: DownloadDestinationChoice,
    val safTreeUri: String?,
    val scheduleEnabled: Boolean,
    val scheduleWindow: ScheduleWindow,
    val requiresUnmetered: Boolean,
    val requiresCharging: Boolean,
    val pauseOnLowBattery: Boolean,
    val minimumFreeBytes: Long,
    val theme: ThemeChoice,
    val dynamicColor: Boolean,
    val reducedMotion: ReducedMotionChoice,
    val language: String,
    val newEpisodeNotifications: Boolean,
    val notificationPermissionRequested: Boolean,
)

public enum class DownloaderChoice { ASK, INTERNAL, EXTERNAL }

public enum class DownloadDestinationChoice { APP_STORAGE, MEDIA_STORE_DOWNLOADS, SAF_TREE }

public enum class ThemeChoice { BRAND_DARK, SYSTEM }

public enum class ReducedMotionChoice { FOLLOW_SYSTEM, ALWAYS_REDUCE, NEVER_REDUCE }

public enum class SubtitleStyle { OUTLINE, DROP_SHADOW, BOXED, NONE }
