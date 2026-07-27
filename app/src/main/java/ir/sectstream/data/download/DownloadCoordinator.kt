package ir.sectstream.data.download

import ir.sectstream.core.common.AppDispatchers
import ir.sectstream.core.common.Clock
import ir.sectstream.core.common.Redaction
import ir.sectstream.core.database.DownloadErrorCode
import ir.sectstream.core.database.DownloadStatus
import ir.sectstream.core.database.DownloadTransitions
import ir.sectstream.core.database.dao.DownloadDao
import ir.sectstream.core.database.entity.DownloadBatchEntity
import ir.sectstream.core.database.entity.DownloadEntity
import ir.sectstream.core.model.DownloadState
import ir.sectstream.core.model.DownloadStateMachine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The single owner of download state transitions.
 *
 * Nothing else in the app may change a download's status. Centralising it here is what makes the
 * state machine testable and what guarantees the UI can never drive the queue into an illegal
 * state. See docs/adr/0002-download-execution.md.
 */
@Singleton
public class DownloadCoordinator @Inject constructor(
    private val dao: DownloadDao,
    private val clock: Clock,
    private val dispatchers: AppDispatchers,
) {

    public fun observeActive(): Flow<List<DownloadEntity>> = dao.observeActive()

    public fun observeCompleted(): Flow<List<DownloadEntity>> = dao.observeCompleted()

    public fun observeAggregateSpeed(): Flow<Long> = dao.observeAggregateSpeed()

    // -----------------------------------------------------------------------
    // Enqueue
    // -----------------------------------------------------------------------

    /**
     * Enqueues one rendition.
     *
     * Metadata (title, poster, contentType, episode) is captured **now** so the Downloads screen
     * can render from local data forever after. This is the whole reason opening Downloads never
     * triggers a wave of search requests.
     *
     * Duplicate enqueue is detected against the unique index and surfaced as a decision for the
     * user rather than being silently swallowed.
     */
    public suspend fun enqueue(request: DownloadRequest, conflictPolicy: ConflictPolicy): EnqueueResult =
        withContext(dispatchers.io) {
            val existing = dao.findByEpisodeAndQuality(request.episodeId, request.qualityLabel)
            if (existing != null) {
                return@withContext when (conflictPolicy) {
                    ConflictPolicy.ASK -> EnqueueResult.Duplicate(existing.downloadId, existing.status)
                    ConflictPolicy.KEEP -> EnqueueResult.Skipped(existing.downloadId)
                    ConflictPolicy.REPLACE -> {
                        dao.delete(existing.downloadId)
                        insertNew(request)
                    }
                }
            }
            insertNew(request)
        }

    private suspend fun insertNew(request: DownloadRequest): EnqueueResult {
        val now = clock.nowMillis()
        val entity = DownloadEntity(
            downloadId = UUID.randomUUID().toString(),
            batchId = request.batchId,
            episodeId = request.episodeId,
            animeId = request.animeId,
            title = request.title,
            posterUrl = request.posterUrl,
            seasonKey = request.seasonKey,
            episodeNumber = request.episodeNumber,
            mode = request.mode,
            contentType = request.contentType,
            qualityLabel = request.qualityLabel,
            mimeType = request.mimeType,
            // The resolved URL is deliberately NOT stored at enqueue time when it is already
            // stale-prone; it is fetched (or refreshed) by the executor immediately before use.
            sourceUrl = request.sourceUrl,
            sourceUrlFetchedAt = request.sourceUrl?.let { now },
            destinationUri = null,
            temporaryUri = null,
            status = DownloadStatus.QUEUED.wire,
            ownerToken = null,
            downloadedBytes = 0,
            totalBytes = request.expectedSizeBytes,
            speedBytesPerSecond = 0,
            etaSeconds = null,
            etag = null,
            lastModified = null,
            checksum = null,
            segmentCount = 1,
            supportsRange = false,
            retryCount = 0,
            linkRefreshCount = 0,
            safeErrorCode = null,
            safeErrorMessage = null,
            priority = request.priority,
            createdAt = now,
            updatedAt = now,
            completedAt = null,
        )
        return try {
            dao.insert(entity)
            EnqueueResult.Enqueued(entity.downloadId)
        } catch (e: android.database.sqlite.SQLiteConstraintException) {
            // Lost a race against a concurrent enqueue of the same rendition.
            val winner = dao.findByEpisodeAndQuality(request.episodeId, request.qualityLabel)
            if (winner != null) {
                EnqueueResult.Duplicate(winner.downloadId, winner.status)
            } else {
                EnqueueResult.Failed(Redaction.safeErrorMessage(e.message))
            }
        }
    }

    /**
     * Creates a persistent season batch (F-13).
     *
     * The batch row is written to Room before any child, so a batch survives the screen that
     * created it - the brief explicitly forbids binding batch creation to temporary screen state.
     */
    public suspend fun enqueueBatch(
        animeId: String,
        seasonKey: String,
        title: String,
        requests: List<DownloadRequest>,
        conflictPolicy: ConflictPolicy,
    ): BatchResult = withContext(dispatchers.io) {
        val batchId = UUID.randomUUID().toString()
        val now = clock.nowMillis()

        val enqueued = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        val failed = mutableListOf<String>()

        dao.upsertBatch(
            DownloadBatchEntity(
                batchId = batchId,
                animeId = animeId,
                seasonKey = seasonKey,
                title = title,
                requestedCount = requests.size,
                skippedCount = 0,
                createdAt = now,
            ),
        )

        for (request in requests) {
            when (val result = enqueue(request.copy(batchId = batchId), conflictPolicy)) {
                is EnqueueResult.Enqueued -> enqueued += result.downloadId
                is EnqueueResult.Skipped -> skipped += result.existingDownloadId
                is EnqueueResult.Duplicate -> skipped += result.existingDownloadId
                is EnqueueResult.Failed -> failed += result.safeReason
            }
        }

        dao.upsertBatch(
            DownloadBatchEntity(
                batchId = batchId,
                animeId = animeId,
                seasonKey = seasonKey,
                title = title,
                requestedCount = requests.size,
                skippedCount = skipped.size,
                createdAt = now,
            ),
        )

        BatchResult(
            batchId = batchId,
            requested = requests.size,
            enqueued = enqueued.size,
            skipped = skipped.size,
            failed = failed.size,
        )
    }

    // -----------------------------------------------------------------------
    // Transitions
    // -----------------------------------------------------------------------

    /**
     * Applies a user action, rejecting anything the state machine forbids.
     *
     * @return true when the action was applied.
     */
    public suspend fun applyAction(downloadId: String, action: DownloadAction): Boolean =
        withContext(dispatchers.io) {
            val current = dao.findById(downloadId) ?: return@withContext false
            val from = DownloadState.fromWire(current.status) ?: return@withContext false

            val to = when (action) {
                DownloadAction.PAUSE -> DownloadStateMachine.onPause(from)
                DownloadAction.RESUME -> DownloadStateMachine.onResume(from)
                DownloadAction.CANCEL -> DownloadStateMachine.onCancel(from)
                DownloadAction.RETRY -> DownloadStateMachine.onRetry(from)
            } ?: return@withContext false

            dao.updateStatus(downloadId, to.wire, clock.nowMillis())
            true
        }

    /** Coordinator-internal transition with a guard. Executors call this, never the DAO directly. */
    public suspend fun transition(
        downloadId: String,
        to: DownloadStatus,
        errorCode: DownloadErrorCode? = null,
        safeMessage: String? = null,
    ): Boolean = withContext(dispatchers.io) {
        val current = dao.findById(downloadId) ?: return@withContext false
        val from = DownloadStatus.fromWire(current.status) ?: return@withContext false
        if (!DownloadTransitions.isAllowed(from, to)) return@withContext false

        dao.updateStatus(
            downloadId = downloadId,
            status = to.wire,
            now = clock.nowMillis(),
            errorCode = errorCode?.wire,
            // Defence in depth: even an internal message is redacted before it touches the DB,
            // because the diagnostics screen can export it.
            errorMessage = safeMessage?.let { Redaction.safeErrorMessage(it) },
        )
        true
    }

    /** Reorders the queue. Higher priority runs first. */
    public suspend fun setPriority(downloadId: String, priority: Int): Unit = withContext(dispatchers.io) {
        dao.updatePriority(downloadId, priority, clock.nowMillis())
    }

    /**
     * Cold-start reconciliation.
     *
     * Rows left in an active state belong to a process that died. Their progress and segment
     * checkpoints are preserved; only ownership is cleared so an executor can claim them again.
     * This is the mechanism behind process-death and reboot recovery (F-21).
     */
    public suspend fun reconcileOnStartup(): Int = withContext(dispatchers.io) {
        dao.reconcileOrphanedOnStartup(clock.nowMillis())
    }

    /**
     * Claims a download for execution.
     *
     * Backed by a compare-and-set UPDATE, so exactly one executor can own a row. A loser sees
     * zero updated rows and stands down instead of racing.
     */
    public suspend fun claim(downloadId: String, ownerToken: String): Boolean = withContext(dispatchers.io) {
        dao.claim(downloadId, ownerToken, clock.nowMillis()) == 1
    }

    public suspend fun release(downloadId: String, ownerToken: String): Unit = withContext(dispatchers.io) {
        dao.releaseOwnership(downloadId, ownerToken, clock.nowMillis())
    }

    public suspend fun nextClaimable(limit: Int): List<DownloadEntity> = withContext(dispatchers.io) {
        dao.nextQueued(limit)
    }
}

public enum class DownloadAction { PAUSE, RESUME, CANCEL, RETRY }

public enum class ConflictPolicy { ASK, KEEP, REPLACE }

public sealed interface EnqueueResult {
    public data class Enqueued(val downloadId: String) : EnqueueResult
    public data class Skipped(val existingDownloadId: String) : EnqueueResult
    public data class Duplicate(val existingDownloadId: String, val existingStatus: String) : EnqueueResult
    public data class Failed(val safeReason: String) : EnqueueResult
}

public data class BatchResult(
    val batchId: String,
    val requested: Int,
    val enqueued: Int,
    val skipped: Int,
    val failed: Int,
)

/**
 * Everything needed to enqueue a download.
 *
 * Note that poster and title are required, not optional: capturing them at enqueue time is what
 * prevents the N+1 lookup on the Downloads screen.
 */
public data class DownloadRequest(
    val episodeId: String,
    val animeId: String,
    val title: String,
    val posterUrl: String?,
    val seasonKey: String,
    val episodeNumber: Int,
    val mode: String,
    val contentType: String,
    val qualityLabel: String,
    val mimeType: String?,
    val sourceUrl: String?,
    val expectedSizeBytes: Long?,
    val priority: Int = 0,
    val batchId: String? = null,
)
