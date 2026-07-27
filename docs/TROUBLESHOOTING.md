# TROUBLESHOOTING

## Build

**`Could not resolve androidx.compose:compose-bom:2026.06.01`**
Network access to `dl.google.com` / `repo1.maven.org` is required. This is exactly the condition
the authoring environment was under — see `VERIFICATION_STATUS.md`.

**`AGP 9.3.1 requires Gradle 9.5.0 or higher`**
Check `gradle/wrapper/gradle-wrapper.properties` is on 9.6.1.

**`Could not find com.google.devtools.ksp:2.3.5`**
This project pins **2.3.10** deliberately: since KSP 2.3.0 the version is decoupled from the
Kotlin compiler version, and the old `<kotlin>-<ksp>` scheme was retired.

**`tools/verify-logic-core.sh: kotlinc not found`**
```bash
mkdir -p ~/.kotlinc && cd ~/.kotlinc && npm pack kotlin-compiler@2.4.10 && tar xzf *.tgz
pip3 install --break-system-packages jdk4py==17.0.9.2
```

**The harness fails with `IMPURE: <file>`**
A logic-core file gained an Android or third-party import. Either remove the dependency or move
the file out of `tools/logic-core-sources.txt` — do not weaken the guard.

## Runtime

**"برای دانلود/پخش باید ثبت‌نام کنید یا وارد شوید" on every episode**
Expected. The source requires an account for playback and downloads. The app does not bypass
access controls. Sign in on the source site.

**Search finds nothing for a Latin title**
Real source behaviour: `?s=nezha` returns zero results while `?s=نژا` returns two films. This is
an **Empty** state, not an error. Try the Persian title.

**Rating shows «نامشخص» while a percentage is visible**
Correct. The source publishes two independent scales — a site approval percentage (84%) and an
out-of-ten score (9.9/10). Many titles have only the former. Deriving 8.4/10 from 84% would be
fabricating data, which is forbidden and unit-tested against.

**A download restarts from zero**
The server's `ETag`/`Last-Modified` changed mid-transfer, so the remote file is no longer the one
partially downloaded. Appending would produce a corrupt file, so the transfer resets. Intended.

**A download switched from 4 segments to 1**
The server answered a `Range` request with `200`, i.e. it ignored the range. Segmented mode is
abandoned and the transfer restarts as a single stream from byte 0 — this is what prevents a
corrupted file.

**Downloads stuck at «در انتظار شرایط»**
An unmet constraint: outside the schedule window, metered network, not charging, low battery, or
insufficient free space. The UI lists **all** unmet constraints at once.

**Overnight schedule never runs**
Fixed by design: `ScheduleWindow` handles midnight-crossing ranges (23:00→06:00) and is tested.
If it still does not run, confirm the window is enabled and check the other constraints.

**Downloads disappeared after reinstall**
Uninstalling revokes SAF grants and MediaStore ownership; Android provides no way to restore them
silently. Use **درون‌ریزی و بازیابی** (Import & Repair), re-select the folder, and the app rebuilds
its records from the sidecars.

**Player shows a black screen after changing quality**
Should not occur: the player view is given an explicit update path when the player instance is
replaced, and this is covered by an instrumentation test. If it does, capture diagnostics from
Settings → عیب‌یابی (it contains no tokens or URLs).

## Diagnostics

Settings → **اطلاعات عیب‌یابی** produces a shareable report containing app version, parser
version, last successful refresh, safe error categories and storage-permission state — and
**no** tokens, URLs or query strings.
