# Sect Stream (فرقه استریم)

A Persian-first, RTL Android client for discovering, searching, legally streaming, reliably
downloading and playing **authorized** anime and donghua content, online and offline.

> **Legal position.** This app exposes only data and content the user is authorized to access.
> It respects the source's terms, copyright and rate limits, and it never bypasses login,
> paywalls, DRM, anti-bot systems, token protection or access controls. Where authorization is
> unavailable, the dependent capability is **disabled with a clear explanation** rather than
> circumvented.

---

## Read this first

Two facts shape everything in this repository, and both are documented rather than hidden:

**1. The authoring environment could not build Android.** No JDK, no Android SDK, and no network
route to Maven Central, `dl.google.com` or Gradle's distribution service. Gradle-based gates
(`assembleDebug`, `lint`, instrumentation, Macrobenchmark) were therefore **not executed**.
Every gate's true status is recorded in **[docs/VERIFICATION_STATUS.md](docs/VERIFICATION_STATUS.md)**.

To avoid shipping untested logic, the most defect-prone code is written dependency-free and is
**really compiled and really executed**:

```bash
tools/verify-logic-core.sh
# TOTAL: 247/247 cases passed across 31 suites
```

This caught two genuine bugs — see [docs/TESTING.md](docs/TESTING.md).

**2. Playback and downloads are behind the source's login.** `player.php` returns
`لینک پخش یافت نشد یا دسترسی مسدود است.` and episode rows render
`برای دانلود/پخش باید ثبت‌نام کنید یا وارد شوید`. The app detects this gate, disables the
dependent capability, and explains why. Movie playback is consequently **not declared complete**,
because the brief requires a real authorized fixture before that claim may be made.

---

## What the live source actually does

Probing on 2026-07-27 corrected three points in the original written contract:

| Written contract | Reality |
|---|---|
| Genres are links containing `/genre/` | Series use **`/seriegenre/`**, movies use `/genre/`. A `/genre/`-only selector loses **every** series genre. |
| Paginate with `&paged=N` | The site rewrites this to **`/page/N/`** and emits `page=` on prev links. |
| Prefer WordPress REST if types are exposed | `wp/v2/types` exposes **no** `series`/`movies` types, so REST is **refuted by capability probe**. |

Full detail, with evidence levels (OBSERVED / CONTRACT-ONLY / REFUTED) per claim, in
**[docs/SOURCE_CONTRACT.md](docs/SOURCE_CONTRACT.md)**.

## Architecture

Layered, offline-first, unidirectional. **Room is the single source of truth** — including for
the download queue, which is what makes recovery after process death, reboot and app update fall
out naturally instead of being bolted on.

```
Compose UI → ViewModel (immutable UiState) → domain interfaces → data (Room, OkHttp, WorkManager)
```

See **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)** and the ADRs:
[storage](docs/adr/0001-storage.md) · [download execution](docs/adr/0002-download-execution.md) ·
[navigation](docs/adr/0003-navigation.md).

## Stack

Kotlin 2.4.10 · AGP 9.3.1 · Gradle 9.6.1 · compileSdk/targetSdk 37 · minSdk 26 · JDK 17 ·
Compose BOM 2026.06.01 · Material 3 1.4.0 · Media3 1.10.1 · Room 2.8.4 · WorkManager 2.11.2 ·
DataStore 1.2.1 · Coil 3.5.0 · OkHttp 5.4.0 · Jsoup 1.22.2 · Navigation 3 · Paging 3 · Hilt.

Every pin was re-verified against its official release channel; one stale pin (KSP 2.3.5 →
2.3.10) was corrected. **[docs/VERSION_MATRIX.md](docs/VERSION_MATRIX.md)**.

## Building

```bash
./gradlew :app:assembleDebug
./gradlew qualityGate                    # format + detekt + unit tests + lint
./gradlew :app:assembleRelease           # R8 + resource shrinking
```

Release signing loads **only** from injected material — `keystore.properties` (git-ignored) or
`SECTSTREAM_*` environment variables. The build logs `SIGNED` or `UNSIGNED` explicitly at
configuration time so an unsigned artifact can never be mistaken for a signed one.

## Continuous integration

The full pipeline lives in [`ci/github-actions-ci.yml`](ci/github-actions-ci.yml). It is parked
there rather than under `.github/workflows/` because the automation account that produced this
branch lacks the GitHub `workflows` permission; [`ci/README.md`](ci/README.md) explains how to
activate it in one command.

## Documentation

| Document | Contents |
|---|---|
| [VERIFICATION_STATUS](docs/VERIFICATION_STATUS.md) | **What was and was not executed** |
| [SOURCE_CONTRACT](docs/SOURCE_CONTRACT.md) | Endpoints, selectors, evidence levels, the auth gate |
| [ARCHITECTURE](docs/ARCHITECTURE.md) | Layers, invariants, threading, error model |
| [FEATURE_MATRIX](docs/FEATURE_MATRIX.md) | F-01…F-42 → code and tests |
| [TESTING](docs/TESTING.md) | Both test tiers, coverage, the bugs found |
| [VERSION_MATRIX](docs/VERSION_MATRIX.md) | Verified versions and deviations |
| [DESIGN](docs/DESIGN.md) | Tokens, contrast ratios, wireframes, motion |
| [PRIVACY](docs/PRIVACY.md) | What is stored, backed up and redacted |
| [TROUBLESHOOTING](docs/TROUBLESHOOTING.md) | Common failures and their real causes |
| [USER_GUIDE](docs/USER_GUIDE.md) | How to use the app |
