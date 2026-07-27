# USER GUIDE

## Getting around

The app has four main areas, laid out right-to-left:

- **خانه (Home)** — Continue Watching, Recently Updated, Newest
- **کاوش (Explore)** — search and filters
- **دانلودها (Downloads)** — Active/Queue and Completed
- **کتابخانه (Library)** — Favorites and History

On tablets, foldables and desktop windows the bar becomes a rail and lists open side-by-side with
detail. Orientation is never forced on large screens.

## Search

Type and results appear automatically after a short pause. Search is **Persian-first**: the
source indexes Persian titles, so «نژا» finds films that `nezha` does not. A Latin transliteration
returning nothing is normal, not a failure.

Recent searches are kept locally and can be cleared.

## Watching

Open a title, pick a season, tap an episode. **پخش** starts from the beginning;
**ادامه** appears when you are more than 30 seconds in and not near the end.

In the player:

- swipe vertically on the **right** for volume, on the **left** for brightness (both also have
  on-screen controls for accessibility)
- double-tap to seek 10 seconds
- lock the controls to avoid accidental touches
- **پخش قسمت بعد** counts down and can always be cancelled; it never advances past the final episode

Progress is remembered **per episode and per mode** — dubbed and subtitled versions track
separately. An episode is marked watched at 95%.

## Downloading

**دانلود کل فصل** queues an entire season as a persistent batch that survives leaving the screen.
Each item shows progress, speed and remaining time.

- Groups are collapsed by default; tap to expand.
- Pause, resume, cancel, retry and reorder from the row.
- Completed items can be played, shared or deleted (deletion asks first, or offers Undo).

### Settings that matter

- **حداکثر دانلود هم‌زمان** — 1 to 4
- **تعداد بخش‌های دانلود** — 1, 2, 4, 6 or 8; the app automatically falls back to a single stream
  when the server does not properly support ranged requests
- **زمان‌بندی** — pick a start and end time. Overnight windows (23:00 → 06:00) work correctly.
- **فقط وای‌فای**, **فقط هنگام شارژ**, **توقف در باتری کم**, **حداقل فضای آزاد**
- **محل ذخیره** — app storage, the device Downloads folder, or a folder you choose

If a download is waiting, the app tells you **every** reason at once rather than one at a time.

## Sign-in required

Some titles show **«برای دانلود/پخش باید ثبت‌نام کنید یا وارد شوید»**. The source requires an
account for playback and downloads. This app will never work around that restriction. Sign in on
the source site and the content becomes available.

## Reinstalling

If you reinstall, Android revokes the app's access to your chosen download folder — this cannot be
restored automatically. Go to **دانلودها → درون‌ریزی و بازیابی**, choose the folder again, and your
existing files are matched back up with their titles and posters.

## Accessibility

- Full RTL, with correct handling of mixed Persian/Latin titles and filenames
- Font scaling to 200%
- All targets at least 48×48dp
- Status is never conveyed by colour alone — every state has an icon and a label
- Reduced motion follows your system setting, with an override in Settings
- TalkBack, keyboard and D-pad navigation supported

## Privacy

No analytics, no tracking. Playback links are treated as secrets and never appear in logs,
diagnostics or the clipboard. Diagnostics you share contain no tokens or URLs. See
[PRIVACY](PRIVACY.md).
