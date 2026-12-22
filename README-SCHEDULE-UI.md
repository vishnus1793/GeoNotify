# GeoNotify v5.1 Attendance Schedule screenshot-matched UI

This is an **incremental UI-only patch** on top of GeoNotify v5.1 Auto OUT + AM/PM.

## Changes
- Replaces the previous text/form-style Attendance schedule with the card layout shown in the provided screenshot.
- IN and OUT windows each have two equal-width tap-to-edit time cards, with Android 12-hour AM/PM picker.
- Automatic OUT toggle, safeguard description, working days with selectable green tiles, and Save Attendance Schedule button.
- Responsive 4-column day grid (4 + 3 on narrow phones).
- Values are loaded from Store.Config and saved through existing save(cfg.copy(...)).
- No changes to Store.kt, MonitorService.kt, BackgroundSender.kt, ExitGate.kt, or preferences/data format.

## Install
1. Apply GeoNotify v5.1 source patch first if not already applied.
2. Back up your local MainActivity.kt (`cp app/src/main/java/com/geonotify/attendance/MainActivity.kt app/src/main/java/com/geonotify/attendance/MainActivity.kt.bak`).
3. Extract this ZIP at the repo root. It replaces only MainActivity.kt.
4. `./gradlew :app:assembleDebug`
5. `adb -s 9LMZNBVO6T79DM4D install -r app/build/outputs/apk/debug/app-debug.apk`
6. Open Settings > Attendance schedule; select times/days, enable OUT if desired, and press Save Attendance Schedule.

## Validation limitations
This patch was source-inspected and ZIP-verified, but full Android Gradle build and handset UI testing were unavailable in this environment. It is based on the v5.1 patch from this conversation; if you have unmerged local changes in MainActivity.kt, review or merge rather than overwriting them.
