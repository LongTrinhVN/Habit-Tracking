# Gym Track

Personal Android habit tracker with a home screen widget. Native Java, no third-party libraries, offline.

## Features
- Several tracks, each with its own colour; each widget shows one chosen track
- Widget: last 4 weeks, tick today, this month's count, resizable, adjustable background colour and opacity (widget setup, or app menu > Appearance)
- Calendar back-fill, month and year bar charts, optional weekly goal (off by default)
- Manual Import/Export in the HabitKit JSON layout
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

## Updating
1. Raise `versionCode` and `versionName` in `app/build.gradle`.
2. Each CI build is signed with a new debug key, so: Export in the app, uninstall, install, Import.

## Known limits
- Weekly goal, language and widget settings are not part of the export.
- Re-importing an exported file into HabitKit has not been tested.

## Data
Never commit personal export files (`*.json` is in `.gitignore`).
