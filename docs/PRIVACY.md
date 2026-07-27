# PRIVACY

## Principles

1. The app collects **no** analytics and **no** crash telemetry by default. If either is ever
   added it must be consent-based and must never contain content URLs.
2. Resolved playback and download URLs are treated as **temporary secrets**.
3. Nothing that identifies what a user watched leaves the device unless the user explicitly
   shares it.

## What is stored, and where

| Data | Location | Backed up | Why |
|---|---|---|---|
| Favorites, watch history, catalog cache | Room (`sectstream.db`, internal) | **Yes** | User-authored; portable across devices |
| Settings | Preferences DataStore (internal) | **Yes** | User-authored |
| Search history | Room | Yes | Local convenience; user can clear it |
| Resolved media URLs | Room (`resolved_link`), short-lived | **No** | Signed/temporary secret |
| Download queue transport state | Room (`download.source_url`) | **No** | Contains a temporary URL |
| Partial downloads and segments | App-private files | **No** | Meaningless off-device |
| Completed downloads | App storage / MediaStore / SAF tree | **No** | Large; user-managed |
| HTTP + image cache | `cacheDir` | **No** | Reconstructible |

Backup scope is enforced in `res/xml/backup_rules.xml` (API 26–30) and
`res/xml/data_extraction_rules.xml` (API 31+), for both cloud backup and device transfer.

**Why transport state is excluded:** restoring a signed URL onto another device would replay a
credential-bearing token that the source issued for a different session. Excluding it is a
security decision, not an oversight.

## Redaction

Every log, diagnostic and persisted error passes through `Redaction`:

- absolute URLs collapse to `scheme://host/*/*` — never the path leaf, never the query;
- parameter names matching `token`, `sig`, `signature`, `key`, `secret`, `auth`, `hash`, `md5`,
  `expires`, `policy`, `nonce`, `jwt` (and the exact short names `s`, `e`, `st`, `sk`, `ak`) have
  their values replaced;
- messages are capped at 300 characters.

`QualityOption.toString()` is overridden so an accidental log statement cannot leak a media URL.
This is asserted by a test.

Debug logging is structured but still redacted, because logcat is readable by other apps on some
devices. Release logging is minimal.

## Network

- `usesCleartextTraffic=false`; a minimal network security config with system trust anchors.
  Debug builds additionally trust user CAs so a developer can use a local proxy — this never
  ships in release.
- `User-Agent` and `Referer` are attached **only** to allowlisted source/CDN hosts, so no browsing
  context leaks to third parties.
- The User-Agent identifies the app honestly. It does **not** impersonate a browser to defeat bot
  protection; doing so would violate the source's terms.
- Every redirect hop is re-validated against the host allowlist, so an open redirect through an
  untrusted intermediary cannot smuggle traffic to a foreign host.

## Permissions (least privilege)

| Permission | Why |
|---|---|
| `INTERNET`, `ACCESS_NETWORK_STATE` | Fetching catalog and media |
| `POST_NOTIFICATIONS` | Download progress — requested at the **first notification-dependent download**, not at first launch |
| `FOREGROUND_SERVICE` (+ `DATA_SYNC`, `maxSdkVersion=33`) | API 26–33 download path; API 34+ uses a UIDT job |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | MediaSession playback |
| `WAKE_LOCK` | Keeps a long transfer alive with the screen off |

**Deliberately not requested:** `READ/WRITE_EXTERNAL_STORAGE` (MediaStore and SAF instead),
`SCHEDULE_EXACT_ALARM` and `RECEIVE_BOOT_COMPLETED` (WorkManager plus cold-start reconciliation
covers reboot recovery).

## Exported components

Only `MainActivity` and `PlaybackService` are exported; the latter because MediaSession requires
discoverability. The download service, transfer job and notification receiver are **not**
exported. `FileProvider` exposes exactly one path — the app-private `downloads/` directory — and
only via a temporary read grant to an external player the user chose.

## Uninstall and reinstall

Uninstalling revokes SAF grants and MediaStore ownership. **Android does not allow the app to
recover these silently, and the app never claims otherwise.** After a reinstall the user is asked
to re-select the folder; the app then scans sidecars off the main thread and rebuilds its records.
