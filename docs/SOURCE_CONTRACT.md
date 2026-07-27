# SOURCE_CONTRACT

Source adapter contract for **Sect Stream**.

- **Source identifier:** `holysect`
- **Default base URL:** `https://animeandsubholysect.top` (injected via `BuildConfig` + `SourceConfig`)
- **Parser contract version:** `1` (`ParserContract.VERSION`)
- **Live probing performed:** 2026-07-27

## Evidence legend

Every claim below carries its evidence level. This is required by the Phase 0 gate:
*"Production code contains no guessed endpoint presented as verified."*

| Level | Meaning |
|---|---|
| **OBSERVED** | Directly fetched from the live site on 2026-07-27 and the described structure was present. |
| **CONTRACT-ONLY** | Specified by the brief; **could not be observed** because the response is behind authorization. Implemented, but not confirmed. |
| **REFUTED** | The brief's description was checked and found **not to match** the live site. The correction is documented and implemented. |

---

## 1. Access policy and legality

`GET /robots.txt` - **OBSERVED**:

```
User-agent: *
Disallow: /wp-admin/
Allow: /wp-admin/admin-ajax.php

Sitemap: https://animeandsubholysect.top/sitemap_index.xml
```

Catalog, search and detail pages are **not** disallowed. `/wp-admin/` is never requested by
this app. A sitemap index is published and is a legitimate discovery surface.

**Authorization boundary.** Playback and download links are gated behind the site's own login.
The app **must not** attempt to defeat that gate. When the gate is detected the dependent
capability is disabled with a user-facing explanation. See §7.

**Rate limits.** No documented numeric limit. The client self-imposes a conservative policy
(§8) so the source is not stressed.

---

## 2. Endpoints

### 2.1 Catalog - **OBSERVED**

```
GET /?ad-s=1&type={TYPE}&genr={GENRE}&countr={COUNTRY}&cat={CATEGORY}
    &hasdub={on|off}&hassub={on|off}&hasplay={on|off}
    &order={updated|news}&paged={PAGE}
```

- `TYPE` supports at least `series` and `movies`. **OBSERVED** for both.
- Empty facet values are accepted and are simply omitted/blank.

**REFUTED - pagination rewrites the path.** Requesting `…&paged=2` results in the canonical
form `…/page/2/?…`, and the site's own "previous page" control emits **`page=`**, not `paged=`.

```
request : /?ad-s=1&type=series&order=news&paged=2
resolved: /page/2/?ad-s=1&type=series&genr&countr&hasdub=off&hassub=on&hasplay=on&order=news
prev-link: /page/2/?...&page=1
```

The adapter therefore builds `/page/{n}/` directly for `n > 1` and tolerates **both**
`paged` and `page` when interpreting links. Implemented in `HolySectUrlBuilder`.

### 2.2 Search - **OBSERVED**

```
GET /?s={URL_ENCODED_QUERY}
```

Verified with Latin (`?s=nezha`) and Persian (`?s=%D9%86%DA%98%D8%A7` = «نژا») queries.
Persian returned both `Ne Zha` and `Ne Zha 2`; the Latin transliteration `nezha` returned
**zero** results. This is a real behaviour of the source and matters for UX:

> A Persian-first search box must not treat "no results for a Latin transliteration" as an
> error state. It is a legitimate **Empty** state.

Search results are rendered inside the same advanced-search shell as the catalog, so the same
card selectors apply.

### 2.3 Detail pages - **OBSERVED**

```
/series/{slug}/
/movies/{slug}/
```

Slugs are frequently **percent-encoded Persian**, e.g.
`/series/%d8%a7%d8%b1%d8%a8%d8%a7%d8%a8%d8%a7%d9%86-%da%a9%d9%87%d9%86-ancient-lords/`.
Canonicalisation must **not** decode-then-recode these; the encoded form is the identity.

### 2.4 Player - **OBSERVED (as an authorization gate)**

```
GET /player.php?post_id={POST_ID}&type={CONTENT_TYPE}&t=1&s={SEASON}&e={EPISODE}&mode={MODE}
```

Live response for an unauthenticated request:

```
لینک پخش یافت نشد یا دسترسی مسدود است.
```

The success-shape of this endpoint - i.e. the `qualityList = dmDecodeData("…")` payload - is
**CONTRACT-ONLY**. It is implemented exactly as specified but has not been observed.

`CONTENT_TYPE` is derived from the canonical detail URL (`/series/` -> `series`,
`/movies/` -> `movie`). **It is never hard-coded to `series`.** See `ContentType.fromCanonicalUrl`.

### 2.5 WordPress REST - **REFUTED as a data source**

`GET /wp-json/wp/v2/types` - **OBSERVED**. The exposed types are:

```
post, page, attachment, nav_menu_item, wp_block, wp_template, wp_template_part,
wp_global_styles, wp_navigation, wp_font_family, wp_font_face, rank_math_schema
```

**There is no `series` type and no `movies` type.** The brief permits REST *only if* those
custom types are actually exposed via `wp/v2/types`. They are not.

**Decision:** the capability probe (`RestCapabilityProbe`) implements exactly this check and
**returns unsupported for this source today**. The HTML adapter is the only active path. The
probe is retained (not deleted) so that if the operator later exposes those types, REST can be
enabled without touching business logic. This is a real capability detector, not a stub: it
performs the request and evaluates the response.

---

## 3. Catalog and search card parsing

Candidate selector (**OBSERVED** to match real cards):

```
a[href*=/series/], a[href*=/movies/]
```

Rejection rules:

1. Reject archive roots `/series/` and `/movies/` exactly (**OBSERVED** in the site's own nav,
   which links to `/movies/` and `/series/` as "all" pages).
2. Reject `#`, `javascript:`, and non-http(s) schemes.
3. Resolve to absolute canonical URL against the base; normalise to a trailing slash.
4. De-duplicate by canonical URL. **OBSERVED necessity:** the home page renders the same
   featured titles **twice** (a carousel and a grid). Without de-duplication the home feed
   shows visible duplicates.

Title fallback order: `h2` -> `h3` -> `h4` -> `.title` / `.name` -> anchor text -> `title`
attribute. **OBSERVED:** cards commonly carry the English title in a `<strong>`-styled node
with the Persian+English full title in the anchor's `title` attribute.

Poster fallback order: `data-src` -> `data-lazy-src` -> best `srcset` candidate -> `src`.
`data:` URIs are rejected as placeholders.

Latest-episode / status fallback order: `.ep-num` -> `.badge` -> `.status`.
**OBSERVED** additional real signals on cards: a completion percentage (e.g. `84%`), and
dub/sub chips («دوبله» / «زیرنویس»). These are captured where present and left `null` otherwise.

`contentType` is derived from the URL path and persisted. **Never inferred from the title.**

All selectors live in **one** versioned `ParserContract`. No selector string is duplicated in a
repository or a screen.

---

## 4. Detail parsing

| Field | Strategy | Evidence |
|---|---|---|
| `postId` | body class `postid-(\d+)` -> `link[rel=shortlink]` `?p=` -> `[data-post]` | CONTRACT-ONLY (page is served but the numeric id was not exposed in the converted view; all three fallbacks implemented and unit-tested) |
| poster | `img.attachment-post_cover` -> `img.wp-post-image` -> `og:image` | OBSERVED (a sized poster `…-175x310.jpg` is present) |
| title | `h1` -> `.entry-title` -> `og:title` | OBSERVED (`مرتد جاودانه Renegade Immortal`) |
| synopsis | `p.post-excerpt` -> `.wae-excerpt-content p` -> `meta[name=description]` | OBSERVED |
| genres | see below | **REFUTED - corrected** |
| rating | `.imdb-rate` -> `.rating` -> `.score`; **null if absent** | OBSERVED, with a correction (below) |
| seasons | `details.season`, `summary.season__summary`, `.ep-row` | CONTRACT-ONLY for the exact class names; the season/episode *content* is OBSERVED |

### 4.1 REFUTED: genre taxonomy is split by content type

The brief says genres are "links containing `/genre/`". Live:

- **series** detail -> `/seriegenre/{slug}/` e.g. `/seriegenre/اکشن/`
- **movies** detail -> `/genre/{slug}/` e.g. `/genre/اکشن/`

A `/genre/`-only selector **silently loses every series genre**. The parser matches
`a[href*=/genre/], a[href*=/seriegenre/]` and normalises both into one genre model.

Two further taxonomies exist and are **not** genres; conflating them would pollute the model:

- `/movie_cats/{slug}/` - category (e.g. `donghua`, `anime-chinese`, `action`)
- `/country/{slug}/`, `/release/{year}/`, `/language/{slug}/`

### 4.2 Rating: two independent scales

**OBSERVED** two distinct numbers on the same card/detail:

- a percentage, e.g. `98%` (site-local approval score)
- an out-of-ten score, e.g. `9.9/10`, labelled `MAL` or `IMDb`

Many titles have the percentage but **no** `/10` score (e.g. *Ancient Lords*, *The Supreme
Dantian*). The model keeps `rating` (0-10, nullable) and `approvalPercent` (0-100, nullable)
**separate**, and never derives one from the other. A missing score stays `null` and renders as
«نامشخص». Fabricating `8.4/10` from `84%` is explicitly forbidden and is unit-tested against.

### 4.3 Movies have no season markup

**OBSERVED:** the movie detail page renders a single download box
(«دانلود فیلم / زیرنویس چسبیده»), not a season list. The adapter therefore synthesises exactly
one **movie playback unit** (`seasonKey = "movie"`, `episodeNumber = 1`) and the UI renders no
season selector for movies.

### 4.4 `mode` derivation

**OBSERVED** labels on episode rows and download boxes:

| Label | Meaning | `mode` |
|---|---|---|
| «زیرنویس سافت‌ساب» | soft subtitle | `softsub` |
| «زیرنویس چسبیده» | hard/burned-in subtitle | `hardsub` |
| «دوبله» | Persian dub | `dub` |
| «زیرنویس» (bare) | subtitled, unspecified | `sub` |

Derivation prefers an explicit `data-mode` attribute, then these trusted labels, and only then
falls back to the documented default `sub`. The fallback is deliberate, documented here, and
**unit-tested** (`ModeDerivationTests`).

---

## 5. Player quality payload - CONTRACT-ONLY

Expected shape:

```js
qualityList = dmDecodeData("<BASE64>")
```

Processing rules (all implemented and unit-tested against synthetic fixtures):

1. Extract via a bounded, anchored regex - never a catastrophic-backtracking pattern.
2. Base64-decode as **UTF-8**.
3. Parse the decoded JSON **array**.
4. Per item: `html` (user-facing label), `url`, `default`, optional MIME/size.
5. Accept **only** `http` / `https`.
6. Validate the initial host **and every redirect hop**, including the final one, against a
   configurable source/CDN allowlist.
7. Treat the URL as **opaque and temporary**: never logged, never auto-copied, never in
   diagnostics or crash reports.
8. Persist `fetchedAt` + refresh policy. **No fixed six-hour assumption.**
9. Refresh on configured expiry, or on HTTP **401 / 403 / 410**.
10. Never long-cache an empty/failed result. Negative caching is short (60s), explicit and
    observable.

**Not observed.** No real payload was available (see §7). Movie playback is consequently
**not declared complete**.

---

## 6. Parser health

Every parse emits a structured `ParserHealth`: parser version, per-selector hit/miss, missing
required fields, and a duration. It contains **no URLs, no query strings and no tokens** -
enforced by `Redaction` and unit-tested. Health data drives the Settings > Diagnostics screen
(F-42) and makes silent markup drift visible instead of surfacing as an empty list.

---

## 7. Authorization gate (the real limitation)

**OBSERVED, verbatim:**

- `player.php` -> `لینک پخش یافت نشد یا دسترسی مسدود است.`
- episode rows -> `برای دانلود/پخش باید ثبت‌نام کنید یا وارد شوید` + `/sign-in/`

The app:

- **detects** this gate (`AuthorizationGateDetector`, unit-tested against the real captured string),
- maps it to a first-class `SourceError.AuthorizationRequired`,
- **disables** play/download affordances and shows a clear Persian explanation with a link to
  the source's own sign-in page,
- **never** attempts to bypass, brute-force, replay or forge credentials.

Consequences for the feature matrix: **F-10, F-11, F-12, F-13, F-14, F-25, F-28..F-33** are
implemented but **cannot be verified end-to-end** without an authorized session. Tracked in
`docs/FEATURE_MATRIX.md` and `docs/VERIFICATION_STATUS.md`.

---

## 8. Network policy

| Setting | Value | Rationale |
|---|---|---|
| connect timeout | 15 s | Source latency observed to exceed 10 s. |
| read timeout | 45 s | |
| call timeout | 60 s | |
| max concurrent requests to HTML host | **2** | Politeness; enforced by a dedicated `Dispatcher` rule. |
| retry | transient + idempotent only, exponential backoff **with jitter** | Never blanket-retry 4xx. |
| `Retry-After` | respected | Both delta-seconds and HTTP-date forms. |
| conditional GET | `ETag` / `Last-Modified` / `Cache-Control` consumed | |
| `User-Agent`, `Referer` | attached **only** for allowlisted source/CDN hosts | Never leaked to third parties. |
| cleartext | disabled globally | HTTPS only. |
| cancellation | every call cancellable; coroutine cancellation closes the call | |

Search: `trim` -> **350 ms** debounce -> `distinctUntilChanged` -> `flatMapLatest`, so a stale
response can never overwrite a newer one.

Stale-while-revalidate: serve healthy Room data immediately, refresh in background, and on
refresh failure **retain the stale data with an explicit stale indicator** rather than blanking.

---

## 9. Fixtures

`app/src/test/resources/fixtures/` - see its `README.md` for the provenance of each file.
Fixtures are labelled **CAPTURED** or **SYNTHETIC**; the distinction is never blurred.

| Fixture | Provenance |
|---|---|
| `player_auth_gate.html` | **CAPTURED** - the real gate response |
| `catalog_page.html`, `search_results.html`, `series_detail.html`, `movie_detail.html` | **SYNTHETIC**, structured from OBSERVED page structure |
| `player_valid.html`, `player_no_quality.html`, `player_malformed_base64.html`, `player_malformed_json.html`, `player_changed_markup.html` | **SYNTHETIC** - contract-derived; the real success payload is unobservable |
