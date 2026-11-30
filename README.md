# Kiosk Launcher

Android home-screen replacement for the school tablet: two pages of a 4×4 icon grid on a dark constellation
wallpaper, an **i** button that opens the Kiosk card (Settings, Exit Kiosk, Support, Open source, version, install date),
and an exit code that only you know. Built from the screenshots of the existing kiosk.

## Install
```
adb install -r dist/KioskLauncher.apk        # or: cli/kioskctl install
```
Press Home, choose **Kiosk** and **Always**. On first open it asks you to choose the exit code (4–8 digits).

## How it behaves
- Icons come from the apps really installed (work-profile apps included). Slots are matched by package, then by name.
  A slot with no app stays as a dimmed placeholder. Your own apps: Settings → Apps on the home screen → Add your own app (or `kioskctl add-app`); they fill the empty places, then new pages. Settings → Apps on the home screen → Pick fixes any wrong or missing one.
- Settings and the unlock pad ask for the code. 5 wrong tries lock the keypad for 30 s, doubling each further round.
  The code is stored only as a salted PBKDF2 hash.
- The "i" card: Settings (no code) opens shortcuts to Wi-Fi, Bluetooth, Flight mode, Auto-rotate, Display, Eye comfort, Screen lock and Sound. **Kiosk setup** (add your own apps, updates, exit code) is hidden: press and hold **Version** on the card, then enter the code.
- To leave: tap 5 times within 2 seconds in the top-right corner (nothing on screen hints at it) and enter the code. The tablet's normal launcher (One UI Home) then takes over and Android's "Default home app" page opens so you can tap One UI Home (an app cannot reset that itself; with the Device Owner lock-down it is switched back automatically), and the Kiosk stays out of the way until you open its icon again.
- Back is disabled. **Recents (the app switcher), the notification shade and gestures** can only be blocked by Android when the app is
  Device Owner. One time, from a computer with the tablet on adb: `kioskctl lockdown on`
  (needs a tablet with no Google/Samsung account signed in, or a factory reset first). After that the app keeps itself in lock-task
  mode: the grid apps still open, Home returns to the Kiosk, Recents and the shade do nothing. Entering the exit code releases it;
  opening the icon again re-applies it. `kioskctl lockdown off --code <code>` gives Device Owner up completely.
  Without it the app is only a launcher and Recents still works.

## Updates
The app checks by itself when the home screen opens and every 6 hours, then installs without asking where Android allows it.
Version and update state are on the Kiosk card. Point it at an `update.json`:
```
cli/kioskctl release --out ./dist --base-url http://<pc-ip>:8080/    # builds kiosk.apk + update.json
(cd dist && python3 -m http.server 8080)
cli/kioskctl set-update-url http://<pc-ip>:8080/update.json --code <code>
```
Bump `versionCode` in `app/build.gradle.kts` for each release. Updates must be signed with the same key.

## Command line for AI agents: `cli/kioskctl`
`status`, `apps`, `installed`, `set-code`, `assign`, `unassign`, `set-update-url`, `auto-update`, `check-update`,
`build`, `install`, `release`, `leave`, `open`. `--json` for JSON, `--help` on each. Changing commands need `--code`
(or `KIOSK_CODE`). It talks to the app over adb; use `-s <serial>` when several devices are connected.

## Build
`JAVA_HOME=~/dev/jdk-17.0.20.1+1 ./gradlew assembleDebug`
