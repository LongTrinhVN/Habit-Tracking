# Gym Track

## [⬇️ Tải GymTrack.apk / Download](https://github.com/LongTrinhVN/Habit-Tracking/releases/latest/download/GymTrack.apk)

Personal Android habit tracker with a home screen widget. Native Java, no third-party libraries, offline.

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
