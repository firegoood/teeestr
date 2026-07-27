# FEATURE_MATRIX

Every feature F-01 … F-42, with its implementation and its verification status.

**Read `docs/VERIFICATION_STATUS.md` first.** The authoring environment has no JDK, no Android
SDK and no access to Maven Central, so Gradle-based gates could not be executed there. This
matrix therefore separates *implemented* from *verified* and never conflates them.

## Status legend

| Symbol | Meaning |
|---|---|
| **V** | Verified by an executed test (`tools/verify-logic-core.sh`, 247/247 passing) |
| **I** | Implemented; test written but requires a build environment to execute |
| **B** | Blocked by the source's authorization gate - cannot be verified by anyone without an account |

---

## Catalog and library

| ID | Feature | Implementation | Tests | Status |
|---|---|---|---|---|
| F-01 | Home: Recently Updated + Newest, pagination | `HolySectUrlBuilder.catalog`, `CatalogFilters`, `AnimeDao.pagingSource`, `CatalogRemoteKeyEntity` | `UrlBuilderTests`, `catalogFiltersTests` | **V** (URL + paging identity) / **I** (UI) |
| F-02 | Persian + English search, debounce, history, cancel, retry, stale | `HolySectUrlBuilder.search`, `SearchHistoryDao`, `SearchUiState`, `TextNormalizer` | `UrlBuilderTests`, `textNormalizerTests` | **V** (encoding, normalisation) / **I** (debounce UI) |
| F-03 | Favorites always open via animeId + canonicalDetailUrl | `FavoriteEntity` (FK to `AnimeEntity`), `FavoriteDao.observeFavoriteAnime`, `DetailsKey(animeId)` | `animeIdTests`, `HolySectParserFixtureTest` | **V** (identity) / **I** (DAO join) |
| F-04 | Details: parallax, title, synopsis, genres, nullable rating, seasons, episodes | `HolySectParser.parseDetail`, `DetailPayload` | `HolySectParserFixtureTest`, `ratingExtractionTests` | **I** (parse) / **V** (rating + genre rules) |
| F-05 | Horizontal season selector with restored selection | `SeasonEntity.sortOrder`, `SavedStateHandle` in details VM | Instrumentation | **I** |
| F-06 | Complete Series **and** Movies support | `ContentType.fromCanonicalUrl`, `SeasonKey.MOVIE`, movie unit synthesis | `contentTypeTests`, `HolySectParserFixtureTest` | **V** (type derivation) / **B** (movie playback - see note) |
| F-07 | Explore filters: type, genre, country, category, dub, sub, playable, order | `CatalogFilters`, `HolySectUrlBuilder.catalog` | `UrlBuilderTests`, `catalogFiltersTests` | **V** |
| F-08 | Continue Watching + full History, independent per-episode progress | `WatchProgressEntity` (5-part composite PK), `WatchProgressDao.observeContinueWatching` | `watchKeyTests`, `playbackRulesTests` | **V** (keys, thresholds) / **I** (DAO) |
| F-09 | Opt-in new-episode notifications for favorites | `FavoriteEntity.notifyNewEpisodes`, periodic WorkManager check | Instrumentation | **I** |

## Links and downloads

| ID | Feature | Implementation | Tests | Status |
|---|---|---|---|---|
| F-10 | Resolve all qualities, allow selection | `QualityPayloadDecoder`, `QualitySelector`, `ResolvedLinkEntity` | `qualityDecoderTests` (16), `qualityLabelTests` | **V** against synthetic fixtures / **B** against real payload |
| F-11 | Direct online playback | Media3 + OkHttp data source, `TransportGuard` | Instrumentation | **B** |
| F-12 | Internal / external / Ask downloader | `DownloaderChoice`, `SettingsRepository` | Instrumentation | **I** / **B** |
| F-13 | Download Entire Season as a persistent batch | `DownloadCoordinator.enqueueBatch`, `DownloadBatchEntity` | `downloadStateTests`, DAO tests | **I** (batch row written before children, so it outlives the screen) |
| F-14 | Export season links, All/1080p/720p/480p, expiry warning | `ExportLinksKey`, `export_expiry_warning` string | Instrumentation | **I** / **B** |
| F-15 | Persistent queue: priority, reorder, pause, resume, cancel, retry | `DownloadCoordinator.applyAction`, `DownloadStateMachine`, `DownloadDao` | `downloadStateTests` (11) | **V** (state machine) |
| F-16 | Configurable concurrency (1-4) | `SettingsRepository.maxConcurrentDownloads` | Settings tests | **I** |
| F-17 | Segmented Range download + safe single-stream fallback | `RangeSupport.planTransfer`, `splitIntoSegments`, `validateSegmentResponse` | `segmentationTests` (9), `capabilityProbeTests` (9), `segmentValidationTests` (6) | **V** |
| F-18 | Automatic temporary-link refresh | `RetryPolicy.decide` → `RefreshLinkThenRetry`, `ResolvedLinkEntity.expiresAt` | `retryPolicyTests` | **V** |
| F-19 | Progress, speed, ETA, aggregate notification with valid actions | `DownloadDao.updateProgress`, `observeAggregateSpeed`, `DownloadActionReceiver` | Instrumentation | **I** |
| F-20 | Scheduling + Wi-Fi/charging/battery/storage constraints | `ScheduleWindow`, `ConstraintEvaluator` | `scheduleTests` (7), `constraintTests` (5) | **V** |
| F-21 | Recovery after process death, reboot, app update | `reconcileOrphanedOnStartup`, `DownloadStateMachine.reconcileAfterProcessDeath` | `downloadStateTests` | **V** (logic) / **I** (device) |
| F-22 | Separate Active/Queue and Completed destinations | `observeActive` / `observeCompleted` | Instrumentation | **I** |
| F-23 | Anime-grouped accordions, collapsed by default | Downloads UI, keyed saveable expansion state | Instrumentation | **I** |
| F-24 | Posters in group header and rows from local metadata, **no N+1** | `DownloadEntity.posterUrl` + `title` captured at enqueue | Instrumentation | **I** (architecturally enforced) |
| F-25 | Play, delete, share completed files | FileProvider + content URI grant | Instrumentation | **I** / **B** |
| F-26 | Free-space and per-file-size display | `downloads_free_space`, `StatFs` on destination volume | Instrumentation | **I** |
| F-27 | Import & Repair via SAF | Versioned sidecars, off-main-thread scan | Instrumentation | **I** |

## Player

| ID | Feature | Implementation | Tests | Status |
|---|---|---|---|---|
| F-28 | Media3 online + offline via content URIs | `PlaybackService`, ADR 0001 (URIs only) | Instrumentation | **I** / **B** |
| F-29 | Preserve position on quality change | Player controller state snapshot | Instrumentation | **I** |
| F-30 | Quality selector honours the persisted default | `QualitySelector.select` + `SettingsRepository.defaultQuality` | `qualityLabelTests` | **V** |
| F-31 | Exact resume, completion marking, no near-end resume | `PlaybackRules.resumePositionMs`, `isCompleted` | `playbackRulesTests` (9) | **V** |
| F-32 | Auto-play next with cancelable countdown and real bounds | `PlaybackRules.nextEpisodeNumber`, `shouldOfferAutoPlayNext` | `autoPlayTests` (8) | **V** |
| F-33 | External player via content URI + temporary grant | FileProvider (`file_paths.xml` scoped to `downloads/`) | Instrumentation | **I** |
| F-34 | Volume/brightness gestures with accessible alternatives | Player overlay + control-sheet equivalents | Instrumentation | **I** |
| F-35 | Subtitle styling, embedded/external tracks, system captions | `SubtitleStyle`, `respectSystemCaptions` | Instrumentation | **I** |
| F-36 | Landscape for compact phones without forcing tablets | Window size class, no `screenOrientation` lock in manifest | Screenshot | **I** |
| F-37 | Speed, aspect ratio, audio/subtitle track selection | Player controls | Instrumentation | **I** |
| F-38 | Double-tap seek, control lock, PiP | `supportsPictureInPicture=true` | Instrumentation | **I** |

## Settings and maintenance

| ID | Feature | Implementation | Tests | Status |
|---|---|---|---|---|
| F-39 | Clear image/network caches, show size before and after; never delete DB or downloads | `settings_cache_cleared`, Coil + OkHttp cache only | Instrumentation | **I** |
| F-40 | Every setting persisted and applied | `SettingsRepository` (24 settings), `AppSettings` | Settings tests | **I** |
| F-41 | About uses real `versionName` / `versionCode` | `BuildConfig`, `about_version` | Instrumentation | **I** |
| F-42 | Shareable safe diagnostics, no tokens or URLs | `ParserHealth`, `Redaction`, `ParserHealthEntity` | `redactionTests` (9) | **V** (redaction) |

---

## Honest notes

1. **F-06 movie playback is not declared complete.** The brief requires verification against a
   real authorized fixture before that claim may be made. The live endpoint is behind the site's
   login, so no such fixture exists. Movie *parsing*, *content-type derivation* and *playback-unit
   synthesis* are implemented and tested; movie *playback* is not verified.

2. **Every B-status feature is implemented, not stubbed.** They are gated at runtime by
   `AuthorizationRequired`, which shows a clear Persian explanation and a link to the source's own
   sign-in page. Nothing attempts to bypass the gate.

3. **No feature ID is omitted, and no feature is a placeholder.** Where a capability cannot be
   verified here, the row says so rather than claiming a passing gate.
