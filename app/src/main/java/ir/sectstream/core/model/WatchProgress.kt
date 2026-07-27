package ir.sectstream.core.model

/**
 * Watch-progress rules.
 *
 * Encodes the brief's player requirements as pure functions so they are testable without a device:
 *  - do not offer resume below 30 seconds,
 *  - mark completed near 95 percent and restart from zero unless the user chooses otherwise,
 *  - remove near-end resume,
 *  - persist no more often than ~5 seconds, and always on pause/stop/transition/lifecycle-stop.
 */
public data class WatchProgress(
    public val key: WatchKey,
    public val positionMs: Long,
    public val durationMs: Long,
    public val completed: Boolean,
    public val lastWatchedAt: Long,
) {
    init {
        require(positionMs >= 0) { "positionMs must be >= 0" }
        require(durationMs >= 0) { "durationMs must be >= 0" }
    }

    public val fraction: Float
        get() = if (durationMs <= 0) 0f else (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
}

public object PlaybackRules {

    /** Resume is not offered below this position - it is noise, not progress. */
    public const val MIN_RESUME_POSITION_MS: Long = 30_000

    /** At or beyond this fraction the item counts as watched. */
    public const val COMPLETION_FRACTION: Float = 0.95f

    /** Minimum interval between progress writes during steady playback. */
    public const val PROGRESS_WRITE_INTERVAL_MS: Long = 5_000

    /** Events that always force an immediate progress write, regardless of the interval. */
    public enum class WriteTrigger { PERIODIC, PAUSE, STOP, MEDIA_TRANSITION, LIFECYCLE_STOP, SEEK_COMPLETED }

    /** True when [positionMs] of [durationMs] means the item is watched. */
    public fun isCompleted(positionMs: Long, durationMs: Long): Boolean {
        if (durationMs <= 0) return false
        return positionMs.toDouble() / durationMs.toDouble() >= COMPLETION_FRACTION
    }

    /**
     * Position to resume from, or null when playback should start at zero.
     *
     * Returns null when: no progress, progress below the 30s floor, the item is completed, or
     * the position is within the completion threshold (near-end resume is removed).
     */
    public fun resumePositionMs(progress: WatchProgress?): Long? {
        if (progress == null) return null
        if (progress.completed) return null
        if (progress.positionMs < MIN_RESUME_POSITION_MS) return null
        if (progress.durationMs > 0 && isCompleted(progress.positionMs, progress.durationMs)) return null
        return progress.positionMs
    }

    /** Whether a progress write should happen now. */
    public fun shouldWrite(
        trigger: WriteTrigger,
        lastWriteAtMs: Long,
        nowMs: Long,
    ): Boolean = when (trigger) {
        WriteTrigger.PERIODIC -> nowMs - lastWriteAtMs >= PROGRESS_WRITE_INTERVAL_MS
        else -> true
    }

    /**
     * Next episode in a season playlist, or null at the end.
     * Auto-play must never advance past the final episode - enforced here, not in the UI.
     */
    public fun nextEpisodeNumber(
        currentEpisodeNumber: Int,
        episodeNumbersInSeason: List<Int>,
    ): Int? {
        if (episodeNumbersInSeason.isEmpty()) return null
        val ordered = episodeNumbersInSeason.sorted()
        val index = ordered.indexOf(currentEpisodeNumber)
        if (index == -1) return null
        return ordered.getOrNull(index + 1)
    }

    public fun previousEpisodeNumber(
        currentEpisodeNumber: Int,
        episodeNumbersInSeason: List<Int>,
    ): Int? {
        if (episodeNumbersInSeason.isEmpty()) return null
        val ordered = episodeNumbersInSeason.sorted()
        val index = ordered.indexOf(currentEpisodeNumber)
        if (index <= 0) return null
        return ordered.getOrNull(index - 1)
    }

    /** Whether auto-play should offer to advance. */
    public fun shouldOfferAutoPlayNext(
        autoPlayEnabled: Boolean,
        currentEpisodeNumber: Int,
        episodeNumbersInSeason: List<Int>,
    ): Boolean =
        autoPlayEnabled && nextEpisodeNumber(currentEpisodeNumber, episodeNumbersInSeason) != null
}

/** Streaming quality preference persisted in settings and honoured by the player. */
public enum class QualityPreference(public val wire: String, public val targetHeight: Int?) {
    AUTO("auto", null),
    P1080("1080p", 1080),
    P720("720p", 720),
    P480("480p", 480),
    ;

    public companion object {
        public fun fromWire(value: String?): QualityPreference =
            entries.firstOrNull { it.wire.equals(value?.trim(), ignoreCase = true) } ?: AUTO
    }
}

public object QualitySelector {

    /**
     * Chooses the rendition to play, honouring the user's persisted default.
     *
     * Order of preference:
     *  1. exact height match for the preference,
     *  2. the closest rendition **at or below** the preferred height (never silently upgrade
     *     a user who asked for 480p onto a 1080p stream),
     *  3. the source's own default,
     *  4. the highest known rendition,
     *  5. the first entry.
     */
    public fun select(options: List<QualityOption>, preference: QualityPreference): QualityOption? {
        if (options.isEmpty()) return null

        if (preference == QualityPreference.AUTO) {
            return options.firstOrNull { it.isDefault }
                ?: options.maxByOrNull { it.heightPx ?: Int.MIN_VALUE }
                ?: options.first()
        }

        val target = preference.targetHeight
        if (target != null) {
            options.firstOrNull { it.heightPx == target }?.let { return it }
            options.filter { it.heightPx != null && it.heightPx <= target }
                .maxByOrNull { it.heightPx ?: Int.MIN_VALUE }
                ?.let { return it }
        }
        return options.firstOrNull { it.isDefault }
            ?: options.minByOrNull { it.heightPx ?: Int.MAX_VALUE }
            ?: options.first()
    }
}
