# Kiosk Launcher

Android home-screen replacement for the school tablet: two pages of a 4×4 icon grid on a dark constellation
wallpaper, an **i** button that opens the Kiosk card (Support, Open source, version, install date),
and an exit code that only you know. Built from the screenshots of the existing kiosk.

## Install
```
adb install -r dist/KioskLauncher.apk        # or: cli/kioskctl install
```
Press Home, choose **Kiosk** and **Always**. On first open it asks you to choose the exit code (4–8 digits).

## How it behaves
- Icons come from the apps really installed (work-profile apps included). Slots are matched by package, then by name.
  A slot with no app stays as a dimmed placeholder. Your own apps: Kiosk setup → Apps on the home screen → Add your own app (or `kioskctl add-app`); they fill the empty places, then new pages. Kiosk setup → Apps on the home screen → Pick fixes any wrong or missing one.
- The code is asked in one place only: tap 5 times within 2 seconds in the top-right corner (nothing on screen hints at it). 5 wrong tries lock the keypad for 30 s, doubling each further round.
  The code is stored only as a salted PBKDF2 hash.
- The right code opens a menu: **Exit Kiosk**, **Settings** (Wi-Fi, Bluetooth, Flight mode, Auto-rotate, Display, Eye comfort, Screen lock, Sound) and **Kiosk setup** (your own apps, updates, blocking, exit code). Home or Lock again locks it.
- After Exit Kiosk, [Slate](https://github.com/BigBahar/Slate-Launcher) takes over when it is installed, otherwise the tablet's normal launcher (One UI Home). Android's "Default home app" page opens so you can tap it (an app cannot reset that itself; with Dhizuku, Device Owner or root it is switched back automatically), and the Kiosk stays out of the way until you open its icon again.
- Back is disabled. While the Kiosk is the home app and locked, **notifications, the quick panel, Recents and Settings** do not open, over the grid apps too. One of these does it:
  1. **Dhizuku** (best when it is installed and is the tablet's Device Owner): open the Kiosk, tap **Use Dhizuku**, allow it once. Android itself does the blocking.
  2. **Device Owner**, without Dhizuku: `kioskctl lockdown on` from a computer, once (needs a tablet with no Google/Samsung account signed in, or a factory reset first).
  3. **Root** (KernelSU, Magisk, APatch): allow Kiosk in the root app, then in the Kiosk tap **Root → Turn on**, or `kioskctl root on --code <code>`. Temporary root works too: the status bar switch resets at reboot, but root also turns on Accessibility (4), which keeps blocking until root is back. The Kiosk then picks root up again by itself.
  4. **Accessibility**, when none of these is possible: Settings → Accessibility → Installed apps → Kiosk (the app shows the steps), or `kioskctl guard on`. Things can flash for a moment before they close. If the switch is grey, use App info → ⋮ → Allow restricted settings first.

  The lock screen and the power menu keep working. The exit code releases everything; opening the icon again locks it again.
  `kioskctl status` says which one is active. `kioskctl lockdown off`, `kioskctl root off` and `kioskctl guard off` (each with `--code <code>`) turn them off. Turning root off leaves Accessibility on; turn that off separately.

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
`build`, `install`, `release`, `leave`, `open`, `guard`, `root`, `lockdown`. `--json` for JSON, `--help` on each. Changing commands need `--code`
(or `KIOSK_CODE`). It talks to the app over adb; use `-s <serial>` when several devices are connected.

## Build
`JAVA_HOME=~/dev/jdk-17.0.20.1+1 ./gradlew assembleDebug`
