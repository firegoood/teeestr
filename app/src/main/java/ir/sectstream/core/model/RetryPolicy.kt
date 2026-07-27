package ir.sectstream.core.model

import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

/**
 * Retry classification and backoff for network and download failures.
 *
 * Rules encoded here, from the brief:
 *  - retry only transient, idempotent failures,
 *  - never blanket-retry 4xx,
 *  - respect `Retry-After`,
 *  - exponential backoff **with jitter**,
 *  - 401/403/410 mean "refresh the temporary link once, then retry once".
 */

public sealed interface RetryDecision {
    /** Wait [delayMillis] and try again. */
    public data class Retry(val delayMillis: Long, val attempt: Int) : RetryDecision

    /** Refresh the temporary source link, then retry. Permitted once per download by policy. */
    public data class RefreshLinkThenRetry(val delayMillis: Long) : RetryDecision

    /** Give up. [reason] is safe for display and contains no URLs. */
    public data class Fail(val reason: String) : RetryDecision
}

/** Failure categories the engine distinguishes. */
public enum class FailureKind {
    TIMEOUT,
    CONNECTION_DROPPED,
    HTTP_408,
    HTTP_429,
    HTTP_5XX,
    HTTP_401_403,
    HTTP_410,
    HTTP_4XX_OTHER,
    INSUFFICIENT_STORAGE,
    VALIDATOR_CHANGED,
    RANGE_IGNORED,
    CANCELED,
    UNKNOWN,
    ;

    public companion object {
        /** Maps an HTTP status code to a failure kind. */
        public fun fromStatus(status: Int): FailureKind = when {
            status == 408 -> HTTP_408
            status == 429 -> HTTP_429
            status == 401 || status == 403 -> HTTP_401_403
            status == 410 -> HTTP_410
            status in 500..599 -> HTTP_5XX
            status in 400..499 -> HTTP_4XX_OTHER
            else -> UNKNOWN
        }
    }
}

public data class RetryPolicy(
    public val maxAttempts: Int = 5,
    public val baseDelayMillis: Long = 1_000,
    public val maxDelayMillis: Long = 60_000,
    /** Jitter fraction applied to the computed delay, 0.0..1.0. */
    public val jitterFactor: Double = 0.3,
    /** How many times a single download may refresh its temporary link. */
    public val maxLinkRefreshes: Int = 1,
) {
    init {
        require(maxAttempts >= 1) { "maxAttempts must be >= 1" }
        require(baseDelayMillis > 0) { "baseDelayMillis must be > 0" }
        require(maxDelayMillis >= baseDelayMillis) { "maxDelayMillis must be >= baseDelayMillis" }
        require(jitterFactor in 0.0..1.0) { "jitterFactor must be in 0.0..1.0" }
    }

    /**
     * @param attempt 1-based count of attempts already made.
     * @param retryAfterMillis parsed `Retry-After`, when the server sent one.
     * @param linkRefreshesUsed how many link refreshes this download has already consumed.
     */
    public fun decide(
        kind: FailureKind,
        attempt: Int,
        retryAfterMillis: Long? = null,
        linkRefreshesUsed: Int = 0,
        random: Random = Random.Default,
    ): RetryDecision {
        if (kind == FailureKind.CANCELED) return RetryDecision.Fail("لغو شد")

        // Non-retryable regardless of attempt count.
        when (kind) {
            FailureKind.HTTP_4XX_OTHER -> return RetryDecision.Fail("خطای درخواست (۴xx)")
            FailureKind.INSUFFICIENT_STORAGE -> return RetryDecision.Fail("فضای ذخیره‌سازی کافی نیست")
            else -> Unit
        }

        // Expired/forbidden link: refresh once, then treat as exhausted.
        if (kind == FailureKind.HTTP_401_403 || kind == FailureKind.HTTP_410) {
            return if (linkRefreshesUsed < maxLinkRefreshes) {
                RetryDecision.RefreshLinkThenRetry(delayMillis = retryAfterMillis ?: 0L)
            } else {
                RetryDecision.Fail("لینک منقضی شده است و تازه‌سازی مجدد مجاز نیست")
            }
        }

        if (attempt >= maxAttempts) {
            return RetryDecision.Fail("تلاش‌های مجاز به پایان رسید")
        }

        val delay = retryAfterMillis?.coerceAtMost(maxDelayMillis)
            ?: backoffWithJitter(attempt, random)
        return RetryDecision.Retry(delayMillis = delay, attempt = attempt + 1)
    }

    /** Exponential backoff with full-range jitter, clamped to [maxDelayMillis]. */
    public fun backoffWithJitter(attempt: Int, random: Random = Random.Default): Long {
        val exponential = baseDelayMillis * 2.0.pow((attempt - 1).coerceAtLeast(0))
        val capped = min(exponential, maxDelayMillis.toDouble())
        if (jitterFactor == 0.0) return capped.toLong()
        val jitterRange = capped * jitterFactor
        val offset = random.nextDouble(-jitterRange, jitterRange)
        return (capped + offset).toLong().coerceIn(0L, maxDelayMillis)
    }

    public companion object {
        /**
         * Parses `Retry-After`, which may be delta-seconds or an HTTP date.
         *
         * @param nowEpochMillis current time, injected for testability.
         * @return delay in milliseconds, or null when the header is absent/unparseable.
         */
        public fun parseRetryAfter(header: String?, nowEpochMillis: Long): Long? {
            if (header.isNullOrBlank()) return null
            val trimmed = header.trim()
            trimmed.toLongOrNull()?.let { seconds ->
                return if (seconds < 0) null else seconds * 1_000
            }
            val dateMillis = HttpDate.parseOrNull(trimmed) ?: return null
            val delta = dateMillis - nowEpochMillis
            return if (delta <= 0) 0L else delta
        }
    }
}

/**
 * Minimal RFC 7231 HTTP-date parser for the three legal formats.
 * Dependency-free so it stays inside the verified logic core.
 */
public object HttpDate {

    private val MONTHS = listOf(
        "jan", "feb", "mar", "apr", "may", "jun",
        "jul", "aug", "sep", "oct", "nov", "dec",
    )

    // Sun, 06 Nov 1994 08:49:37 GMT
    private val IMF_FIXDATE = Regex(
        """^[A-Za-z]{3},\s+(\d{2})\s+([A-Za-z]{3})\s+(\d{4})\s+(\d{2}):(\d{2}):(\d{2})\s+GMT$""",
    )

    // Sunday, 06-Nov-94 08:49:37 GMT
    private val RFC850 = Regex(
        """^[A-Za-z]+,\s+(\d{2})-([A-Za-z]{3})-(\d{2})\s+(\d{2}):(\d{2}):(\d{2})\s+GMT$""",
    )

    // Sun Nov  6 08:49:37 1994
    private val ASCTIME = Regex(
        """^[A-Za-z]{3}\s+([A-Za-z]{3})\s+(\d{1,2})\s+(\d{2}):(\d{2}):(\d{2})\s+(\d{4})$""",
    )

    public fun parseOrNull(text: String): Long? {
        IMF_FIXDATE.find(text)?.let { m ->
            return toEpochMillis(
                year = m.groupValues[3].toInt(),
                month = monthIndex(m.groupValues[2]) ?: return null,
                day = m.groupValues[1].toInt(),
                hour = m.groupValues[4].toInt(),
                minute = m.groupValues[5].toInt(),
                second = m.groupValues[6].toInt(),
            )
        }
        RFC850.find(text)?.let { m ->
            val twoDigit = m.groupValues[3].toInt()
            // RFC 6265-style windowing for 2-digit years.
            val year = if (twoDigit >= 70) 1900 + twoDigit else 2000 + twoDigit
            return toEpochMillis(
                year = year,
                month = monthIndex(m.groupValues[2]) ?: return null,
                day = m.groupValues[1].toInt(),
                hour = m.groupValues[4].toInt(),
                minute = m.groupValues[5].toInt(),
                second = m.groupValues[6].toInt(),
            )
        }
        ASCTIME.find(text)?.let { m ->
            return toEpochMillis(
                year = m.groupValues[6].toInt(),
                month = monthIndex(m.groupValues[1]) ?: return null,
                day = m.groupValues[2].toInt(),
                hour = m.groupValues[3].toInt(),
                minute = m.groupValues[4].toInt(),
                second = m.groupValues[5].toInt(),
            )
        }
        return null
    }

    private fun monthIndex(name: String): Int? =
        MONTHS.indexOf(name.lowercase()).takeIf { it >= 0 }

    /** Days-from-civil algorithm (Howard Hinnant), valid for the proleptic Gregorian calendar. */
    internal fun toEpochMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int): Long {
        val y = if (month <= 1) year - 1 else year
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val mp = (month + 10) % 12
        val doy = (153 * mp + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        val days = era.toLong() * 146_097 + doe - 719_468
        return ((days * 86_400) + hour * 3_600 + minute * 60 + second) * 1_000
    }
}
