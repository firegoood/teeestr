# ADR 0003 - Navigation

- **Status:** Accepted
- **Date:** 2026-07-27

## Context

The brief requires Navigation 3 with type-safe keys and state restoration, and forbids putting
a raw URL or absolute path inside a string route. It also requires that Favorites always open
through a valid `animeId` + `canonicalDetailUrl`, and that a numeric `postId` is **never**
passed as a detail URL - a real defect class this design must make impossible.

## Decision

### 1. Navigation 3 with `NavKey` data classes

Destinations are `@Serializable` data classes implementing `NavKey`, held in a
`rememberNavBackStack` and rendered by `NavDisplay`. No string route templates anywhere.

```kotlin
@Serializable data object HomeKey : NavKey
@Serializable data object SearchKey : NavKey
@Serializable data class DetailsKey(val animeId: AnimeId) : NavKey
@Serializable data class PlayerKey(
    val animeId: AnimeId,
    val seasonKey: String,
    val episodeNumber: Int,
    val mode: PlaybackMode,
) : NavKey
```

### 2. Routes carry **opaque stable IDs only**

`DetailsKey` carries an `AnimeId`, never a URL. The canonical detail URL is resolved from Room
by the ViewModel. This is what makes the Favorites defect structurally impossible: a favorite
row is a foreign key to `AnimeEntity`, and navigation cannot express "here is a URL", let alone
"here is a postId pretending to be a URL".

`AnimeId` is a value class derived deterministically from `sourceId` + canonical URL path, so it
is stable across refreshes and safe to serialise into a back stack.

### 3. `postId` never travels through navigation

`postId` is a **nullable** column on `AnimeEntity`, resolved lazily when the detail page is
parsed. It is used solely to build the `player.php` request inside the data layer. It is not a
navigation argument and not an identity.

### 4. State restoration

The back stack is `rememberNavBackStack` (saveable). Per-screen state that must survive process
death - selected season, search query, expanded accordion groups, scroll anchors - lives in
`SavedStateHandle`, not in navigation arguments.

### 5. Adaptive shell

A single `NavigationSuiteScaffold` adapts across window size classes: NavigationBar on compact,
NavigationRail/drawer on medium+, with list-detail panes on expanded for Catalog/Details and
Downloads. Top-level destinations: Home, Explore, Downloads, Library.

Top-level destination switches **preserve each tab's own back stack**.

### 6. Deep links

Deep links resolve to an `AnimeId` **before** navigating: the URL is validated against the
source host allowlist, canonicalised, upserted into Room, and only the resulting ID enters the
back stack. An unresolvable deep link shows an error state - it never navigates with a raw URL.

## Consequences

- Type-safe, compiler-checked destinations; no string parsing, no percent-encoding bugs with
  the source's Persian slugs.
- Favorites cannot open with a broken argument; the DB foreign key guarantees resolvability.
- Serialised keys stay small - important because the back stack goes through
  `onSaveInstanceState`, which has a hard size limit that raw URLs would waste.

## Alternatives rejected

- **Navigation 2 string routes.** Would require URL-encoding Persian slugs into routes - exactly
  the practice the brief forbids.
- **Passing the full domain model in the key.** Bloats saved state and duplicates the source of
  truth.
- **Passing `canonicalDetailUrl` in the key.** Puts a raw URL in a route (forbidden) and admits
  the class of bug where a `postId` is passed instead.
