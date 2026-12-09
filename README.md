# Storm for Android (first slice)

Native Kotlin + Jetpack Compose app for Storm: tasks, calendar and drive, local-first,
syncing with PocketBase on your Mac over Tailscale. It follows the same sync rules as the
Mac app: `storm-spec/SYNC-SPEC.md` in the project files.

## What works in this slice

| Area | State |
|---|---|
| Sign in | Email + password against your PocketBase `users` collection |
| Tasks | List, add, edit, complete, delete; due date, priority, project |
| Calendar | Week agenda, add/edit/delete events, all-day, daily/weekly/monthly repeats with an end date, "skip only this day" |
| Drive | Browse folders, create folders, upload (picker or Share to Storm from any app), open files, delete |
| Offline | Every change is saved on the phone first and sent when the Mac is reachable |
| Sync | Push then pull on app start, ~1 s after edits, every 60 s while open, every 15 min in the background |

App icon: the indigo cloud-and-bolt icon from the project's icon thread.

Reminders: scheduled on the phone from its own data (AlarmManager), so they fire with the Mac closed.
Events: 10 min before by default (an event's own reminders win); tasks due today and all-day events: 08:00.
Change or turn off in Settings > Reminders. The Galaxy Watch shows them through normal notification
bridging (enable Storm under Galaxy Wearable > Watch settings > Notifications); "Done" on a task works from the watch.

Not in this slice yet: realtime (SSE) instant updates, home-screen widget, project management screen, token in Android Keystore.

## Layout

```
core/   Plain Kotlin (no Android): sync engine, PocketBase client, models, recurrence. Has unit tests.
app/    Android app: Room database, WorkManager, Compose screens.
```

## Build and install

1. Install Android Studio (free). Open this folder with **File > Open**.
2. Let it sync Gradle. If it offers to update a library or plugin version, accept.
3. Phone: Settings > About phone > tap *Build number* 7 times, then turn on *USB debugging*
   in Developer options. Plug it in and press **Run**.
4. No Play Store account is needed. Release builds are signed with the debug key on purpose,
   since the app is only for you.

Core tests run without Android: `./gradlew :core:test`.

## Updates

Every push to `main` builds and publishes a GitHub Release (tag `v0.1.<run>`, file `storm-debug.apk`).
The app checks the latest release each time it opens (Settings > Updates). The repo is public, so no token is needed;
the optional token field only helps with GitHub rate limits or if the repo is made private again.

## Signing key

The key is **not** in the repo. Create one repository secret `STORM_SIGNING` (Settings > Secrets and variables > Actions)
containing `<password>:<keystore as base64>` on a single line. The build fails on purpose if they are missing. Keep a backup of the keystore: if it is lost, the next key
can't install over the old one and you must uninstall the app once. (An earlier key that was committed to this
repo's history is burned; never reuse it.)

## Connect to your Mac

1. On the Mac: PocketBase running (see the Mac app's `server/` folder), with the migration
   `pb_migrations/1765150000_storm_sync.js` copied in. Public sign-up is off; make your
   account in the PocketBase dashboard (`http://127.0.0.1:8090/_/`).
2. On the Mac run `tailscale serve --bg 8090` once (same step as the Mac app's README). PocketBase
   stays on 127.0.0.1 and your devices reach it at `https://<your-mac>.<tailnet>.ts.net`.
3. Install Tailscale on the phone, sign in with the same account.
4. In Storm > Settings, enter the address (for example `https://your-mac.tail1234.ts.net`),
   your email and password.

## Guesses to check

- Library versions were checked on 2026-12-07 except WorkManager 2.11.0, which is a guess.
- The app could not be compiled where it was written (no Android SDK there); only `core` was
  built and tested (19 tests). Expect a few small fixes on the first Android Studio sync.
- Plain HTTP is also allowed (Tailscale encrypts the link anyway), in case you point it at `http://100.x.y.z:8090`.
- The sign-in token sits in app-private storage, not yet the Android Keystore.

## Watch app (Wear OS)

`wear/` is a companion for the Galaxy Watch8 Classic. It has no server login: the phone app sends it open tasks and
the next 7 days of events over the Wearable Data Layer, and ticks made on the watch go back the same way (queued while
the phone is out of range). Both apps must share the package name `app.storm` and the release signing key.

Install on the watch (one time, from a Mac on the same Wi-Fi):
1. Watch: Settings > About watch > Software information, tap Software version 5 times.
2. Watch: Settings > Developer options, turn on ADB debugging and Wireless debugging. Tap Wireless debugging > Pair new device.
3. Mac: `brew install android-platform-tools`, then `adb pair <ip>:<pair port>` with the code shown, then `adb connect <ip>:<port>` (the port on the Wireless debugging screen).
4. Download `storm-wear.apk` from the latest release and run `adb install -r storm-wear.apk`.
5. Turn Wireless debugging off again to save battery.
