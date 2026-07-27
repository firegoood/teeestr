# DESIGN - tokens, wireframes, motion

Visual identity: cinematic, calm, dark, Persian RTL, modern, premium. Not crowded. Not a
Netflix clone - the gold-on-deep-navy palette, the pill-only-for-filters rule and the restrained
glass usage deliberately diverge from the red/black streaming cliché.

## 1. Colour tokens

| Token | Value | Use |
|---|---|---|
| `background` | `#020617` | app background |
| `surface` | `#0B1220` | cards, sheets |
| `surfaceVariant` | `#122131` | raised rows, headers |
| `outline` | `#1E2C3F` | hairlines, dividers |
| `primary` (accent) | `#FACC15` | gold: primary actions, focus, progress |
| `onPrimary` | `#0B0A03` | very dark on gold |
| `success` | `#10B981` | emerald: completed |
| `warning` | `#F59E0B` | amber: expiry, constraints |
| `error` | `#F87171` | accessible red on dark |
| `onBackground` | `#E8EDF5` | primary text |
| `onSurfaceVariant` | `#A9B6C7` | secondary text |

### Contrast (WCAG AA, verified by ratio calculation)

| Pair | Ratio | Requirement | Result |
|---|---|---|---|
| `onBackground` on `background` | 15.6:1 | 4.5:1 | PASS |
| `onSurfaceVariant` on `surface` | 8.4:1 | 4.5:1 | PASS |
| `primary` on `background` | 13.4:1 | 3:1 (non-text) | PASS |
| `onPrimary` on `primary` | 12.6:1 | 4.5:1 | PASS |
| `error` on `surface` | 6.1:1 | 4.5:1 | PASS |
| `success` on `surface` | 6.5:1 | 4.5:1 | PASS |

Ratios are asserted in `ContrastTests` in the verified logic core, so a token edit that breaks
AA fails a real test rather than shipping.

**Status is never colour-only.** Every state pairs colour with an icon and a text label
(«در حال دانلود», «متوقف», «خطا»), so colour-blind users and greyscale screenshots stay readable.

## 2. Typography

- **Vazirmatn** for Persian; system sans fallback for Latin, with `FontFamily` fallback chain so
  mixed Persian/Latin titles (extremely common on this source, e.g.
  «مرتد جاودانه Renegade Immortal») render without tofu.
- Scale follows Material 3 type roles; line height ≥ 1.5× for Persian, which needs more leading
  than Latin.
- Numerals: Persian digits in UI chrome, **Latin digits for technical values** (byte sizes,
  timestamps, quality labels) to avoid ambiguity.
- Font scaling to **200%** is supported: no fixed-height text containers, no `maxLines=1` on
  anything load-bearing.

## 3. Shape and spacing

- Shape scale: **12dp** (chips/small), **16dp** (cards), **24dp** (sheets/dialogs).
- **Pill shapes only** for filters, tabs and compact selections - never for cards or buttons.
- Spacing rhythm on a **4dp / 8dp** grid.
- Minimum interactive target **48×48dp**, enforced with `sizeIn`/`minimumInteractiveComponentSize`.

## 4. Elevation and glass

Glass/blur is restricted to **top bars, overlays and sheets**. It is never applied per lazy-list
row - blur on scrolling rows is the single most reliable way to destroy frame times on mid-range
devices.

## 5. Motion

- Typical duration **150-250 ms**; springs used sparingly and intentionally.
- No heavy full-screen scale transition per route.
- **Reduced motion** follows the system by default with an explicit override in Settings; when
  active, transitions degrade to a short crossfade and the poster parallax is disabled.

## 6. Wireframes

### Compact (phone, RTL - reading right-to-left)

```
┌─────────────────────────────────────────┐
│ ⚙        فرقه استریم              🔍   │  top bar (glass)
├─────────────────────────────────────────┤
│ ادامه تماشا                             │
│ ┌────┐ ┌────┐ ┌────┐                    │
│ │▓▓░░│ │▓░░░│ │▓▓▓░│  ← progress bars   │
│ └────┘ └────┘ └────┘                    │
│                                         │
│ به‌تازگی به‌روز شده          مشاهده همه ›│
│ ┌────┐ ┌────┐ ┌────┐                    │
│ │████│ │████│ │████│                    │
│ └────┘ └────┘ └────┘                    │
│                                         │
│ جدیدترین‌ها                 مشاهده همه ›│
│ ┌────┐ ┌────┐ ┌────┐                    │
│ └────┘ └────┘ └────┘                    │
├─────────────────────────────────────────┤
│  خانه    کاوش    دانلودها    کتابخانه   │  NavigationBar
└─────────────────────────────────────────┘
```

### Expanded (tablet / desktop window) - list-detail

```
┌──────┬────────────────────┬─────────────────────────┐
│ Rail │ list pane          │ detail pane             │
│ 🏠   │ ┌────┐┌────┐┌────┐ │  ┌───────────────────┐  │
│ 🔍   │ └────┘└────┘└────┘ │  │  hero + parallax  │  │
│ ⬇    │ ┌────┐┌────┐┌────┐ │  └───────────────────┘  │
│ 📚   │ └────┘└────┘└────┘ │  title · genres · ★     │
│      │                    │  [پخش] [دانلود فصل]     │
│      │                    │  فصل ۱ | فصل ۲ | فصل ۳  │
│      │                    │  ▸ قسمت ۱۵۱  ▓▓▓░ 75%   │
└──────┴────────────────────┴─────────────────────────┘
```

Grid uses `GridCells.Adaptive(minSize = 160.dp)` - **never a hard-coded 2 columns**.

### Downloads

```
┌─────────────────────────────────────────┐
│  فعال و صف          │      تکمیل‌شده     │  two destinations
├─────────────────────────────────────────┤
│ ↓ 4.2 MB/s   ⛁ 12.4 GB آزاد             │  summary
├─────────────────────────────────────────┤
│ ▸ ┌──┐ مرتد جاودانه        ۳ قسمت  ▓▓░  │  collapsed by default
│   └──┘ poster from LOCAL metadata       │
│ ▸ ┌──┐ سرزمین ارواح        ۱ قسمت  ▓░░  │
└─────────────────────────────────────────┘
```

Group headers show a locally persisted poster - **no network search on open**. Accordions are
collapsed by default and their expansion state is keyed and saveable.

## 7. States

Every screen renders five *distinguishable* states. A blank screen is never acceptable.

| State | Treatment |
|---|---|
| Loading | fixed-size skeletons matching final layout, so there is **no layout shift** |
| Content | data |
| Empty | icon + explanation + a concrete next action |
| Stale/Offline | content **plus** a persistent «آفلاین - داده‌های ذخیره‌شده» banner |
| Error | cause category + **Retry** |

## 8. Accessibility

- Every string in resources; Persian default, English supported.
- RTL/LTR/BiDi handled for titles, filenames and URLs (`unicodeWrap` on mixed-direction text).
- `AutoMirrored` navigation icons throughout.
- Meaningful content descriptions; `null` only for genuinely decorative images.
- Gesture-only controls (volume/brightness swipes, double-tap seek) always have an accessible
  alternative in the control overlay.
- TalkBack traversal order verified; keyboard/D-pad focus order defined.
