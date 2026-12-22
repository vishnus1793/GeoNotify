# GeoNotify v5.1 — Automatic OUT + AM/PM schedule

Incremental source patch for GeoNotify v5.0 Location Points (which itself patches the v4.9 app). This package is not a full Android project and does not contain the native WhatsApp AAR.

## Implemented

- New optional **Automatic OUT when leaving the selected Location Point** toggle (OFF by default).
- Independent IN and OUT windows, stored as `start`/`end` and `out_start`/`out_end` (local IST, 24-hour storage).
- All four window endpoints use Android 12-hour time pickers and `hh:mm a` labels (AM/PM). Existing stored `08:45` etc. migrate naturally.
- An OUT requires a confirmed IN **today** (`SERVER_ACCEPTED` or user-confirmed), reliable non-mock GPS inside the **currently active** selected point, followed by two accurate outside fixes separated by at least 30 seconds, at least 30 m beyond the selected radius after considering uncertainty.
- GPS loss, stale readings, poor accuracy, or location-point switching do not trigger OUT.
- `exit_YYYY-MM-DD` stored separately from `arrival_YYYY-MM-DD` and manual records; existing history/session preserved. An accepted manual OUT suppresses auto OUT.
- OUT uses `Out Time : hh:mm AM/PM`; existing IN message format remains unchanged.
- OUT messages use the same native WhatsApp queue/state machine; sends only while OUT window is active, rather than wrongly requiring the IN window.
- Alarm activation considers the next IN **or** OUT start time.
- Active monitored point stays unique; no branch/office abstraction introduced.

## Install on your existing project

```bash
cd ~/Projects/GeoNotify
git diff > ~/geonotify-before-auto-out.patch
# inspect ZIP then extract to the repository root:
unzip -l ~/Downloads/GeoNotify-v5.1-Auto-Out-AMPM-Patch.zip
unzip -o ~/Downloads/GeoNotify-v5.1-Auto-Out-AMPM-Patch.zip
./gradlew :app:assembleDebug
adb -s 9LMZNBVO6T79DM4D install -r app/build/outputs/apk/debug/app-debug.apk
```

The patch writes `Store.kt`, `MonitorService.kt`, `BackgroundSender.kt`, `MainActivity.kt`, `ExitGate.kt`, and `app/build.gradle.kts`. Review `git diff` before building. The existing `Rule.kt`, `HybridLocation.kt`, assets and native WhatsApp AAR remain from your project.

**Do not uninstall the app or clear its data.** Leave Auto OUT disabled until you've set an appropriate departure window and tested in a non-production group. Do not test against the real group if a manual OUT may already have been sent.

## Configure

Open Settings → Attendance schedule. Select AM/PM times for IN start/end and OUT start/end; enable Automatic OUT; save. In Settings → Location Points, select the single active point. In Location Monitoring, start/resume the service. Realme/OPPO background restrictions still apply.

## Test criteria

- Before leaving: monitor status should show OUT / inside or awaiting confirmed inside.
- During the configured OUT window: physically enter/stand inside selected geofence with accurate GPS, then walk beyond radius + margin; wait for at least two high-quality outside location fixes over 30 seconds.
- Check Today’s Attendance and actual WhatsApp group. `SERVER_ACCEPTED` is not proof of end-user delivery.
- Check logs: `adb -s 9LMZNBVO6T79DM4D logcat -d -v time -s GeoNotifyMonitor:* GeoNotifySend:* GeoNotifyLocation:* AndroidRuntime:E`.

## Verification limits

ExitGate pure-Kotlin checks passed locally. Full Android Gradle build, native bridge runtime, phone geofence test and real WhatsApp delivery were **not** performed here. No delivery guarantee; background execution depends on Android/Realme behavior.
