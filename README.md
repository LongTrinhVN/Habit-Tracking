# Gym Track

## [⬇️ Download GymTrack.apk](https://github.com/LongTrinhVN/Habit-Tracking/releases/latest/download/GymTrack.apk)

Personal Android habit tracker with a home screen widget. Native Java, no third-party libraries. It works offline; the calendar and weather features use the network when it is available.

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
- Stopwatch (from 1.8): one stopwatch for the whole app, kept by its start time so it keeps counting with the app closed. In the app it sits on the same row as the tick button: one start button, then the running time with pause/continue and stop. It is only in the app, the notification and the lock screen; the widget has no stopwatch (removed in 1.9.2). While it runs, an ongoing notification shows the time (also on the lock screen, if the phone shows notification content there) with Pause and Stop buttons drawn inside the notification itself (1.8.3), because some phones hide the normal notification buttons on the lock screen; while the phone is locked, Android may ask you to unlock before a tap works. Android 13 and newer ask for the notification permission the first time you start it in the app. The colours of the three buttons are in menu > Appearance under Stopwatch (not saved in the Drive backup). It stops by itself after 100 hours (1.8.2), checked by a timer that Android may delay by a few minutes.
- Locked phone (1.8.4): the notification also carries Android's own running clock in its header, and a plain version (clock plus Pause and Stop) for phones that hide notification content while locked. If the lock screen still shows only a bare notification, open Settings > Notifications > Gym Track (or lock screen notification settings) and set it to show all content.
- Live clock on the lock screen (1.8.5): while the stopwatch runs, a small foreground service redraws the notification every second, so lock screens that show only the notification text (not a ticking clock) stay correct. It stops with the stopwatch. Android may show it in the list of apps running in the background. The time itself is the difference between now and the stored start (wall clock), so changing the phone clock during a run changes the stopwatch.
- One clock in the notification card (1.8.6): the card shows only the big clock with the Pause and Stop buttons; the second small clock next to the app name was removed. The small pill at the bottom of some lock screens (HyperOS) is drawn by the phone from the notification title and text, so it cannot have buttons; tap it to open the card with the buttons.
- Events on the widget: on the wide widget the events of the day are drawn as cards under the weather, as many as fit, then "+N more". They are part of one picture, not a scrolling list: the scrolling list (1.8.7 to 1.9.4) was taken out in 1.9.5 because the widget stopped redrawing on the tested phone. Tapping the weather and events column reloads the weather.
- Hourly weather in the app (1.9.6): the row under the weather card now shows this hour and the next 24, swiped sideways, each with the hour of day, the temperature and the rain chance. It uses the same Visual Crossing request as before. The widget is unchanged. Not verified on a real phone.
- Exact location (1.9, off by default): a third choice next to Automatic and Fixed city in menu > Calendar and weather. It asks for the precise location permission. While on (and the mode is Automatic), a saved place older than 2 hours is renewed with GPS (20 seconds at most, network location if GPS fails), and Android is asked to tell the app when the phone has moved about 8 km (network location, no GPS); then the weather reloads for the new place, at most once every 15 minutes. Each reload is one request to Visual Crossing. Android may delay or skip these notices on phones with strong battery saving, and the registration is renewed whenever the app, a widget or the timer runs (for example after a restart). Not verified on a real phone.
- Refresh button (1.8.4): the arrow at the top also saves the Drive backup when a backup file has been chosen, besides refreshing weather and calendar.
- One swipe to leave (from 1.8): the app is a single instance, so opening it from the widget, a shortcut or the notification no longer stacks a second copy that the back gesture has to close first.
- Choose the calendars (from 1.7): menu (three dots) > Synced calendars lists every calendar on the phone grouped by Gmail account; tick the ones to show in the app and widget and to add events to. Until you choose, all calendars count; after that, a calendar added to the phone later starts unticked. Google accounts and the phone's own local account are listed (from 1.8.8; local calendars stay on this phone and do not sync to Google; other vendors' calendars such as Vsmart are still left out). Calendars that are hidden in Google Calendar or not syncing are listed with a note; ticking one switches it on in Android, and if Android refuses, turn it on in the Google Calendar app. The dialog also has buttons for Android's account sync settings and to add a Google account. Unticking only hides a calendar in the app and deletes nothing. Google's own sync settings in Android are not changed.
- Google Calendar, both ways (from 1.6): the app reads and writes the phone's calendar storage, which Android syncs with your Google account, so there is no separate sign-in. Long-press a day > Add event (title, notes, start and end time or all day, reminder, 30 minutes before by default). Days with events show thin bars in the events' colours; tap such a day to see its events, edit them, delete them (a list with All on top) or tick the day. Events added in Google Calendar show up in the app. Check-ins stay in the app only.
- Weather (from 1.6, source changed in 1.6.1): temperature and the place name, from Visual Crossing, in the app and on the widget. The widget shows the rain chance for the next whole hour with that hour in brackets, for example "Rain 13% (17h)". The app shows the rain chance by hour (17h, 18h, ...) for the current hour and the next six. It needs a free Visual Crossing key (no card): sign up at visualcrossing.com, copy the key from Account and paste it in the app menu > Calendar and weather (or long-press the weather), where Sign up and Log in buttons open Visual Crossing. The key stays on the phone and is not in the repository. The place is the approximate system location, or a city you pick. The weather is loaded only by the load button at the top of the app (it also asks Android to sync the calendar and redraws the widgets), by a tap on the weather in the app or on the widget, by the background refresh at the interval you chose, and once after you change the key or the place. Opening the app does not load it, to save the free daily limit.
- Wide widget (from 1.6): stretched to about 300 dp or more, the widget adds a column on the right with the weather and today's events as coloured cards; made narrower it looks as before. Day numbers are shown in the squares. Tap the right column to reload at once. It refreshes in the background every 15, 30 (default), 60 or 120 minutes, only with a network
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
| `Cal.java` | Google Calendar through the phone's calendar storage |
| `Weather.java` | Visual Crossing weather, location, and city search (Open-Meteo geocoding only for the city search) |
| `RefreshJob.java` | Background refresh of weather and widgets |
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

- Calendar events: repeating events and events that span several days can be seen and deleted in the app but are edited in Google Calendar. Calendars that are hidden in the Google Calendar app are not shown. Sync with Google is done by Android; the load button only asks for it.
- The colour of an event added in the app is one of the account's own event colours, chosen in turn; if the phone refuses the colour the event is saved without it.
- Weather source: Visual Crossing's hourly rain chance looked coarse in time on one check (the same percent repeated over several hours), and it is not known whether an hour's value covers that hour or the one before. In one comparison it matched the sky and other apps better than Open-Meteo, which is only one sample; compare it with the real weather. The free plan allows 1,000 records a day, and one reload of the weather counts as one record. The terms ask apps to show "Weather data provided by Visual Crossing Weather" with a link: it is shown in the app, not on the widget.
- Weather: needs the network. The background refresh is approximate: Android may shift it to save battery, and 15 minutes is its shortest interval. Without "allow all the time" location, the widget uses the last place the system knew. The place name uses Android's own geocoder, which some phones do not have.
- Android 11 and later cannot grant "allow all the time" from a dialog: the app opens the settings page for it.

## Data
Never commit personal export files (`*.json` is in `.gitignore`).
