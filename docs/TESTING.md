# TESTING

## Two test tiers, and why

| Tier | Runs where | Executed in the authoring env? |
|---|---|---|
| **Logic core** — pure Kotlin/JVM, zero Android and zero third-party deps | `tools/verify-logic-core.sh` with a standalone Kotlin compiler | **Yes — 247/247 passing** |
| **Gradle suite** — Jsoup, Room, MockWebServer, Compose, instrumentation, Macrobenchmark | `./gradlew` | **No** — no JDK, no Android SDK, no Maven access (see `VERIFICATION_STATUS.md`) |

The split is deliberate. Rather than ship the riskiest logic untested, it is written
dependency-free so it genuinely executes. A purity guard fails the harness if any logic-core file
acquires an `android.*`, `androidx.*`, `okhttp3.*`, `org.jsoup.*`, `dagger.*` or
`kotlinx.coroutines.*` import, so the verified core cannot silently erode.

## Running

```bash
# Executable here and everywhere
tools/verify-logic-core.sh          # purity guard + consistency guard + 247 tests
tools/check-source-consistency.py   # cross-file invariants (7 checks)

# Requires a real toolchain
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
./gradlew detekt spotlessCheck
./gradlew :app:connectedDebugAndroidTest
./gradlew :app:assembleRelease :app:bundleRelease
./gradlew qualityGate          # format + detekt + unit tests + lint
```

### Bootstrapping the harness on a network-restricted machine

```bash
pip3 install --break-system-packages jdk4py==17.0.9.2     # JRE 17
mkdir -p ~/.kotlinc && cd ~/.kotlinc && npm pack kotlin-compiler@2.4.10 && tar xzf *.tgz
```

## Logic-core coverage (executed)

| Suite | Cases | What it protects |
|---|---:|---|
| UrlPolicy / canonicalisation | 11 | Percent-encoded Persian slugs, credential rejection, dot segments, default ports |
| ContentType derivation | 5 | Movies never sent as `type=series`; archive roots rejected |
| AnimeId identity | 5 | Stable IDs; no raw URL in a navigation key |
| HostAllowlist | 6 | Lookalike-host bypass (`evil-example.com`), full redirect-chain validation |
| Base64Codec | 5 | Padding, whitespace, URL-safe alphabet, malformed input |
| MiniJson strictness | 8 | Bounded depth/size, control chars, trailing garbage |
| QualityPayloadDecoder | 16 | Valid/empty/malformed payloads, untrusted hosts, auth gate, URL never in `toString` |
| QualityLabel + selector | 6 | Persisted default quality honoured; never silently upgrades |
| ContentRange parsing | 3 | Malformed and impossible ranges |
| Range segmentation | 9 | Contiguity, no lost bytes, 1-byte file, over-segmentation |
| Server capability probing | 9 | 206-only, weak-validator rejection, 200 fallback |
| Segment response validation | 6 | **A range-ignorant server cannot corrupt a file** |
| Validator-aware resume | 7 | ETag change never appends new bytes to old |
| Retry policy and backoff | 12 | No blanket 4xx retry, `Retry-After`, jitter, one link refresh |
| Scheduling windows | 7 | **Midnight-crossing windows** |
| Download constraints | 5 | All violations reported at once |
| Watch progress keys | 7 | Per-episode independence; empty global key impossible |
| Playback rules | 9 | 30s resume floor, 95% completion, no near-end resume |
| Auto-play bounds | 8 | Cannot advance past the final episode |
| Redaction | 9 | Signed URLs never reach logs or diagnostics |
| Persian text normalisation | 13 | Arabic/Persian yeh + kaf unification, digit folding |
| Download state machine | 11 | Illegal transitions; process-death reconciliation |
| HolySect URL builder | 15 | `/page/N/` form, `%20` not `+`, movie player type |
| Catalog filter identity | 5 | Pagination partitions cannot collide |
| Poster srcset selection | 9 | **Comma-bearing `data:` URIs** |
| Rating extraction | 8 | **84% never becomes 8.4/10** |
| Genre taxonomy | 6 | **`/seriegenre/` vs `/genre/`** |
| Mode derivation | 7 | Real Persian labels |
| Season/episode numbers | 6 | Returns null rather than guessing |
| Authorization gate | 4 | Captured live strings |
| Design token contrast | 10 | WCAG AA asserted, not merely claimed |

**Total: 247 cases, 31 suites, exit 0.**

## Two real defects the harness caught

1. **Over-broad redaction.** A one-character `"e"` hint matched `page`, `type` and `order` as
   substrings, which would have redacted the entire catalog query from every diagnostic and made
   parser-health reports useless. Fixed by splitting substring hints (≥3 chars) from exact-match
   short names.

2. **srcset comma splitting.** Splitting on `,` shreds a `data:image/gif;base64,...` placeholder
   and mistakes its base64 tail for a real image URL — exactly the markup WordPress lazy-loading
   emits. Replaced with the HTML srcset tokenising algorithm.

Both survived review and died to an executed test.

## Gradle suite (written, not executed here)

- `HolySectParserFixtureTest` — 26 cases over the committed fixtures.
- Room: DAO behaviour, foreign keys, unique constraints, Flow emissions, every migration.
- MockWebServer: valid 206, server ignores Range, wrong `Content-Range`, ETag change mid-resume,
  connection drop, continuation, 401→refresh, 429 + `Retry-After`, unknown length, finalization
  failure, cancel, pause/resume, process recreation, duplicate enqueue, insufficient storage.
- Compose: five states per screen, search cancellation, out-of-order prevention, favorite opens
  with a valid URL, accordion collapsed by default, no N+1 posters, RTL, 200% font scaling,
  TalkBack semantics, 48dp targets.
- Screenshot: compact / medium / expanded.
- Macrobenchmark: cold + warm startup, catalog scroll, details open, active-download screen.

## CI

See [`ci/README.md`](../ci/README.md). The `logic-core` job needs no Android SDK and therefore
runs on any runner; the remaining jobs cover the Gradle gates.

## Fixtures

`app/src/test/resources/fixtures/` — each file labelled **CAPTURED** or **SYNTHETIC** in its
README. The distinction is never blurred: a synthetic fixture proves the parser matches the
written contract, not that the contract matches reality.
