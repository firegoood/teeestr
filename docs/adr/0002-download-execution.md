# ADR 0002 - Download execution

- **Status:** Accepted
- **Date:** 2026-07-27

## Context

The download engine must survive process death, reboot and app update; support pause, resume,
reorder, priority, cancel and retry; run segmented HTTP Range transfers with a safe fallback;
refresh temporary links; obey scheduling and network/battery/storage constraints; and never
produce a corrupted file - including against servers that ignore `Range`.

Android also changed the rules for long transfers: API 34+ expects a **user-initiated data
transfer (UIDT)** job, while API 26-33 needs a foreground-service based path.

## Decision

### 1. Room is the source of truth; the UI only collects DB Flows

Singleton maps and Compose state are **not** persistence. `DownloadEntity` and
`DownloadSegmentEntity` hold every field needed to resume from cold start.

### 2. A single coordinator owns all state transitions, inside DB transactions

`DownloadCoordinator` is the only component allowed to move a download between
`Queued -> Resolving -> WaitingForConstraints -> Downloading -> Paused -> Verifying ->
Completed | Failed | Canceled`. Illegal transitions are rejected by a table-driven guard, which
is unit-tested.

### 3. Exactly one execution owner per download

Each executor claims a download with a compare-and-set: `status = Queued AND ownerToken IS NULL`
-> `status = Downloading, ownerToken = <uuid>`. A second worker attempting the same row gets
zero updated rows and stands down. This is what makes duplicate execution structurally
impossible rather than merely unlikely.

### 4. Capability probing before segmentation

Segmented mode is enabled **only** when all hold:

- probe `GET` with `Range: bytes=0-0` returns **206**,
- `Content-Range` parses and is exactly the requested range,
- total length is present and trustworthy,
- a validator (`ETag` / `Last-Modified`) is stable, when the server offers one.

`HEAD` alone is explicitly insufficient - many CDNs answer `HEAD` differently from `GET`.

### 5. Range-ignorant servers cannot corrupt a file

If any segment request returns **200** instead of 206, or a `Content-Range` mismatches:

1. segmented mode is abandoned,
2. incompatible temporary data is discarded/reset,
3. the transfer restarts as a **single stream from byte 0**.

Every segment response is validated for status **and** exact range before a byte is written.

### 6. Validator-aware resume

Single-stream resume uses `Range` + `If-Range`. If `ETag`/`Last-Modified` changed, new content
is **never** appended to old content; the temporary data is reset. Unit-tested.

### 7. Writes and checkpoints

Writes go through a `FileChannel`/`ContentResolver` stream at the correct absolute offset.
Segment checkpoints are persisted **transactionally**. Segment coroutines never share
unsynchronised mutable progress/speed state - each reports through an atomic accumulator.

### 8. Progress throttling

Persistence and UI updates are throttled to roughly **4 updates/second per active item**; the
DB is not written per buffer.

### 9. Completion is atomic and verified

Length verification (when known) -> optional checksum -> flush -> rename / MediaStore
finalization with `IS_PENDING=0` -> single atomic status update. The finalization **result is
checked**.

### 10. Retry policy

Retry only transient, idempotent failures: timeouts, 408, 429 and eligible 5xx, with bounded
exponential backoff **and jitter**; `Retry-After` respected. General 4xx is **not** retried.
On **401/403/410** the source link is refreshed **once** and retried **once** under policy.

### 11. Execution host by API level

| API | Mechanism |
|---|---|
| 34+ | `JobScheduler` **user-initiated data transfer** job for user-started transfers |
| 26-33 | foreground service (`dataSync`) started from the user's action |
| any | **WorkManager** with constraints for scheduled/deferrable work |

Exact alarms and a manual boot receiver are **rejected**: WorkManager's persisted work plus a
cold-start reconciliation pass covers reboot recovery without those permissions.

### 12. Recovery

On app start a reconciliation pass moves orphaned `Downloading` rows (owner token from a dead
process) back to `Queued`, preserving `downloadedBytes` and segment checkpoints.

### 13. Notifications

Aggregate progress notification with actions bound to a **stable** `downloadId` / `batchId` -
never "the first item in a map". Notification permission is requested when the user starts
their first notification-dependent download, not at first launch.

## Consequences

- Recovery after process death/reboot is a natural consequence of Room ownership.
- Duplicate enqueue is prevented by a DB unique index on `(episodeId, qualityLabel)`, with an
  explicit Keep-or-Replace choice offered to the user.
- The design is testable without a device: transition guards, range maths, retry classification
  and validator decisions are pure functions in the verified logic core.

## Alternatives rejected

- **DownloadManager (system).** No segmentation, no link refresh, weak control over
  destinations and metadata, poor error classification.
- **WorkManager for everything.** Deferrable semantics fight a user-started, must-run-now
  transfer on API 34+.
- **In-memory queue with periodic DB snapshotting.** Loses state on process death; contradicts
  the single-source-of-truth rule.
