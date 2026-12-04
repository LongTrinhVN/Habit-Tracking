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
- Widget: last 4 weeks, tick today, this month's count, resizable, adjustable background colour and opacity (widget setup, or app menu > Appearance)
- Swipe the calendar (month) and month chart (year); calendar back-fill, month and year bar charts, optional weekly goal (off by default)
- `+` creates or imports a track; long-press a track to edit, delete, export or set a weekly goal
- Updates signed with the same key keep data, settings and the chosen backup file
- Backup to a chosen file (e.g. Google Drive), manual or automatic, one way, always overwriting the same file; restore with `+` > Import
- Import/Export in the HabitKit JSON layout
- English (default) and Vietnamese

## Build
GitHub Actions (`.github/workflows/build.yml`) runs on every push. Builds from `main` are also published to [Releases](../../releases) as `GymTrack.apk` (direct download, no zip).

## Code map (`app/src/main/java/vn/longtrinh/gymtrack/`)
| File | Role |
|---|---|
| `Store.java` | Data, import/export, colours, language |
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
- Weekly goal, language and widget settings are not part of the export.
- Re-importing an exported file into HabitKit has not been tested.

## Data
Never commit personal export files (`*.json` is in `.gitignore`).
