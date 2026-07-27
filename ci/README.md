# CI pipeline

`github-actions-ci.yml` is the complete pipeline for this project. It is kept here rather than
at `.github/workflows/ci.yml` for one practical reason: the automation account that produced this
branch does not hold the GitHub `workflows` permission, so a push containing a workflow file is
rejected outright. Parking it here keeps the definition under review with the rest of the change.

## Activating it

```bash
mkdir -p .github/workflows
git mv ci/github-actions-ci.yml .github/workflows/ci.yml
git commit -m "ci: activate pipeline"
```

Do this from an account or token that holds the `workflows` scope.

## What it runs

| Job | Trigger | Gates |
|---|---|---|
| `logic-core` | every PR and push | Source consistency (7 checks) + 247 dependency-free tests. **Needs no Android SDK**, so it runs on any runner. |
| `pull-request-gate` | every PR and push | `spotlessCheck` → `detekt` → `clean :app:assembleDebug` → `:app:testDebugUnitTest` (includes parser fixture and Room migration tests) → `:app:lintDebug` (zero errors, no baseline) → dependency verification |
| `instrumentation` | every PR and push | Compose and instrumentation tests on an API 34 emulator |
| `release` | push to `main` | `assembleRelease` + `bundleRelease` with R8 and resource shrinking, then **explicitly reports whether the artifacts are SIGNED or UNSIGNED** |

## Signing

Signing material is read only from the secret store, never from the repository:

| Secret | Purpose |
|---|---|
| `SECTSTREAM_KEYSTORE_BASE64` | base64-encoded release keystore |
| `SECTSTREAM_STORE_PASSWORD` | keystore password |
| `SECTSTREAM_KEY_ALIAS` | key alias |
| `SECTSTREAM_KEY_PASSWORD` | key password |

When these are absent the release build still succeeds and the job summary states plainly that
the artifacts are **UNSIGNED**, so an unsigned build can never be mistaken for a signed one.

## Running the gate locally

```bash
tools/verify-logic-core.sh          # runs everywhere, including offline
tools/check-source-consistency.py
./gradlew qualityGate               # needs a real toolchain
```
