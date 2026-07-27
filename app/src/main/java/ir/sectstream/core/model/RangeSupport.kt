package ir.sectstream.core.model

/**
 * HTTP Range arithmetic and server-capability decisions for the download engine.
 *
 * This is the code that decides whether a file may be downloaded in parallel segments. Getting
 * it wrong produces silently corrupted media, so every rule from
 * docs/adr/0002-download-execution.md is expressed here as a pure function and unit-tested.
 */

/** Parsed `Content-Range: bytes {start}-{end}/{total}` response header. */
public data class ContentRange(
    public val start: Long,
    public val endInclusive: Long,
    /** Total resource length, or null when the server sent `*`. */
    public val totalLength: Long?,
) {
    public val length: Long get() = endInclusive - start + 1

    public companion object {
        private val PATTERN = Regex("""^\s*bytes\s+(\d{1,19})-(\d{1,19})/(\d{1,19}|\*)\s*$""", RegexOption.IGNORE_CASE)

        /** Parses the header; returns null when absent or malformed. Never throws. */
        public fun parse(header: String?): ContentRange? {
            if (header.isNullOrBlank()) return null
            val match = PATTERN.find(header) ?: return null
            val start = match.groupValues[1].toLongOrNull() ?: return null
            val end = match.groupValues[2].toLongOrNull() ?: return null
            if (end < start) return null
            val totalRaw = match.groupValues[3]
            val total = if (totalRaw == "*") null else totalRaw.toLongOrNull() ?: return null
            if (total != null && end >= total) return null
            return ContentRange(start, end, total)
        }
    }
}

/** Validator used to detect that a resource changed between resume attempts. */
public data class ResourceValidator(
    public val etag: String?,
    public val lastModified: String?,
) {
    public val isPresent: Boolean get() = !etag.isNullOrBlank() || !lastModified.isNullOrBlank()

    /**
     * A weak ETag (`W/"..."`) does not guarantee byte-for-byte equality, so it must not be used
     * to authorise appending to previously downloaded bytes.
     */
    public val isStrong: Boolean get() = !etag.isNullOrBlank() && !etag.trimStart().startsWith("W/")

    /** Value to send in `If-Range`. Prefers a strong ETag, else Last-Modified. */
    public fun ifRangeValue(): String? = when {
        isStrong -> etag
        !lastModified.isNullOrBlank() -> lastModified
        else -> null
    }

    public companion object {
        public val NONE: ResourceValidator = ResourceValidator(null, null)
    }
}

/** Decision about how a transfer may proceed. */
public sealed interface TransferPlan {
    /** Parallel segmented download is safe. */
    public data class Segmented(val totalLength: Long, val segments: List<ByteRange>) : TransferPlan

    /** Single stream; resumable when the server proved Range support. */
    public data class SingleStream(val totalLength: Long?, val resumable: Boolean, val reason: String) : TransferPlan
}

/** A half-open-free, inclusive byte range: both bounds are inclusive, matching HTTP semantics. */
public data class ByteRange(public val start: Long, public val endInclusive: Long) {
    init {
        require(start >= 0) { "start must be >= 0, was $start" }
        require(endInclusive >= start) { "endInclusive ($endInclusive) must be >= start ($start)" }
    }

    public val length: Long get() = endInclusive - start + 1

    public fun header(): String = "bytes=$start-$endInclusive"
}

/** Result of the `Range: bytes=0-0` capability probe. */
public data class RangeProbeResult(
    public val statusCode: Int,
    public val contentRange: ContentRange?,
    public val acceptRangesHeader: String?,
    public val contentLength: Long?,
    public val validator: ResourceValidator,
)

public object RangeSupport {

    /** Minimum bytes per segment; below this, parallelism costs more than it saves. */
    public const val MIN_SEGMENT_BYTES: Long = 1L * 1024 * 1024

    /** Probe request header. A GET is required - HEAD alone is not trustworthy. */
    public const val PROBE_RANGE_HEADER: String = "bytes=0-0"

    /**
     * Decides whether segmented mode is permitted.
     *
     * Segmentation requires ALL of:
     *  - HTTP 206,
     *  - a well-formed `Content-Range` describing exactly the requested first byte,
     *  - a trustworthy total length,
     *  - `Accept-Ranges` not explicitly `none`,
     *  - a strong validator when the server offers any validator at all.
     */
    public fun supportsSegmentation(probe: RangeProbeResult): Boolean {
        if (probe.statusCode != 206) return false
        if (probe.acceptRangesHeader?.trim()?.lowercase() == "none") return false
        val range = probe.contentRange ?: return false
        if (range.start != 0L || range.endInclusive != 0L) return false
        val total = range.totalLength ?: return false
        if (total <= 0L) return false
        // If a validator exists it must be strong; a weak one cannot authorise parallel writes.
        if (probe.validator.isPresent && !probe.validator.isStrong && probe.validator.etag != null) return false
        return true
    }

    /**
     * Builds a transfer plan.
     *
     * @param requestedSegments the user's configured segment count (1..8).
     */
    public fun planTransfer(probe: RangeProbeResult, requestedSegments: Int): TransferPlan {
        if (!supportsSegmentation(probe)) {
            val resumable = probe.statusCode == 206 && probe.contentRange != null
            val reason = when {
                probe.statusCode == 200 -> "server ignored Range and returned 200"
                probe.statusCode != 206 -> "probe returned ${probe.statusCode}"
                probe.contentRange == null -> "missing or malformed Content-Range"
                probe.contentRange.totalLength == null -> "unknown total length"
                else -> "validator not strong enough for parallel writes"
            }
            val total = probe.contentRange?.totalLength ?: probe.contentLength
            return TransferPlan.SingleStream(totalLength = total, resumable = resumable, reason = reason)
        }

        val total = requireNotNull(probe.contentRange?.totalLength)
        val segments = splitIntoSegments(total, requestedSegments)
        return if (segments.size <= 1) {
            TransferPlan.SingleStream(totalLength = total, resumable = true, reason = "file too small to segment")
        } else {
            TransferPlan.Segmented(totalLength = total, segments = segments)
        }
    }

    /**
     * Splits [totalLength] into at most [requestedSegments] contiguous, non-overlapping,
     * gapless inclusive ranges.
     *
     * Guarantees, all unit-tested:
     *  - segments[0].start == 0
     *  - segments[n].start == segments[n-1].endInclusive + 1
     *  - segments.last().endInclusive == totalLength - 1
     *  - sum(lengths) == totalLength
     *  - a 1-byte file yields exactly one range 0..0
     */
    public fun splitIntoSegments(totalLength: Long, requestedSegments: Int): List<ByteRange> {
        require(totalLength >= 0) { "totalLength must be >= 0, was $totalLength" }
        if (totalLength == 0L) return emptyList()

        val requested = requestedSegments.coerceIn(1, MAX_SEGMENTS)
        val byCapacity = (totalLength / MIN_SEGMENT_BYTES).toInt().coerceAtLeast(1)
        val count = minOf(requested, byCapacity).coerceAtLeast(1)
        if (count == 1) return listOf(ByteRange(0, totalLength - 1))

        val base = totalLength / count
        val remainder = totalLength % count
        val ranges = ArrayList<ByteRange>(count)
        var cursor = 0L
        for (index in 0 until count) {
            // Spread the remainder across the first ranges so no byte is lost.
            val size = base + if (index < remainder) 1 else 0
            val end = cursor + size - 1
            ranges += ByteRange(cursor, end)
            cursor = end + 1
        }
        check(cursor == totalLength) { "segment split lost bytes: $cursor != $totalLength" }
        return ranges
    }

    public const val MAX_SEGMENTS: Int = 8

    /**
     * Validates a segment response before a single byte is written.
     *
     * Returns null when acceptable, or a human-readable reason when the response must be
     * rejected. A 200 here means the server ignored Range: the caller must abandon segmented
     * mode and restart as a single stream from byte 0.
     */
    public fun validateSegmentResponse(
        expected: ByteRange,
        statusCode: Int,
        contentRange: ContentRange?,
        expectedTotalLength: Long?,
    ): String? {
        if (statusCode == 200) return "server returned 200 to a Range request (Range ignored)"
        if (statusCode != 206) return "expected 206 but got $statusCode"
        val actual = contentRange ?: return "missing Content-Range on a 206 response"
        if (actual.start != expected.start || actual.endInclusive != expected.endInclusive) {
            return "Content-Range ${actual.start}-${actual.endInclusive} does not match requested " +
                "${expected.start}-${expected.endInclusive}"
        }
        if (expectedTotalLength != null && actual.totalLength != null && actual.totalLength != expectedTotalLength) {
            return "total length changed mid-transfer: ${actual.totalLength} != $expectedTotalLength"
        }
        return null
    }

    /**
     * Decides whether previously downloaded bytes may be appended to.
     *
     * Returns true only when the validator is unchanged. If the resource changed, the caller must
     * discard the temporary data and restart - never append new content to old content.
     */
    public fun canResumeAgainst(previous: ResourceValidator, current: ResourceValidator): Boolean {
        if (!previous.isPresent) {
            // Nothing to compare against: only safe if the server still offers nothing.
            return !current.isPresent
        }
        if (!previous.etag.isNullOrBlank() || !current.etag.isNullOrBlank()) {
            if (previous.etag.isNullOrBlank() || current.etag.isNullOrBlank()) return false
            return previous.etag.trim() == current.etag.trim()
        }
        if (!previous.lastModified.isNullOrBlank() || !current.lastModified.isNullOrBlank()) {
            if (previous.lastModified.isNullOrBlank() || current.lastModified.isNullOrBlank()) return false
            return previous.lastModified.trim() == current.lastModified.trim()
        }
        return true
    }

    /** Range header for resuming a single stream that already has [downloadedBytes] on disk. */
    public fun resumeHeader(downloadedBytes: Long, totalLength: Long?): String? {
        if (downloadedBytes <= 0) return null
        if (totalLength != null && downloadedBytes >= totalLength) return null
        return "bytes=$downloadedBytes-"
    }
}
