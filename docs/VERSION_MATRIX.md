# VERSION_MATRIX

Version and compatibility matrix for **Sect Stream**, recorded before feature code was written,
as required by Phase 0.

- **Audit reference date supplied with the brief:** 2026-07-25
- **Re-verification performed:** 2026-07-27
- **Rule applied:** stable releases only. Alpha, beta, RC and milestone builds are rejected.

## How these were verified

Each row was checked against the official release channel for that component
(`developer.android.com/jetpack/androidx/releases/*`, `kotlinlang.org/docs/releases.html`,
`gradle.org/releases`, `mvnrepository.com` for publication dates). Where the audited value
disagreed with the official channel, the official channel wins and the deviation is recorded
in the *Verification note* column.

## Build toolchain

| Component | Audited (2026-07-25) | Verified (2026-07-27) | Adopted | Verification note |
|---|---|---|---|---|
| Android Gradle Plugin | 9.3.1 | 9.3.x is the current stable line; 9.3.0 released July 2026 and supports **max API level 37** | **9.3.1** | AGP 9.3 requires Gradle **>= 9.5.0** per its own compatibility table. See "Open risk: AGP/Gradle" below. |
| Gradle | 9.6.1 | 9.6.1 stable. 9.7.0-RC1 and 9.7.0-M3 exist and are **rejected** (non-stable). | **9.6.1** | Satisfies AGP 9.3's `>= 9.5.0` minimum. |
| Kotlin | 2.4.10 | Released 2026-07-14, bug-fix release for 2.4.0. | **2.4.10** | Confirmed stable. |
| KSP | 2.3.5 | **Stale.** KSP 2.3.10 published 2026-07-10. Since KSP 2.3.0 the version is **decoupled** from the Kotlin compiler version (old `<kotlin>-<ksp>` scheme retired). | **2.3.10** | Deliberate upgrade under non-negotiable rule 3 (newer stable + migration understood). Migration impact: none for this project - plain version bump, KSP1 code paths already removed upstream in 2.3.0. |
| Java toolchain | 17 | AGP 9.3 default and minimum JDK is 17. | **17** | |
| compileSdk / targetSdk | 37 | AGP 9.3 supports up to API 37. | **37** | |
| minSdk | 26 | - | **26** | Per brief. |
| Build Tools | - | AGP 9.3 default 36.0.0 | **default** | Not pinned; AGP-managed. |

## AndroidX / libraries

| Component | Audited | Verified | Adopted | Note |
|---|---|---|---|---|
| Compose BOM | 2026.06.01 | Published 2026-07-01, latest stable BOM. | **2026.06.01** | Governs compose-ui/foundation/runtime/animation (1.11.4). |
| Compose Material 3 | 1.4.0 | Stable, updated 2026-07-15. 1.5.0-alpha24 rejected. | **1.4.0** | Not BOM-pinned to an unstable line; declared explicitly. |
| Material 3 Adaptive | - | Stable channel, aligned with M3 1.4.0. | **stable channel** | `androidx.compose.material3.adaptive:*` for NavigationSuiteScaffold / list-detail. |
| Core KTX | 1.19.0 | Stable. | **1.19.0** | |
| Activity Compose | 1.13.0 | Stable. | **1.13.0** | |
| Lifecycle | 2.11.0 | Stable. | **2.11.0** | runtime-compose, viewmodel-compose, process, service. |
| Room | 2.8.4 | Stable. | **2.8.4** | KSP, schema export on, migration tests. |
| Media3 | 1.10.1 | Stable. **1.11.0-rc01 / -beta01 / -alpha01 exist and are rejected.** | **1.10.1** | exoplayer, session, ui, ui-compose, datasource-okhttp. |
| WorkManager | 2.11.2 | Stable. | **2.11.2** | |
| DataStore | 1.2.1 | Stable. | **1.2.1** | Preferences DataStore. SharedPreferences forbidden. |
| Coil | 3.5.0 | Stable. | **3.5.0** | `coil-compose` + `coil-network-okhttp`. |
| Jsoup | 1.22.2 | Stable. | **1.22.2** | |
| OkHttp | 5.4.0 | Stable. | **5.4.0** | BOM-managed with mockwebserver. |
| Navigation 3 | stable channel | Stable channel. | **stable channel** | Type-safe keys, `NavDisplay`, rememberNavBackStack. |
| Paging 3 | stable channel | Stable channel. | **stable channel** | `paging-runtime` + `paging-compose`. |
| Hilt | - | Stable channel, KSP-compatible. | **stable channel** | + `hilt-navigation-compose`, `hilt-work`. |
| kotlinx.serialization | - | Stable, tracks Kotlin 2.4.x. | **stable channel** | JSON. |
| kotlinx.coroutines | - | Stable. | **stable channel** | + `-test`. |

## Test / quality tooling

| Component | Adopted | Purpose |
|---|---|---|
| JUnit4 | stable | Unit + instrumentation runner. |
| kotlinx-coroutines-test | stable | Deterministic virtual time. |
| Turbine | stable | Flow assertions. |
| MockWebServer (OkHttp 5 BOM) | 5.4.0 | Downloader/network scenarios. |
| Room testing | 2.8.4 | `MigrationTestHelper`. |
| Compose UI test | Compose BOM | `createAndroidComposeRule`. |
| Macrobenchmark + Baseline Profile | stable | Startup, scroll, jank. |
| Roborazzi | stable | Screenshot tests at compact/medium/expanded. |
| Detekt | stable | Static analysis, no baseline. |
| Spotless + ktlint | stable | Deterministic formatting. |
| Gradle dependency verification | built-in | `gradle/verification-metadata.xml`. |

## Deviations from the audited list

1. **KSP 2.3.5 -> 2.3.10.** The audited pin is behind the stable channel. Rule 3 requires
   upgrading when a newer stable version is compatible and the migration is understood.
   KSP versions are no longer tied to Kotlin versions, so 2.3.10 is valid with Kotlin 2.4.10.
2. **Material 3 declared explicitly at 1.4.0** rather than inherited implicitly, so the
   Compose BOM can be advanced without silently pulling an unstable Material 3 line.

## Open risk: AGP / Gradle pairing

AGP 9.3's published compatibility table states a Gradle minimum of **9.5.0**; the adopted
Gradle 9.6.1 satisfies it. However this pairing has **not been executed** in this environment
(see `docs/VERIFICATION_STATUS.md`). The first action on a machine with network access must be:

```bash
./gradlew --version           # confirm Gradle 9.6.1 + JDK 17
./gradlew :app:dependencies   # confirm resolution of every pin above
```

If AGP 9.3.1 turns out not to be published (only 9.3.0 was directly confirmed in the release
notes), change `agp` in `gradle/libs.versions.toml` to the newest stable 9.3.x and re-run.
No business logic depends on that value.

## Non-adopted, with reason

| Considered | Rejected because |
|---|---|
| Gradle 9.7.0-RC1 / -M3 | Not stable. |
| Media3 1.11.0-rc01 | Not stable. |
| Compose Material3 1.5.0-alpha24 | Not stable. |
| Retrofit | The source exposes **no** usable REST API for `series`/`movies` (see `SOURCE_CONTRACT.md`, capability probe). Adding Retrofit for no REST surface would be dead weight. |
| SharedPreferences | Forbidden by the brief; DataStore adopted. |
| Exact alarms / boot receiver | No documented requirement survives scrutiny; WorkManager + UIDT cover the cases. See `docs/adr/0002-download-execution.md`. |
