# ARCHITECTURE

**Sect Stream** - Persian-first, RTL, offline-first Android client for authorized anime/donghua.

## 1. Shape

Layered, unidirectional, offline-first, single source of truth.

```
              ┌──────────────────────────────────────────────┐
   feature:*  │  Compose UI  ──collects──▶ immutable UiState  │
              │      │ events                                 │
              └──────┼───────────────────────────────────────┘
                     ▼
              ┌──────────────────────────────────────────────┐
   feature:*  │  ViewModel / state holder (SavedStateHandle)  │
              └──────┼───────────────────────────────────────┘
                     ▼  depends on interfaces only
              ┌──────────────────────────────────────────────┐
   domain     │  Repository interfaces, use cases, models     │
              └──────┼───────────────────────────────────────┘
                     ▼
              ┌──────────────────────────────────────────────┐
   data       │  Repository impls, source adapter, Room,      │
              │  DataStore, download coordinator, WorkManager │
              └──────────────────────────────────────────────┘
```

**Room is the single source of truth.** The network never feeds the UI directly: it writes to
Room, and the UI observes Room. This is what makes offline-first, stale-while-revalidate and
process-death recovery fall out naturally instead of being bolted on.

### Enforced invariants

1. A composable never touches OkHttp, Room, DataStore, the filesystem, `ContentResolver`
   persistence, Services or schedulers. UI depends on **abstractions**.
2. No network, HTML parsing, expensive regex, directory scan, hashing or file IO on the main
   thread. All such work is on `Dispatchers.IO` / `Default` behind a repository.
3. Exceptions are **never** collapsed into an empty list. Every screen models
   `Loading | Content | Empty | Stale | Error(retry)` as distinct states.
4. Missing data stays **nullable** and renders as «نامشخص». Nothing is fabricated.
5. UI state is immutable; lists are `ImmutableList` to keep Compose stable.
6. No raw URL or absolute path in a navigation route - only opaque stable IDs.

## 2. Module boundaries

Delivered as **strict packages** with one-way dependency direction, which the brief permits
when full multi-module delivery is disproportionate. The package names map 1:1 to the suggested
modules so extraction is mechanical:

```
ir.sectstream.
  core.model         ← pure domain models, no Android
  core.common        ← Result/error types, dispatchers, redaction, time
  core.network       ← OkHttp stack, rate limiting, cache policy, host allowlist
  core.database      ← Room entities, DAOs, migrations, converters
  core.datastore     ← Preferences DataStore settings
  core.designsystem  ← theme, tokens, typography, reusable components
  core.testing       ← fakes, fixtures, rules
  data.source.holysect ← ParserContract, HTML adapters, REST capability probe
  data.repository    ← repository implementations
  data.download      ← coordinator, segmenter, executors, destinations
  feature.catalog | search | details | library | player | downloads | settings
  app                ← DI wiring, Navigation 3 host, application shell
```

Direction is strictly `feature.* -> domain interfaces <- data.*`. A feature package never
imports another feature package, and never imports `data.*` implementation classes.

## 3. The verified logic core

Because the authoring environment cannot run Gradle (see `docs/VERIFICATION_STATUS.md`), the
highest-risk logic is deliberately written **dependency-free** so it can be compiled and
executed by `tools/verify-logic-core.sh` with a standalone Kotlin compiler:

- URL canonicalisation, host allowlisting, redirect validation
- `contentType` derivation, title normalisation, stable ID derivation
- Base64 + JSON quality decoding, including malformed input
- HTTP Range arithmetic, segment boundaries, 1-byte and unknown-length edge cases
- validator (`ETag`/`Last-Modified`) resume decisions
- retry classification, exponential backoff with jitter, `Retry-After`
- scheduling windows including ranges crossing midnight
- watch-progress composite keys and completion thresholds
- filename + versioned sidecar encode/decode/migrate
- log redaction

These are **production classes**, used unchanged by the Android layer. A purity guard fails the
harness if any of them acquires an Android or third-party import.

## 4. Key decisions

| Area | Decision | ADR |
|---|---|---|
| Storage | Content URIs only in domain/DB; never absolute paths. MediaStore / SAF / app-private. | [0001](adr/0001-storage.md) |
| Download execution | Room-owned state machine + single execution owner + UIDT/WorkManager split. | [0002](adr/0002-download-execution.md) |
| Navigation | Navigation 3, type-safe keys, opaque IDs only. | [0003](adr/0003-navigation.md) |
| Source access | HTML adapter is primary; REST rejected by live capability probe. | `SOURCE_CONTRACT.md` §2.5 |
| Authorization | Detect the gate, disable the capability, explain in Persian. Never bypass. | `SOURCE_CONTRACT.md` §7 |

## 5. Data flow examples

**Catalog (offline-first + SWR).** UI collects `Pager` over Room. `RemoteMediator` fetches,
parses, writes to Room in a transaction, updates `CatalogRemoteKey.lastRefreshAt`. On refresh
failure Room content is retained and a `stale` flag is surfaced - never a blank screen.

**Download.** Enqueue writes a `DownloadEntity` **with poster, title, contentType and episode
metadata captured at enqueue time**, so the Downloads screen renders posters from local data
and never issues a search per row (the N+1 the brief calls out). The coordinator owns all
transitions inside DB transactions; exactly one executor may own a download at a time,
guaranteed by a compare-and-set on `status` + `ownerToken`.

**Playback progress.** Keyed by the composite
`sourceId + animeId + seasonKey + episodeNumber + mode`, so every episode resumes independently
and offline playback never uses an empty global key.

## 6. Threading

| Work | Dispatcher |
|---|---|
| HTML parse, regex, hashing, sidecar scan | `Dispatchers.Default` (CPU) |
| Network, file IO, ContentResolver | `Dispatchers.IO` |
| Room writes | Room's own executor via `suspend` DAOs |
| UI state | `viewModelScope`, `StateFlow` with `WhileSubscribed(5_000)` |

StrictMode is enabled in debug for main-thread disk and network access.

## 7. Error model

`SourceError` is a sealed hierarchy: `Network`, `Timeout`, `RateLimited(retryAfter)`,
`AuthorizationRequired`, `NotFound`, `ParseFailure(parserVersion, missingFields)`,
`Unsupported`, `Unknown`. Each maps to a distinct UI state and a distinct recovery action.
Player errors additionally classify as network / expired link / decoder / unsupported format /
storage, each with its own offered action (retry, refresh link, change quality, external player).

## 8. Security posture

- `usesCleartextTraffic=false`; minimal network security config.
- Scheme + host validated before playback/download; **final** redirect re-validated.
- Resolved media URLs treated as secrets: never logged, never auto-copied, never in diagnostics.
- Backup rules exclude signed URLs, temporary files, segments and caches.
- FileProvider exposes only the exact required paths; external players receive a
  `content://` URI with a temporary read grant.
- Notification permission requested at the moment of the first notification-dependent
  download - not at first launch.
