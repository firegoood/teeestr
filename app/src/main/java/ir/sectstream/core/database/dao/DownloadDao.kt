package ir.sectstream.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import ir.sectstream.core.database.entity.DownloadBatchEntity
import ir.sectstream.core.database.entity.DownloadEntity
import ir.sectstream.core.database.entity.DownloadSegmentEntity
import kotlinx.coroutines.flow.Flow

/**
 * Download queue DAO.
 *
 * State transitions are driven from here inside transactions, so the queue survives process
 * death, reboot and app update. The UI only ever collects these Flows.
 */
@Dao
public interface DownloadDao {

    // --- observation ---------------------------------------------------------

    @Query(
        """
        SELECT * FROM download
        WHERE status IN ('Queued', 'Resolving', 'WaitingForConstraints', 'Downloading', 'Paused', 'Verifying')
        ORDER BY priority DESC, created_at ASC
        """,
    )
    public fun observeActive(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM download WHERE status = 'Completed' ORDER BY completed_at DESC")
    public fun observeCompleted(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM download WHERE status IN ('Failed', 'Canceled') ORDER BY updated_at DESC")
    public fun observeFailed(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM download WHERE download_id = :downloadId")
    public fun observeById(downloadId: String): Flow<DownloadEntity?>

    @Query("SELECT * FROM download WHERE batch_id = :batchId ORDER BY episode_number ASC")
    public fun observeBatch(batchId: String): Flow<List<DownloadEntity>>

    @Query("SELECT COUNT(*) FROM download WHERE status = 'Downloading'")
    public fun observeActiveCount(): Flow<Int>

    @Query("SELECT COALESCE(SUM(speed_bytes_per_second), 0) FROM download WHERE status = 'Downloading'")
    public fun observeAggregateSpeed(): Flow<Long>

    // --- single reads --------------------------------------------------------

    @Query("SELECT * FROM download WHERE download_id = :downloadId")
    public suspend fun findById(downloadId: String): DownloadEntity?

    @Query("SELECT * FROM download WHERE episode_id = :episodeId AND quality_label = :qualityLabel")
    public suspend fun findByEpisodeAndQuality(episodeId: String, qualityLabel: String): DownloadEntity?

    @Query("SELECT * FROM download WHERE status = 'Completed' AND anime_id = :animeId")
    public suspend fun findCompletedForAnime(animeId: String): List<DownloadEntity>

    // --- writes --------------------------------------------------------------

    /**
     * ABORT (not REPLACE) so a duplicate enqueue surfaces as a conflict the UI can turn into an
     * explicit Keep-or-Replace choice, rather than silently discarding the existing row and its
     * partial progress.
     */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    public suspend fun insert(download: DownloadEntity)

    @Upsert
    public suspend fun upsert(download: DownloadEntity)

    @Upsert
    public suspend fun upsertBatch(batch: DownloadBatchEntity)

    @Query("DELETE FROM download WHERE download_id = :downloadId")
    public suspend fun delete(downloadId: String)

    // --- single-owner claiming ----------------------------------------------

    /**
     * Compare-and-set claim. Only a row that is Queued and unowned can be claimed, so two
     * executors can never process the same download: the loser updates zero rows.
     *
     * @return number of rows updated - 1 on success, 0 when another owner won the race.
     */
    @Query(
        """
        UPDATE download
        SET status = 'Downloading', owner_token = :ownerToken, updated_at = :now,
            safe_error_code = NULL, safe_error_message = NULL
        WHERE download_id = :downloadId AND status = 'Queued' AND owner_token IS NULL
        """,
    )
    public suspend fun claim(downloadId: String, ownerToken: String, now: Long): Int

    @Query(
        """
        UPDATE download SET owner_token = NULL, updated_at = :now
        WHERE download_id = :downloadId AND owner_token = :ownerToken
        """,
    )
    public suspend fun releaseOwnership(downloadId: String, ownerToken: String, now: Long): Int

    /**
     * Cold-start reconciliation: rows still marked Downloading belong to a process that died.
     * Progress and segment checkpoints are preserved; only ownership is cleared.
     */
    @Query(
        """
        UPDATE download
        SET status = 'Queued', owner_token = NULL, speed_bytes_per_second = 0,
            eta_seconds = NULL, updated_at = :now
        WHERE status IN ('Downloading', 'Resolving', 'Verifying')
        """,
    )
    public suspend fun reconcileOrphanedOnStartup(now: Long): Int

    @Query("SELECT * FROM download WHERE status = 'Queued' ORDER BY priority DESC, created_at ASC LIMIT :limit")
    public suspend fun nextQueued(limit: Int): List<DownloadEntity>

    // --- progress ------------------------------------------------------------

    /**
     * Throttled progress write. The engine calls this at most ~4x/second per active item;
     * it never writes per buffer.
     */
    @Query(
        """
        UPDATE download
        SET downloaded_bytes = :downloadedBytes, total_bytes = :totalBytes,
            speed_bytes_per_second = :speed, eta_seconds = :etaSeconds, updated_at = :now
        WHERE download_id = :downloadId
        """,
    )
    public suspend fun updateProgress(
        downloadId: String,
        downloadedBytes: Long,
        totalBytes: Long?,
        speed: Long,
        etaSeconds: Long?,
        now: Long,
    )

    @Query(
        """
        UPDATE download SET status = :status, updated_at = :now,
            safe_error_code = :errorCode, safe_error_message = :errorMessage
        WHERE download_id = :downloadId
        """,
    )
    public suspend fun updateStatus(
        downloadId: String,
        status: String,
        now: Long,
        errorCode: String? = null,
        errorMessage: String? = null,
    )

    @Query("UPDATE download SET priority = :priority, updated_at = :now WHERE download_id = :downloadId")
    public suspend fun updatePriority(downloadId: String, priority: Int, now: Long)

    @Query(
        """
        UPDATE download
        SET source_url = :url, source_url_fetched_at = :fetchedAt,
            link_refresh_count = link_refresh_count + 1, updated_at = :fetchedAt
        WHERE download_id = :downloadId
        """,
    )
    public suspend fun updateSourceUrl(downloadId: String, url: String, fetchedAt: Long)

    @Query(
        """
        UPDATE download
        SET etag = :etag, last_modified = :lastModified, total_bytes = :totalBytes,
            supports_range = :supportsRange, segment_count = :segmentCount, updated_at = :now
        WHERE download_id = :downloadId
        """,
    )
    public suspend fun updateTransportMetadata(
        downloadId: String,
        etag: String?,
        lastModified: String?,
        totalBytes: Long?,
        supportsRange: Boolean,
        segmentCount: Int,
        now: Long,
    )

    @Query("UPDATE download SET retry_count = retry_count + 1, updated_at = :now WHERE download_id = :downloadId")
    public suspend fun incrementRetry(downloadId: String, now: Long)

    // --- segments ------------------------------------------------------------

    @Upsert
    public suspend fun upsertSegments(segments: List<DownloadSegmentEntity>)

    @Query("SELECT * FROM download_segment WHERE download_id = :downloadId ORDER BY segment_index ASC")
    public suspend fun segmentsFor(downloadId: String): List<DownloadSegmentEntity>

    @Query(
        """
        UPDATE download_segment SET downloaded_bytes = :downloadedBytes, status = :status
        WHERE download_id = :downloadId AND segment_index = :segmentIndex
        """,
    )
    public suspend fun updateSegmentProgress(
        downloadId: String,
        segmentIndex: Int,
        downloadedBytes: Long,
        status: String,
    )

    @Query("DELETE FROM download_segment WHERE download_id = :downloadId")
    public suspend fun deleteSegments(downloadId: String)

    // --- transactional operations -------------------------------------------

    /**
     * Atomically finalises a completed download.
     *
     * Called only after length verification, flush and a *checked* rename or MediaStore
     * finalization have succeeded, so a row can never read Completed for a file that was not
     * actually promoted.
     */
    @Transaction
    public suspend fun markCompleted(
        downloadId: String,
        destinationUri: String,
        totalBytes: Long,
        checksum: String?,
        now: Long,
    ) {
        finalizeCompleted(downloadId, destinationUri, totalBytes, checksum, now)
        deleteSegments(downloadId)
    }

    @Query(
        """
        UPDATE download
        SET status = 'Completed', destination_uri = :destinationUri, temporary_uri = NULL,
            downloaded_bytes = :totalBytes, total_bytes = :totalBytes, checksum = :checksum,
            speed_bytes_per_second = 0, eta_seconds = NULL, owner_token = NULL,
            source_url = NULL, safe_error_code = NULL, safe_error_message = NULL,
            completed_at = :now, updated_at = :now
        WHERE download_id = :downloadId
        """,
    )
    public suspend fun finalizeCompleted(
        downloadId: String,
        destinationUri: String,
        totalBytes: Long,
        checksum: String?,
        now: Long,
    )

    /**
     * Resets a transfer that cannot safely continue - the validator changed, or the server
     * ignored Range. Progress is zeroed and segments dropped so new bytes are never appended
     * to stale bytes.
     */
    @Transaction
    public suspend fun resetForRestart(downloadId: String, now: Long) {
        deleteSegments(downloadId)
        clearProgress(downloadId, now)
    }

    @Query(
        """
        UPDATE download
        SET downloaded_bytes = 0, segment_count = 1, supports_range = 0,
            etag = NULL, last_modified = NULL, temporary_uri = NULL, updated_at = :now
        WHERE download_id = :downloadId
        """,
    )
    public suspend fun clearProgress(downloadId: String, now: Long)

    @Query("SELECT COUNT(*) FROM download WHERE batch_id = :batchId AND status = :status")
    public suspend fun countInBatchWithStatus(batchId: String, status: String): Int
}
