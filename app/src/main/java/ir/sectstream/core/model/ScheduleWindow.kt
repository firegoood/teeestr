package ir.sectstream.core.model

/**
 * Download scheduling window.
 *
 * The brief calls out "scheduling windows including ranges crossing midnight" as a required
 * test, because a naive `start <= now && now <= end` comparison silently disables scheduling for
 * every overnight window - the most common configuration a user picks.
 */
public data class TimeOfDay(public val hour: Int, public val minute: Int) : Comparable<TimeOfDay> {
    init {
        require(hour in 0..23) { "hour must be 0..23, was $hour" }
        require(minute in 0..59) { "minute must be 0..59, was $minute" }
    }

    public val minutesOfDay: Int get() = hour * 60 + minute

    override fun compareTo(other: TimeOfDay): Int = minutesOfDay.compareTo(other.minutesOfDay)

    /** Zero-padded 24-hour rendering with Latin digits, for stable persistence. */
    public fun toWire(): String = buildString {
        if (hour < 10) append('0')
        append(hour)
        append(':')
        if (minute < 10) append('0')
        append(minute)
    }

    public companion object {
        public fun fromWire(text: String?): TimeOfDay? {
            if (text.isNullOrBlank()) return null
            val parts = text.trim().split(':')
            if (parts.size != 2) return null
            val h = parts[0].toIntOrNull() ?: return null
            val m = parts[1].toIntOrNull() ?: return null
            if (h !in 0..23 || m !in 0..59) return null
            return TimeOfDay(h, m)
        }

        public fun ofMinutes(minutesOfDay: Int): TimeOfDay {
            val normalized = ((minutesOfDay % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
            return TimeOfDay(normalized / 60, normalized % 60)
        }

        public const val MINUTES_PER_DAY: Int = 24 * 60
    }
}

public data class ScheduleWindow(
    public val start: TimeOfDay,
    public val end: TimeOfDay,
) {
    /** True when the window wraps past midnight, e.g. 23:00 -> 06:00. */
    public val crossesMidnight: Boolean get() = end.minutesOfDay < start.minutesOfDay

    /** A window whose start equals its end is treated as always-open, never as zero-length. */
    public val isAlwaysOpen: Boolean get() = start.minutesOfDay == end.minutesOfDay

    /** Window duration in minutes; a full day when start == end. */
    public val durationMinutes: Int
        get() = when {
            isAlwaysOpen -> TimeOfDay.MINUTES_PER_DAY
            crossesMidnight -> TimeOfDay.MINUTES_PER_DAY - start.minutesOfDay + end.minutesOfDay
            else -> end.minutesOfDay - start.minutesOfDay
        }

    /**
     * Whether [now] falls inside the window.
     *
     * Start is inclusive, end is exclusive, so two adjacent windows do not both claim the
     * boundary minute.
     */
    public fun contains(now: TimeOfDay): Boolean {
        if (isAlwaysOpen) return true
        val n = now.minutesOfDay
        return if (crossesMidnight) {
            n >= start.minutesOfDay || n < end.minutesOfDay
        } else {
            n >= start.minutesOfDay && n < end.minutesOfDay
        }
    }

    /**
     * Minutes until the window opens, or 0 when it is already open.
     * Used to schedule the next WorkManager run without polling.
     */
    public fun minutesUntilOpen(now: TimeOfDay): Int {
        if (contains(now)) return 0
        val delta = start.minutesOfDay - now.minutesOfDay
        return if (delta >= 0) delta else delta + TimeOfDay.MINUTES_PER_DAY
    }

    /** Minutes until the window closes, or 0 when it is currently closed. */
    public fun minutesUntilClose(now: TimeOfDay): Int {
        if (!contains(now)) return 0
        if (isAlwaysOpen) return TimeOfDay.MINUTES_PER_DAY
        val delta = end.minutesOfDay - now.minutesOfDay
        return if (delta > 0) delta else delta + TimeOfDay.MINUTES_PER_DAY
    }

    public companion object {
        public val ALWAYS: ScheduleWindow = ScheduleWindow(TimeOfDay(0, 0), TimeOfDay(0, 0))
    }
}

/** Device conditions evaluated against the user's download constraints. */
public data class DeviceConditions(
    public val isUnmeteredNetwork: Boolean,
    public val isCharging: Boolean,
    public val batteryPercent: Int,
    public val freeBytesOnDestination: Long,
    public val timeOfDay: TimeOfDay,
)

/** User-configured constraints from Settings. */
public data class DownloadConstraints(
    public val scheduleEnabled: Boolean,
    public val window: ScheduleWindow,
    public val requiresUnmetered: Boolean,
    public val requiresCharging: Boolean,
    public val pauseOnLowBattery: Boolean,
    public val lowBatteryThresholdPercent: Int,
    public val minimumFreeBytes: Long,
) {
    public companion object {
        public const val DEFAULT_LOW_BATTERY_PERCENT: Int = 15
    }
}

/** Why a download may not start right now. Each maps to a distinct, explainable UI state. */
public enum class ConstraintViolation {
    OUTSIDE_SCHEDULE,
    METERED_NETWORK,
    NOT_CHARGING,
    LOW_BATTERY,
    INSUFFICIENT_STORAGE,
}

public object ConstraintEvaluator {

    /**
     * Returns every unmet constraint, so the UI can explain all of them at once instead of
     * revealing them one frustrating retry at a time.
     */
    public fun evaluate(
        constraints: DownloadConstraints,
        conditions: DeviceConditions,
        requiredBytes: Long,
    ): Set<ConstraintViolation> {
        val violations = LinkedHashSet<ConstraintViolation>()

        if (constraints.scheduleEnabled && !constraints.window.contains(conditions.timeOfDay)) {
            violations += ConstraintViolation.OUTSIDE_SCHEDULE
        }
        if (constraints.requiresUnmetered && !conditions.isUnmeteredNetwork) {
            violations += ConstraintViolation.METERED_NETWORK
        }
        if (constraints.requiresCharging && !conditions.isCharging) {
            violations += ConstraintViolation.NOT_CHARGING
        }
        if (constraints.pauseOnLowBattery &&
            !conditions.isCharging &&
            conditions.batteryPercent < constraints.lowBatteryThresholdPercent
        ) {
            violations += ConstraintViolation.LOW_BATTERY
        }
        // Storage headroom must cover the remaining bytes plus the user's configured reserve.
        if (conditions.freeBytesOnDestination < requiredBytes + constraints.minimumFreeBytes) {
            violations += ConstraintViolation.INSUFFICIENT_STORAGE
        }
        return violations
    }

    public fun canStart(
        constraints: DownloadConstraints,
        conditions: DeviceConditions,
        requiredBytes: Long,
    ): Boolean = evaluate(constraints, conditions, requiredBytes).isEmpty()
}
