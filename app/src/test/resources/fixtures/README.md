# Parser fixtures - provenance

Every fixture in this directory is labelled **CAPTURED** or **SYNTHETIC**. The distinction is
never blurred, because a synthetic fixture can only prove that the parser matches the *written*
contract - not that the contract matches reality.

## CAPTURED

Real bytes observed from the live source on **2026-07-27**, sanitised.

| File | What it is |
|---|---|
| `player_auth_gate.html` | The verbatim body returned by `GET /player.php?...` for an unauthenticated request: `لینک پخش یافت نشد یا دسترسی مسدود است.` This is the single most important fixture in the project, because it is the state a real user without an account will actually hit. |
| `episode_row_auth_gate.html` | The verbatim gate rendered on episode rows: `برای دانلود/پخش باید ثبت‌نام کنید یا وارد شوید` plus its `/sign-in/` link. |

Sanitisation applied: analytics scripts, ad markup, inline session identifiers and cookie values
removed. No signed URL was present to remove - the gate returns before any is emitted.

## SYNTHETIC (structure-faithful)

Built by hand from **observed page structure** (element roles, class names, ordering, Persian
label text, percent-encoded slugs, the duplicate-card pattern, the split genre taxonomy). These
exercise the parser contract but are not byte-for-byte site output.

| File | Covers |
|---|---|
| `catalog_page.html` | Catalog grid, duplicate cards, archive-root links, lazy-loaded posters, both rating scales, dub/sub chips |
| `search_results.html` | Search result shell |
| `search_empty.html` | Zero-result search - a legitimate Empty state, not an error |
| `series_detail.html` | Series detail: `postid-` body class, seasons, episode rows, `/seriegenre/` links |
| `movie_detail.html` | Movie detail: no season markup, `/genre/` links, single download box |
| `catalog_changed_markup.html` | Markup drift - selectors miss, parser must degrade, not crash |

## SYNTHETIC (contract-derived) - NOT verified against reality

These describe the **success** shape of the player payload, which is behind the site's login and
therefore could not be observed. They are derived from the written contract in
`docs/SOURCE_CONTRACT.md` §5.

| File | Covers |
|---|---|
| `player_valid.html` | Well-formed `qualityList = dmDecodeData("<base64>")` with three renditions |
| `player_no_quality.html` | Well-formed payload with an empty array |
| `player_malformed_base64.html` | Base64 that cannot decode |
| `player_malformed_json.html` | Valid Base64 wrapping invalid JSON |
| `player_changed_markup.html` | The expression is absent entirely |

> **Consequence, stated plainly:** F-06 movie playback and F-10..F-14 link resolution are
> implemented and unit-tested against these fixtures, but they are **NOT verified against a real
> authorized payload**. The brief requires a real authorized fixture before declaring movie
> playback complete, so it is **not declared complete**. See `docs/VERIFICATION_STATUS.md` §4.

## Refreshing fixtures

When the source's markup changes:

1. Increment `ParserContract.VERSION`.
2. Re-capture, sanitise, and record the capture date here.
3. Update the fixture tests; a failing fixture test is the intended early warning.
4. Never edit a fixture merely to make a failing test pass.
