# ADR 0001 - Storage and destinations

- **Status:** Accepted
- **Date:** 2026-07-27

## Context

Sect Stream downloads large media files that must survive app updates, be playable offline,
be shareable to external players, and be recoverable after a reinstall. Android storage rules
differ sharply across API 26-37, and absolute filesystem paths are not durable: scoped storage,
SAF grants and MediaStore ownership all invalidate them.

## Decision

**1. Domain and database models store content URIs, never absolute filesystem paths.**
`DownloadEntity.destinationUri` and `temporaryUri` are `String` renderings of `Uri`. Nothing in
the domain layer knows about `File`.

**2. Three user-selectable destinations**, exposed as `DownloadDestination`:

| Destination | Mechanism | Survives uninstall | Needs permission |
|---|---|---|---|
| App storage | app-private dir, exposed via FileProvider | No | None |
| MediaStore Downloads | `MediaStore.Downloads` + `ContentResolver` | Yes | None (own inserts) |
| SAF tree | user-picked tree via `OpenDocumentTree`, persisted grant | Yes | User grant |

**3. Temporary vs final.** A download writes to a temporary destination and is promoted
atomically on completion:

- MediaStore: insert with `IS_PENDING=1`, write, verify, then set `IS_PENDING=0`.
- SAF / app storage: write to a `.part` document, verify, then rename.

The result of the rename / finalization is **checked**; a failed promotion fails the download
rather than silently reporting success.

**4. MIME and extension come from trustworthy response metadata** (`Content-Type`,
`Content-Disposition`) or `ContentResolver`, with a conservative default. Files are **not**
force-named `.mkv`.

**5. Versioned sidecar metadata** is written next to user-visible shared downloads
(`<name>.sectstream.json`, `schemaVersion` included) carrying animeId, title, poster URL,
season, episode, mode, contentType and quality label. Sidecars are the basis of Import & Repair.

**6. Reinstall recovery is explicit, never silent.** Uninstall revokes SAF grants and
MediaStore ownership. The app states this plainly, asks the user to re-select the folder, then
scans sidecars and compatible media **off the main thread**, validates them, and rebuilds Room
rows. The app never claims lost permissions can be recovered automatically.

## Consequences

- Posters in the Downloads screen come from persisted `DownloadEntity` columns, so opening
  Downloads triggers **no** network search - the N+1 the brief prohibits.
- A normal app update preserves everything: Room is on internal storage, MediaStore/SAF content
  is external to the app sandbox.
- Free-space checks are done against the **destination volume**, not a hard-coded path.

## Alternatives rejected

- **Absolute paths in the DB.** Break on scoped storage, SAF and MediaStore; not durable.
- **Downloading straight to the final URI.** A crash mid-write leaves a corrupt, visible,
  apparently-complete file in the user's Downloads.
- **Always MediaStore.** Removes user choice and is awkward for app-private temporary data.
