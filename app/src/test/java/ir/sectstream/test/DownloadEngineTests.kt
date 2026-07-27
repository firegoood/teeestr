package ir.sectstream.test

import ir.sectstream.core.model.ByteRange
import ir.sectstream.core.model.ConstraintEvaluator
import ir.sectstream.core.model.ConstraintViolation
import ir.sectstream.core.model.ContentRange
import ir.sectstream.core.model.DeviceConditions
import ir.sectstream.core.model.DownloadConstraints
import ir.sectstream.core.model.FailureKind
import ir.sectstream.core.model.RangeProbeResult
import ir.sectstream.core.model.RangeSupport
import ir.sectstream.core.model.ResourceValidator
import ir.sectstream.core.model.RetryDecision
import ir.sectstream.core.model.RetryPolicy
import ir.sectstream.core.model.ScheduleWindow
import ir.sectstream.core.model.TimeOfDay
import ir.sectstream.core.model.TransferPlan
import kotlin.random.Random

private const val MB = 1024L * 1024L

internal val contentRangeTests = suite("ContentRange parsing") {

    test("parses a well-formed header") {
        val range = assertNotNull(ContentRange.parse("bytes 0-1023/146800640"))
        assertEquals(0L, range.start)
        assertEquals(1023L, range.endInclusive)
        assertEquals(146800640L, range.totalLength)
        assertEquals(1024L, range.length)
    }

    test("parses an unknown total length") {
        val range = assertNotNull(ContentRange.parse("bytes 100-199/*"))
        assertNull(range.totalLength)
    }

    test("rejects malformed and impossible headers") {
        assertNull(ContentRange.parse(null))
        assertNull(ContentRange.parse(""))
        assertNull(ContentRange.parse("items 0-1/2"), "wrong unit")
        assertNull(ContentRange.parse("bytes 100-50/200"), "end before start")
        assertNull(ContentRange.parse("bytes 0-200/200"), "end beyond total")
        assertNull(ContentRange.parse("bytes abc-def/200"))
    }
}

internal val segmentationTests = suite("Range segmentation") {

    test("splits evenly and loses no bytes") {
        val total = 100L * MB
        val segments = RangeSupport.splitIntoSegments(total, 4)
        assertEquals(4, segments.size)
        assertEquals(0L, segments.first().start)
        assertEquals(total - 1, segments.last().endInclusive)
        assertEquals(total, segments.sumOf { it.length })
    }

    test("segments are contiguous with no gaps or overlaps") {
        val segments = RangeSupport.splitIntoSegments(1_000_000_007L, 6)
        for (i in 1 until segments.size) {
            assertEquals(
                segments[i - 1].endInclusive + 1,
                segments[i].start,
                "gap or overlap between segment ${i - 1} and $i",
            )
        }
    }

    test("distributes an indivisible remainder without losing bytes") {
        val total = 10L * MB + 3
        val segments = RangeSupport.splitIntoSegments(total, 4)
        assertEquals(total, segments.sumOf { it.length })
        assertEquals(total - 1, segments.last().endInclusive)
    }

    test("a one-byte file yields exactly one range 0..0") {
        val segments = RangeSupport.splitIntoSegments(1, 8)
        assertEquals(1, segments.size)
        assertEquals(0L, segments[0].start)
        assertEquals(0L, segments[0].endInclusive)
        assertEquals(1L, segments[0].length)
    }

    test("a zero-byte file yields no ranges") {
        assertEquals(0, RangeSupport.splitIntoSegments(0, 4).size)
    }

    test("small files are not over-segmented") {
        // 2 MB with 8 requested segments must not create 8 tiny requests.
        val segments = RangeSupport.splitIntoSegments(2 * MB, 8)
        assertTrue(segments.size <= 2, "expected <= 2 segments, got ${segments.size}")
        assertEquals(2 * MB, segments.sumOf { it.length })
    }

    test("segment count is clamped to the supported maximum") {
        val segments = RangeSupport.splitIntoSegments(500 * MB, 999)
        assertTrue(segments.size <= RangeSupport.MAX_SEGMENTS)
    }

    test("byte range rejects impossible bounds") {
        assertThrows<IllegalArgumentException> { ByteRange(10, 5) }
        assertThrows<IllegalArgumentException> { ByteRange(-1, 5) }
    }

    test("range header is well formed") {
        assertEquals("bytes=0-1023", ByteRange(0, 1023).header())
    }
}

internal val capabilityProbeTests = suite("Server capability probing") {

    fun probe(
        status: Int,
        contentRange: String?,
        acceptRanges: String? = "bytes",
        validator: ResourceValidator = ResourceValidator("\"abc\"", null),
    ) = RangeProbeResult(
        statusCode = status,
        contentRange = ContentRange.parse(contentRange),
        acceptRangesHeader = acceptRanges,
        contentLength = 1L,
        validator = validator,
    )

    test("accepts a correct 206 probe") {
        assertTrue(RangeSupport.supportsSegmentation(probe(206, "bytes 0-0/104857600")))
    }

    test("rejects a 200 response - the server ignored Range") {
        assertFalse(RangeSupport.supportsSegmentation(probe(200, null)))
    }

    test("rejects a 206 without Content-Range") {
        assertFalse(RangeSupport.supportsSegmentation(probe(206, null)))
    }

    test("rejects an unknown total length") {
        assertFalse(RangeSupport.supportsSegmentation(probe(206, "bytes 0-0/*")))
    }

    test("rejects Accept-Ranges: none") {
        assertFalse(RangeSupport.supportsSegmentation(probe(206, "bytes 0-0/1000", acceptRanges = "none")))
    }

    test("rejects a weak validator for parallel writes") {
        val weak = ResourceValidator("W/\"abc\"", null)
        assertFalse(RangeSupport.supportsSegmentation(probe(206, "bytes 0-0/104857600", validator = weak)))
    }

    test("accepts no validator at all when the server offers none") {
        val none = ResourceValidator.NONE
        assertTrue(RangeSupport.supportsSegmentation(probe(206, "bytes 0-0/104857600", validator = none)))
    }

    test("plans a segmented transfer for a capable server") {
        val plan = RangeSupport.planTransfer(probe(206, "bytes 0-0/${100 * MB}"), requestedSegments = 4)
        val segmented = assertNotNull(plan as? TransferPlan.Segmented)
        assertEquals(4, segmented.segments.size)
        assertEquals(100 * MB, segmented.totalLength)
    }

    test("falls back to single stream when the server returns 200") {
        val plan = RangeSupport.planTransfer(probe(200, null), requestedSegments = 4)
        val single = assertNotNull(plan as? TransferPlan.SingleStream)
        assertFalse(single.resumable)
        assertContains(single.reason, "200")
    }
}

internal val segmentValidationTests = suite("Segment response validation") {

    val expected = ByteRange(1024, 2047)

    test("accepts an exact matching 206") {
        assertNull(
            RangeSupport.validateSegmentResponse(expected, 206, ContentRange.parse("bytes 1024-2047/8192"), 8192),
        )
    }

    test("rejects a 200 so a range-ignorant server cannot corrupt the file") {
        val reason = assertNotNull(RangeSupport.validateSegmentResponse(expected, 200, null, 8192))
        assertContains(reason, "200")
    }

    test("rejects a mismatched Content-Range") {
        val reason = assertNotNull(
            RangeSupport.validateSegmentResponse(expected, 206, ContentRange.parse("bytes 0-1023/8192"), 8192),
        )
        assertContains(reason, "does not match")
    }

    test("rejects a 206 with no Content-Range") {
        assertNotNull(RangeSupport.validateSegmentResponse(expected, 206, null, 8192))
    }

    test("rejects a total length that changed mid-transfer") {
        val reason = assertNotNull(
            RangeSupport.validateSegmentResponse(expected, 206, ContentRange.parse("bytes 1024-2047/9999"), 8192),
        )
        assertContains(reason, "total length changed")
    }

    test("rejects unexpected status codes") {
        assertNotNull(RangeSupport.validateSegmentResponse(expected, 416, null, 8192))
    }
}

internal val validatorResumeTests = suite("Validator-aware resume") {

    test("allows resume when the etag is unchanged") {
        assertTrue(
            RangeSupport.canResumeAgainst(ResourceValidator("\"v1\"", null), ResourceValidator("\"v1\"", null)),
        )
    }

    test("blocks resume when the etag changed - never append new to old") {
        assertFalse(
            RangeSupport.canResumeAgainst(ResourceValidator("\"v1\"", null), ResourceValidator("\"v2\"", null)),
        )
    }

    test("blocks resume when a validator disappeared") {
        assertFalse(RangeSupport.canResumeAgainst(ResourceValidator("\"v1\"", null), ResourceValidator.NONE))
    }

    test("blocks resume when a validator appeared") {
        assertFalse(RangeSupport.canResumeAgainst(ResourceValidator.NONE, ResourceValidator("\"v1\"", null)))
    }

    test("falls back to last-modified when no etag exists") {
        val a = ResourceValidator(null, "Sun, 06 Nov 1994 08:49:37 GMT")
        assertTrue(RangeSupport.canResumeAgainst(a, a))
        assertFalse(RangeSupport.canResumeAgainst(a, ResourceValidator(null, "Mon, 07 Nov 1994 08:49:37 GMT")))
    }

    test("if-range prefers a strong etag over last-modified") {
        val v = ResourceValidator("\"strong\"", "Sun, 06 Nov 1994 08:49:37 GMT")
        assertEquals("\"strong\"", v.ifRangeValue())
        val weak = ResourceValidator("W/\"weak\"", "Sun, 06 Nov 1994 08:49:37 GMT")
        assertEquals("Sun, 06 Nov 1994 08:49:37 GMT", weak.ifRangeValue())
    }

    test("resume header is omitted when nothing is downloaded or file is complete") {
        assertNull(RangeSupport.resumeHeader(0, 100))
        assertNull(RangeSupport.resumeHeader(100, 100))
        assertEquals("bytes=50-", RangeSupport.resumeHeader(50, 100))
    }
}

internal val retryPolicyTests = suite("Retry policy and backoff") {

    val policy = RetryPolicy()

    test("retries transient failures") {
        listOf(
            FailureKind.TIMEOUT,
            FailureKind.CONNECTION_DROPPED,
            FailureKind.HTTP_408,
            FailureKind.HTTP_429,
            FailureKind.HTTP_5XX,
        ).forEach { kind ->
            val decision = policy.decide(kind, attempt = 1)
            assertTrue(decision is RetryDecision.Retry, "expected retry for $kind, got $decision")
        }
    }

    test("never blanket-retries general 4xx") {
        val decision = policy.decide(FailureKind.HTTP_4XX_OTHER, attempt = 1)
        assertTrue(decision is RetryDecision.Fail, "got $decision")
    }

    test("401/403/410 refresh the link once then stop") {
        val first = policy.decide(FailureKind.HTTP_401_403, attempt = 1, linkRefreshesUsed = 0)
        assertTrue(first is RetryDecision.RefreshLinkThenRetry, "got $first")

        val second = policy.decide(FailureKind.HTTP_401_403, attempt = 2, linkRefreshesUsed = 1)
        assertTrue(second is RetryDecision.Fail, "got $second")

        val gone = policy.decide(FailureKind.HTTP_410, attempt = 1, linkRefreshesUsed = 0)
        assertTrue(gone is RetryDecision.RefreshLinkThenRetry, "got $gone")
    }

    test("gives up after max attempts") {
        val decision = policy.decide(FailureKind.TIMEOUT, attempt = policy.maxAttempts)
        assertTrue(decision is RetryDecision.Fail, "got $decision")
    }

    test("insufficient storage is not retried") {
        assertTrue(policy.decide(FailureKind.INSUFFICIENT_STORAGE, 1) is RetryDecision.Fail)
    }

    test("cancellation is never retried") {
        assertTrue(policy.decide(FailureKind.CANCELED, 1) is RetryDecision.Fail)
    }

    test("respects Retry-After over computed backoff") {
        val decision = policy.decide(FailureKind.HTTP_429, attempt = 1, retryAfterMillis = 7_000)
        val retry = assertNotNull(decision as? RetryDecision.Retry)
        assertEquals(7_000L, retry.delayMillis)
    }

    test("backoff grows exponentially and is capped") {
        val noJitter = RetryPolicy(jitterFactor = 0.0, baseDelayMillis = 1_000, maxDelayMillis = 60_000)
        assertEquals(1_000L, noJitter.backoffWithJitter(1))
        assertEquals(2_000L, noJitter.backoffWithJitter(2))
        assertEquals(4_000L, noJitter.backoffWithJitter(3))
        assertEquals(60_000L, noJitter.backoffWithJitter(20), "must clamp")
    }

    test("jitter actually varies the delay and stays in range") {
        val jittered = RetryPolicy(jitterFactor = 0.3, baseDelayMillis = 1_000)
        val random = Random(42)
        val samples = (1..40).map { jittered.backoffWithJitter(4, random) }
        assertTrue(samples.toSet().size > 1, "jitter produced identical values")
        val expected = 8_000.0
        samples.forEach {
            assertTrue(
                it in (expected * 0.7).toLong()..(expected * 1.3).toLong(),
                "sample $it outside jitter band",
            )
        }
    }

    test("parses Retry-After in delta-seconds") {
        assertEquals(120_000L, RetryPolicy.parseRetryAfter("120", nowEpochMillis = 0))
        assertNull(RetryPolicy.parseRetryAfter("-5", nowEpochMillis = 0))
        assertNull(RetryPolicy.parseRetryAfter(null, nowEpochMillis = 0))
        assertNull(RetryPolicy.parseRetryAfter("not-a-date", nowEpochMillis = 0))
    }

    test("parses Retry-After as an HTTP date") {
        // Sun, 06 Nov 1994 08:49:37 GMT == 784111777 seconds since epoch.
        val target = 784_111_777_000L
        assertEquals(60_000L, RetryPolicy.parseRetryAfter("Sun, 06 Nov 1994 08:49:37 GMT", target - 60_000))
        assertEquals(0L, RetryPolicy.parseRetryAfter("Sun, 06 Nov 1994 08:49:37 GMT", target + 5_000), "past dates clamp to 0")
    }

    test("rejects an invalid policy configuration at construction") {
        assertThrows<IllegalArgumentException> { RetryPolicy(maxAttempts = 0) }
        assertThrows<IllegalArgumentException> { RetryPolicy(jitterFactor = 2.0) }
        assertThrows<IllegalArgumentException> { RetryPolicy(baseDelayMillis = 5_000, maxDelayMillis = 1_000) }
    }
}

internal val scheduleTests = suite("Scheduling windows") {

    test("a normal daytime window") {
        val window = ScheduleWindow(TimeOfDay(9, 0), TimeOfDay(17, 0))
        assertFalse(window.crossesMidnight)
        assertTrue(window.contains(TimeOfDay(9, 0)), "start is inclusive")
        assertTrue(window.contains(TimeOfDay(12, 30)))
        assertFalse(window.contains(TimeOfDay(17, 0)), "end is exclusive")
        assertFalse(window.contains(TimeOfDay(8, 59)))
        assertEquals(480, window.durationMinutes)
    }

    test("an overnight window crossing midnight") {
        val window = ScheduleWindow(TimeOfDay(23, 0), TimeOfDay(6, 0))
        assertTrue(window.crossesMidnight)
        assertTrue(window.contains(TimeOfDay(23, 30)), "just after start")
        assertTrue(window.contains(TimeOfDay(0, 0)), "midnight itself")
        assertTrue(window.contains(TimeOfDay(3, 0)), "small hours")
        assertTrue(window.contains(TimeOfDay(5, 59)))
        assertFalse(window.contains(TimeOfDay(6, 0)), "end exclusive")
        assertFalse(window.contains(TimeOfDay(12, 0)), "midday is outside")
        assertEquals(420, window.durationMinutes)
    }

    test("start equal to end means always open, not zero-length") {
        val window = ScheduleWindow(TimeOfDay(3, 0), TimeOfDay(3, 0))
        assertTrue(window.isAlwaysOpen)
        assertTrue(window.contains(TimeOfDay(3, 0)))
        assertTrue(window.contains(TimeOfDay(15, 0)))
        assertEquals(1440, window.durationMinutes)
    }

    test("minutes until open handles wrap-around") {
        val window = ScheduleWindow(TimeOfDay(23, 0), TimeOfDay(6, 0))
        assertEquals(0, window.minutesUntilOpen(TimeOfDay(23, 30)), "already open")
        assertEquals(60, window.minutesUntilOpen(TimeOfDay(22, 0)))
        assertEquals(11 * 60, window.minutesUntilOpen(TimeOfDay(12, 0)))
    }

    test("minutes until close handles wrap-around") {
        val window = ScheduleWindow(TimeOfDay(23, 0), TimeOfDay(6, 0))
        assertEquals(7 * 60, window.minutesUntilClose(TimeOfDay(23, 0)))
        assertEquals(6 * 60, window.minutesUntilClose(TimeOfDay(0, 0)))
        assertEquals(0, window.minutesUntilClose(TimeOfDay(12, 0)), "closed now")
    }

    test("time of day round-trips through persistence") {
        assertEquals("09:05", TimeOfDay(9, 5).toWire())
        assertEquals(TimeOfDay(9, 5), TimeOfDay.fromWire("09:05"))
        assertEquals(TimeOfDay(23, 59), TimeOfDay.fromWire("23:59"))
        assertNull(TimeOfDay.fromWire("24:00"), "invalid hour rejected")
        assertNull(TimeOfDay.fromWire("12:60"), "invalid minute rejected")
        assertNull(TimeOfDay.fromWire("nonsense"))
        assertNull(TimeOfDay.fromWire(null))
    }

    test("rejects impossible times at construction") {
        assertThrows<IllegalArgumentException> { TimeOfDay(24, 0) }
        assertThrows<IllegalArgumentException> { TimeOfDay(0, 60) }
        assertThrows<IllegalArgumentException> { TimeOfDay(-1, 0) }
    }
}

internal val constraintTests = suite("Download constraints") {

    val constraints = DownloadConstraints(
        scheduleEnabled = true,
        window = ScheduleWindow(TimeOfDay(23, 0), TimeOfDay(6, 0)),
        requiresUnmetered = true,
        requiresCharging = true,
        pauseOnLowBattery = true,
        lowBatteryThresholdPercent = 15,
        minimumFreeBytes = 500 * MB,
    )

    val goodConditions = DeviceConditions(
        isUnmeteredNetwork = true,
        isCharging = true,
        batteryPercent = 90,
        freeBytesOnDestination = 10_000 * MB,
        timeOfDay = TimeOfDay(1, 0),
    )

    test("all constraints satisfied") {
        assertTrue(ConstraintEvaluator.canStart(constraints, goodConditions, requiredBytes = 700 * MB))
    }

    test("reports every violation at once, not one at a time") {
        val bad = DeviceConditions(
            isUnmeteredNetwork = false,
            isCharging = false,
            batteryPercent = 5,
            freeBytesOnDestination = 10 * MB,
            timeOfDay = TimeOfDay(12, 0),
        )
        val violations = ConstraintEvaluator.evaluate(constraints, bad, requiredBytes = 700 * MB)
        assertTrue(violations.contains(ConstraintViolation.OUTSIDE_SCHEDULE))
        assertTrue(violations.contains(ConstraintViolation.METERED_NETWORK))
        assertTrue(violations.contains(ConstraintViolation.NOT_CHARGING))
        assertTrue(violations.contains(ConstraintViolation.LOW_BATTERY))
        assertTrue(violations.contains(ConstraintViolation.INSUFFICIENT_STORAGE))
        assertEquals(5, violations.size)
    }

    test("storage check accounts for the configured reserve") {
        val tight = goodConditions.copy(freeBytesOnDestination = 800 * MB)
        // 700MB needed + 500MB reserve = 1200MB required, only 800MB free.
        val violations = ConstraintEvaluator.evaluate(constraints, tight, requiredBytes = 700 * MB)
        assertTrue(violations.contains(ConstraintViolation.INSUFFICIENT_STORAGE))
    }

    test("low battery is ignored while charging") {
        val chargingLow = goodConditions.copy(batteryPercent = 5, isCharging = true)
        val violations = ConstraintEvaluator.evaluate(constraints, chargingLow, requiredBytes = 1 * MB)
        assertFalse(violations.contains(ConstraintViolation.LOW_BATTERY))
    }

    test("disabled schedule ignores the time window") {
        val relaxed = constraints.copy(scheduleEnabled = false)
        val midday = goodConditions.copy(timeOfDay = TimeOfDay(12, 0))
        assertTrue(ConstraintEvaluator.canStart(relaxed, midday, requiredBytes = 1 * MB))
    }
}
