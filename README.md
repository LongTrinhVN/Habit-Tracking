# Gym Track

## [⬇️ Tải GymTrack.apk / Download](https://github.com/LongTrinhVN/Habit-Tracking/releases/latest/download/GymTrack.apk)

Personal Android habit tracker with a home screen widget. Native Java, no third-party libraries, offline.

## Cài đặt (Android 8 trở lên)
1. Bấm link tải ở trên, mở file `GymTrack.apk`.
2. Nếu điện thoại hỏi, cho phép trình duyệt "cài ứng dụng không rõ nguồn gốc", rồi bấm Cài đặt.
3. Thêm widget: giữ màn hình chính > Widget > Gym Track.

## Tự cập nhật bằng Obtainium
1. Tải [Obtainium](https://github.com/ImranR98/Obtainium/releases/latest): chọn `app-arm64-v8a-release.apk` (đa số điện thoại đời mới) và cài.
2. Mở Obtainium > Add App (Thêm ứng dụng), dán `https://github.com/LongTrinhVN/Habit-Tracking` rồi bấm Add.
3. Khi có bản mới, Obtainium báo hoặc hiện nút Update. Android có thể vẫn hỏi xác nhận cài.

Cập nhật đè lên bản cũ, không gỡ app (gỡ app sẽ mất dữ liệu trên máy).

## Đổi máy mới
1. Máy cũ: ⋮ > Drive backup > Sync now.
2. Máy mới: cài app, bấm `+` > Import và chọn file backup.
3. Sau đó mới vào ⋮ > Drive backup > Choose file > Use an existing file, chọn đúng file đó, bật Auto sync.
4. Đặt lại widget, giao diện, mục tiêu tuần (không nằm trong backup).

**English:** download the APK above and install it. For auto-updates, add this repo URL in [Obtainium](https://github.com/ImranR98/Obtainium/releases/latest).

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
