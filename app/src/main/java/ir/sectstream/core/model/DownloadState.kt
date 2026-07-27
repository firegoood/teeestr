package ir.sectstream.core.model

/**
 * Pure mirror of the persisted download state machine.
 *
 * The Room layer (ir.sectstream.core.database.DownloadStatus) holds the same states, but this
 * copy is dependency-free so the transition table can be exhaustively executed by
 * tools/verify-logic-core.sh. A test asserts the two enumerations stay in sync by name.
 */
public enum class DownloadState(public val wire: String) {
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

    public val isTerminal: Boolean get() = this == COMPLETED || this == CANCELED
    public val isActive: Boolean get() = this == RESOLVING || this == DOWNLOADING || this == VERIFYING

    public companion object {
        public fun fromWire(value: String?): DownloadState? = entries.firstOrNull { it.wire == value }
    }
}

public object DownloadStateMachine {

    private val ALLOWED: Map<DownloadState, Set<DownloadState>> = mapOf(
        DownloadState.QUEUED to setOf(
            DownloadState.RESOLVING, DownloadState.DOWNLOADING, DownloadState.WAITING_FOR_CONSTRAINTS,
            DownloadState.PAUSED, DownloadState.CANCELED, DownloadState.FAILED,
        ),
        DownloadState.RESOLVING to setOf(
            DownloadState.DOWNLOADING, DownloadState.QUEUED, DownloadState.WAITING_FOR_CONSTRAINTS,
            DownloadState.PAUSED, DownloadState.FAILED, DownloadState.CANCELED,
        ),
        DownloadState.WAITING_FOR_CONSTRAINTS to setOf(
            DownloadState.QUEUED, DownloadState.DOWNLOADING, DownloadState.PAUSED,
            DownloadState.CANCELED, DownloadState.FAILED,
        ),
        DownloadState.DOWNLOADING to setOf(
            DownloadState.VERIFYING, DownloadState.PAUSED, DownloadState.QUEUED,
            DownloadState.WAITING_FOR_CONSTRAINTS, DownloadState.FAILED,
            DownloadState.CANCELED, DownloadState.COMPLETED,
        ),
        DownloadState.PAUSED to setOf(
            DownloadState.QUEUED, DownloadState.DOWNLOADING, DownloadState.CANCELED, DownloadState.FAILED,
        ),
        DownloadState.VERIFYING to setOf(
            DownloadState.COMPLETED, DownloadState.FAILED, DownloadState.QUEUED, DownloadState.CANCELED,
        ),
        DownloadState.FAILED to setOf(DownloadState.QUEUED, DownloadState.CANCELED),
        DownloadState.COMPLETED to emptySet(),
        DownloadState.CANCELED to emptySet(),
    )

    public fun isAllowed(from: DownloadState, to: DownloadState): Boolean = to in (ALLOWED[from] ?: emptySet())

    public fun allowedFrom(from: DownloadState): Set<DownloadState> = ALLOWED[from] ?: emptySet()

    /** User-initiated actions, mapped to their resulting state when currently legal. */
    public fun onPause(current: DownloadState): DownloadState? =
        if (isAllowed(current, DownloadState.PAUSED)) DownloadState.PAUSED else null

    public fun onResume(current: DownloadState): DownloadState? =
        if (current == DownloadState.PAUSED) DownloadState.QUEUED else null

    public fun onCancel(current: DownloadState): DownloadState? =
        if (isAllowed(current, DownloadState.CANCELED)) DownloadState.CANCELED else null

    public fun onRetry(current: DownloadState): DownloadState? =
        if (current == DownloadState.FAILED) DownloadState.QUEUED else null

    /**
     * Cold-start reconciliation: a row left mid-flight by a dead process returns to the queue
     * with its progress intact.
     */
    public fun reconcileAfterProcessDeath(current: DownloadState): DownloadState =
        if (current.isActive) DownloadState.QUEUED else current
}
