# GeoNotify v4.9 automation diagnostics

This incremental patch builds on v4.8. Do not uninstall the app or clear data.

Behavior:
- A manual **IN** submitted through the app already counts as the day's IN; a second automated IN is deliberately suppressed.
- A message manually written directly in the WhatsApp chat is *not* visible to GeoNotify. Verify today's attendance before testing automatic sends to avoid duplicates.
- Default automatic attendance window: Monday–Saturday, 08:30–09:30 Asia/Kolkata. The time window can be adjusted in Settings.
- Auto sending requires the foreground location service, precise location permission, a fresh accurate GPS fix (<=35 m), two fixes at least 5 sec apart, within geofence including accuracy margin, WhatsApp linked, exact group name, and automatic sending enabled.
- Automatic sender now attempts to process queued IN immediately on a verified arrival; it also retries only **pending (not attempted)** protocol sends every 15 sec. An uncertain attempt is *not* automatically resent to prevent duplicate messages.
- Monitor notification and log messages identify GPS accuracy, geofence, manual IN, group resolution, WhatsApp link issues.

## Install

From GeoNotify project root:

    unzip -o ~/Downloads/GeoNotify-v4.9-Automation-Diagnostics.zip
    ./gradlew :app:assembleDebug
    adb -s 9LMZNBVO6T79DM4D install -r app/build/outputs/apk/debug/app-debug.apk

## Inspect device during attendance window

    adb -s 9LMZNBVO6T79DM4D shell dumpsys package com.geonotify.attendance | grep -E 'versionName|versionCode'
    adb -s 9LMZNBVO6T79DM4D shell dumpsys location | grep -E 'Location|location|gps|fused|network' | head -70
    adb -s 9LMZNBVO6T79DM4D shell dumpsys activity services | grep -A 12 'com.geonotify.attendance/.MonitorService'
    adb -s 9LMZNBVO6T79DM4D logcat -c
    adb -s 9LMZNBVO6T79DM4D logcat -v time -s GeoNotifySend:* GeoNotifyLocation:* AndroidRuntime:E

Check Settings → Monitoring for current status. Android may restrict background service startup after force-stop/reboot; open GeoNotify and enable monitoring if necessary. Allow location all the time, precise location, and unrestricted battery usage.
