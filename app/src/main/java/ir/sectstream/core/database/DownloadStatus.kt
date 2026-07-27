package ir.sectstream.core.database

/**
 * Download lifecycle states and the legal transitions between them.
 *
 * The transition table is data, not scattered `if` statements, so it can be exhaustively tested
 * and so an illegal transition is rejected centrally by the coordinator (ADR 0002).
 */
public enum class DownloadStatus(public val wire: String) {
    QUEUED("Queued"),
    RESOLVING("Resolving"),
    WAITING_FOR_CONSTRAINTS("WaitingForConstraints"),
    DOWNLOADING("Downloading"),
    PAUSED("Paused"),
    VERIFYING("Verifying"),
    COMPLETED("Completed"),
    FAILED("Failed"),
    CANCELED("Canceled"),
    ;

    public val isTerminal: Boolean
        get() = this == COMPLETED || this == CANCELED

    public val isActive: Boolean
        get() = this == RESOLVING || this == DOWNLOADING || this == VERIFYING

    /** States that occupy a slot in the concurrency budget. */
    public val occupiesSlot: Boolean
        get() = isActive

    public companion object {
        public fun fromWire(value: String?): DownloadStatus? =
            entries.firstOrNull { it.wire.equals(value, ignoreCase = false) }
    }
}

public object DownloadTransitions {

    /**
     * Legal transitions. Anything absent here is rejected.
     *
     * FAILED is not terminal: the user may retry, which returns the row to QUEUED while keeping
     * its partial progress and segment checkpoints.
     */
    private val ALLOWED: Map<DownloadStatus, Set<DownloadStatus>> = mapOf(
        DownloadStatus.QUEUED to setOf(
            DownloadStatus.RESOLVING,
            DownloadStatus.DOWNLOADING,
            DownloadStatus.WAITING_FOR_CONSTRAINTS,
            DownloadStatus.PAUSED,
            DownloadStatus.CANCELED,
            DownloadStatus.FAILED,
        ),
        DownloadStatus.RESOLVING to setOf(
            DownloadStatus.DOWNLOADING,
            DownloadStatus.QUEUED,
            DownloadStatus.WAITING_FOR_CONSTRAINTS,
            DownloadStatus.PAUSED,
            DownloadStatus.FAILED,
            DownloadStatus.CANCELED,
        ),
        DownloadStatus.WAITING_FOR_CONSTRAINTS to setOf(
            DownloadStatus.QUEUED,
            DownloadStatus.DOWNLOADING,
            DownloadStatus.PAUSED,
            DownloadStatus.CANCELED,
            DownloadStatus.FAILED,
        ),
        DownloadStatus.DOWNLOADING to setOf(
            DownloadStatus.VERIFYING,
            DownloadStatus.PAUSED,
            DownloadStatus.QUEUED,
            DownloadStatus.WAITING_FOR_CONSTRAINTS,
            DownloadStatus.FAILED,
            DownloadStatus.CANCELED,
            DownloadStatus.COMPLETED,
        ),
        DownloadStatus.PAUSED to setOf(
            DownloadStatus.QUEUED,
            DownloadStatus.DOWNLOADING,
            DownloadStatus.CANCELED,
            DownloadStatus.FAILED,
        ),
        DownloadStatus.VERIFYING to setOf(
            DownloadStatus.COMPLETED,
            DownloadStatus.FAILED,
            DownloadStatus.QUEUED,
            DownloadStatus.CANCELED,
        ),
        // Retry from a failure returns to the queue; progress is preserved.
        DownloadStatus.FAILED to setOf(
            DownloadStatus.QUEUED,
            DownloadStatus.CANCELED,
        ),
        DownloadStatus.COMPLETED to emptySet(),
        DownloadStatus.CANCELED to emptySet(),
    )

    public fun isAllowed(from: DownloadStatus, to: DownloadStatus): Boolean =
        to in (ALLOWED[from] ?: emptySet())

    public fun allowedFrom(from: DownloadStatus): Set<DownloadStatus> = ALLOWED[from] ?: emptySet()

    /**
     * @throws IllegalStateException when the transition is not permitted. Callers are the
     * coordinator only; UI never mutates status directly.
     */
    public fun require(from: DownloadStatus, to: DownloadStatus) {
        check(isAllowed(from, to)) { "illegal download transition: $from -> $to" }
    }
}

/** Safe, non-sensitive error categories persisted with a failed download. Never contains a URL. */
public enum class DownloadErrorCode(public val wire: String) {
    NETWORK("network"),
    TIMEOUT("timeout"),
    RATE_LIMITED("rate_limited"),
    AUTHORIZATION_REQUIRED("authorization_required"),
    LINK_EXPIRED("link_expired"),
    SERVER_ERROR("server_error"),
    CLIENT_ERROR("client_error"),
    RANGE_UNSUPPORTED("range_unsupported"),
    VALIDATOR_CHANGED("validator_changed"),
    INSUFFICIENT_STORAGE("insufficient_storage"),
    DESTINATION_UNAVAILABLE("destination_unavailable"),
    FINALIZATION_FAILED("finalization_failed"),
    CHECKSUM_MISMATCH("checksum_mismatch"),
    LENGTH_MISMATCH("length_mismatch"),
    CANCELED("canceled"),
    UNKNOWN("unknown"),
    ;

    public companion object {
        public fun fromWire(value: String?): DownloadErrorCode =
            entries.firstOrNull { it.wire == value } ?: UNKNOWN
    }
}

/** Segment lifecycle. Kept separate from [DownloadStatus] - segments have no pause of their own. */
public enum class SegmentStatus(public val wire: String) {
    PENDING("Pending"),
    IN_PROGRESS("InProgress"),
    COMPLETED("Completed"),
    FAILED("Failed"),
    ;

    public companion object {
        public fun fromWire(value: String?): SegmentStatus =
            entries.firstOrNull { it.wire == value } ?: PENDING
    }
}
