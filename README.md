# Gym Track

## [⬇️ Download GymTrack.apk](https://github.com/LongTrinhVN/Habit-Tracking/releases/latest/download/GymTrack.apk)

Personal Android habit tracker with a home screen widget. Native Java, no third-party libraries, offline.

## Install (Android 8 or later)
1. Tap the download link above and open `GymTrack.apk`.
2. If asked, allow your browser to install unknown apps, then tap Install.
3. Add the widget: long-press the home screen > Widgets > Gym Track.

## Auto-update with Obtainium
1. Download [Obtainium](https://github.com/ImranR98/Obtainium/releases/latest): pick `app-arm64-v8a-release.apk` (most recent phones) and install it.
2. In Obtainium, open Add App, paste `https://github.com/LongTrinhVN/Habit-Tracking` and tap Add.
3. When a new version is out, Obtainium notifies you or shows Update. Android may still ask you to confirm.

Update over the existing app. Do not uninstall it: that deletes the data on the phone.

## Moving to a new phone
1. Old phone: ⋮ > Drive backup > Sync now.
2. New phone: install the app, tap `+` > Import and pick the backup file.
3. Only then open ⋮ > Drive backup > Choose file > Use an existing file, pick the same file and turn on Auto sync.
4. Set up the widget, appearance and weekly goal again (they are not in the backup).

## Features
- Several tracks, each with its own colour; each widget shows one chosen track
- Widget: last 4 weeks, tick today, this month's count, resizable, adjustable background colour and opacity (widget setup, or app menu > Appearance). It refreshes at midnight and whenever the app is opened, and the tick button turns light grey once today is done
- Short vibration when you tick (app and widget), none when you untick
- Swipe the calendar (month) and month chart (year); calendar back-fill, month and year bar charts, optional weekly goal (off by default)
- Stat tiles: this month, plus a tile you tap to cycle this year, total and years of training
- Membership end date per track: long-press a day on the calendar to set it (long-press again to remove it); the day gets an orange ring and an END label, and a third tile counts the days left (the end date counts as the last day)
- Optional lunar calendar (Vietnamese, UTC+7) in the app menu: small lunar day at the bottom right of each day, with the month on the first lunar day
- App menu > Home screen shortcut adds an icon with any name you type (the app's own name does not change)
- `+` creates or imports a track; long-press a track to edit, delete, export or set a weekly goal
- Updates signed with the same key keep data, settings and the chosen backup file
- Backup to a chosen file (e.g. Google Drive), manual or automatic, one way, always overwriting the same file; restore with `+` > Import
- The backup is small (about 0.5 KB for three years of daily ticks) and holds the tracks, goals, end dates and the app settings (language, colours, opacity, lunar calendar)
- Import reads the compact layout and the HabitKit JSON layout; a track can be exported in either
- English (default) and Vietnamese

## Build
GitHub Actions (`.github/workflows/build.yml`) runs on every push. Builds from `main` are also published to [Releases](../../releases) as `GymTrack.apk` (direct download, no zip).

Version: the number in the `VERSION` file is the release name. A big update raises the second number (1.5 to 1.6), a small one adds a third (1.5.1). Change `VERSION` before every push to `main`; the build refuses to publish a version that already exists.

## Code map (`app/src/main/java/vn/longtrinh/gymtrack/`)
| File | Role |
|---|---|
| `Store.java` | Data, compact backup format, import/export, settings, colours |
| `Lunar.java` | Vietnamese lunar calendar |
| `Haptics.java` | Vibration on tick |
| `DriveSync.java` | Backup to the chosen file |
| `MainActivity.java` | App screens |
| `BarChart.java` | Charts |
| `GymWidget.java` | Home screen widget |
| `ConfigActivity.java` | Widget setup |

## Updating and signing
- Repository secrets `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD` hold the fixed signing key (PKCS12, alias `gymtrack`). Never commit the key.
- A push to `main` publishes a release (only when the secrets exist). Obtainium watches the releases and updates the phone.
- `versionCode` follows the CI run number. Change the `1.4` prefix in `app/build.gradle` and the workflow for a new version line.
- Moving from a build signed with another key needs one last uninstall: back up first.

## Known limits
- The compact backup keeps only what this app uses: HabitKit icons, descriptions, reminders and day notes are not kept.
- Colour and opacity of each widget are tied to that widget, so a restore only brings back the defaults. Add the widget again on a new phone.
- Re-importing an exported file into HabitKit has not been tested.
- Vibration from the widget depends on the phone: Android may block it for apps in the background.
- The lunar calendar is computed on the phone. It matched an independent astronomical calculation for every day from 2026 to 2046 and the xemlicham.com month starts for the years checked (2026 to 2028, 2031, 2033, 2035). Other almanacs can differ by one day when a new moon falls close to midnight.

## Data
Never commit personal export files (`*.json` is in `.gitignore`).
