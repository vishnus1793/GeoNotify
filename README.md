# GeoNotify 3.3.0

Grouped settings, outlined icons, floating tinted navigation, updated form fields and Material switches. Existing attendance engine and storage unchanged. Navigation is translucent-tinted, not a live blur. Build with Gradle 8.9 as before.

# GeoNotify 2.0

Upgrade: overlay this source on the existing project, retain local.properties and Gradle wrapper, build with ./gradlew :app:assembleDebug, install with adb install -r. Same application ID; existing preferences and history are retained when signed with the same key.

Home, History and Settings are separate. Office, schedule, WhatsApp, monitoring, permissions and theme have separate settings. Confirm the prefilled office coordinates before first monitoring; existing confirmed coordinates are retained. Map uses osmdroid/OpenStreetMap online tiles (internet needed, no API key). Schedule supports same-day windows only, end exclusive, IST. Changing settings moves any pending send to manual review; existing attendance retains its original group. No automatic retry after a send attempt. Dark mode uses native Android themes, not Compose.

Original rule tests pass; Android build and device integration require local SDK testing. WhatsApp delivery remains best effort, not verified.

---

# GeoNotify — Nithil Innovations attendance

Native Android source project (Kotlin, platform UI, no server, no paid API). Intended for personal use on Android 10+; tested rule logic only, not built or tested on an Android device in the creation environment.

## Configured rule

| Setting | Value |
|---|---|
| Destination | Nithil Innovations, 96, Cholan Street, Chennimalai, Tamil Nadu 638051 |
| Radius | 100 metres |
| Schedule | Monday–Saturday, 08:30 inclusive to 09:30 exclusive, Asia/Kolkata (IST) |
| WhatsApp chat title | Nithil Innovations Attendance |
| Message | `In Time : {time}` (example: `In Time : 09:02 AM`) |
| Automation | Enabled by default; requires initial setup |
| Frequency | At most one automatic attempt per local calendar day |

No coordinates are guessed. The first run requires you to verify and save the exact office pin. Address geocoding is only a suggestion and may be unavailable or inaccurate. Prefer a fresh GPS fix at the office or verified coordinates from a map. The app detects the first confirmed **presence** within the window, not a guaranteed physical entry transition: if you are already at the office when the window opens, it can record the first confirmed fix. The time is the second confirming GPS fix, not the time you first crossed the radius or the time WhatsApp sends. Two fresh non-mock fixes at least five seconds apart, with reported accuracy ≤35 m and distance + accuracy ≤100 m, are required. This conservative check may miss arrivals near the boundary or indoors.

## Build (Linux / Windows / Android Studio)

Prerequisites: JDK 17, Android SDK platform 35, build tools 35.0.0, Gradle 8.9, network access to Google's and Maven's dependency repositories. The project uses AGP 8.7.3 and Kotlin 2.0.21. There is no bundled Gradle wrapper JAR or APK.

1. Open this directory (the one containing `settings.gradle.kts`) in Android Studio. Install SDK 35 and use JDK 17. Select Gradle 8.9 from a local installation if prompted.
2. From a terminal with `gradle` available and the SDK configured via Android Studio or `ANDROID_HOME`, run:

   ```sh
   gradle wrapper --gradle-version 8.9
   ./gradlew :app:assembleDebug
   ```

   On Windows, use `gradlew.bat :app:assembleDebug` for the second command. You can also use `gradle :app:assembleDebug` directly.
3. Output: `app/build/outputs/apk/debug/app-debug.apk`.
4. Enable USB debugging and install using `adb install -r app/build/outputs/apk/debug/app-debug.apk`, or copy the APK to your phone and install it. A debug APK is not a production release.

### Build on GitHub instead

Create a repository, push the contents of this directory to `main`, then open **Actions → Build GeoNotify APK**. The workflow installs the SDK and Gradle and uploads the debug APK as the `GeoNotify-debug` artifact if compilation succeeds. This workflow is supplied but has not been run here.

## First-run setup on your phone

1. Open GeoNotify. Confirm the address and use **Find coordinates from address**, manually enter verified latitude/longitude, or use **Use current GPS location (at office)** while physically at the office. View the candidate pin and choose **Confirm and save office pin**.
2. Grant precise location and start monitoring. For automatic restart after reboot, grant **Allow all the time** in app location settings. Allow notifications. On Android 12+, allow exact alarms for the morning wake-up, then tap Start again to reschedule. Without this permission, an inexact alarm may be delayed by Doze. Set battery usage to unrestricted if your device aggressively kills background services (especially on Realme/ColorOS), and allow auto-launch if your phone exposes that option.
3. Confirm your WhatsApp group exists, has exactly the configured title, and no other chat uses that name. Keep your normal WhatsApp account signed in. Open accessibility settings from GeoNotify and enable **GeoNotify WhatsApp sender** if you consent. Some sideloaded Android apps require enabling restricted settings in App info first; only do this if you trust the source.
4. Leave the attendance switch enabled. The ongoing notification indicates monitoring. On the first eligible GPS confirmation, the app stores the message locally. If the phone is unlocked, the accessibility service attempts to navigate WhatsApp, search the exact title, verify the chat header and composer, and click Send. If the phone is locked, it waits until unlocked within the window. If automation fails, open the notification and use **Copy message and open WhatsApp**, then select the group, paste, send, and mark sent manually.
5. Review the group after your first real attendance attempt. `SEND_CLICKED` means the UI action was accepted, **not** that WhatsApp delivered the message. `SEND_ATTEMPTED` means the outcome is uncertain; check before retrying manually.

## Reliability / privacy

- WhatsApp personal groups do not expose a stable general-purpose send API for this workflow. The accessibility implementation is best-effort and relies on known WhatsApp view IDs; changes in app version, language, search UI, Android restrictions, or OEM firmware may break it. It fails closed if known controls, exact title, or message cannot be verified. It cannot independently prove that a same-name chat is a group, so the user must ensure the title is unique. It does not bypass screen locks, use credentials, or use hidden APIs. WhatsApp terms and Google Play accessibility policies may restrict automated messaging or distribution. Use only with authorization and review your employer's attendance rules.
- GPS and alarm scheduling are not hard real-time. The foreground service samples GPS only during the scheduled window, with a bounded partial wake lock while actively tracking. A wake-up alarm and periodic checks support the start of the window. Force-stopping the app, revoking permissions, disabling GPS, or OEM battery restrictions can prevent detection. Open the app after a force-stop; reboot restoration requires background location and OS cooperation. The service stays visible in the notification area while enabled.
- Once a local attendance record exists, no second automatic attempt is made that day. A durable state transition is committed before clicking Send to avoid duplicates on restart. Manual sending is user-controlled; review the group before repeating an uncertain send. Clearing app data removes the duplicate-prevention history.
- Local app-private preferences store the office pin, settings, and attendance history; backup is disabled. No location coordinates are included in the WhatsApp message. Android's geocoder may use its own network service to resolve the address. No backend or analytics SDK is included.
- To stop automation, switch it off and revoke accessibility access. No automatic sending occurs outside the configured window. Manual review/sending can occur later at your discretion.

## Source layout

- `Rule.kt`: fixed schedule, message formatting, conservative GPS gate.
- `Store.kt`: local persistence and atomic state transitions.
- `MonitorService.kt`: foreground location monitoring, wake-up alarms, reboot receiver, notifications.
- `WhatsAppService.kt`: opt-in accessibility-based WhatsApp sender, strict checks and manual fallback.
- `MainActivity.kt`: native setup, controls, pin verification, and history.
- `tests/RuleTest.kt`: JVM-only tests for time boundaries, weekdays, accuracy, mock rejection, and two-fix confirmation.

Run the rule tests with Kotlin CLI and Java installed:

```sh
./tests/run.sh
```

## Device acceptance checklist (not executed here)

- [ ] Install and launch APK on your Android device.
- [ ] Confirm office pin and precise location permission; verify no check-in outside radius.
- [ ] Verify morning alarm and background GPS with screen off; verify no Sunday/out-of-window record.
- [ ] Verify exact group name and WhatsApp view IDs with your installed WhatsApp version.
- [ ] Confirm one message in the group, including correct time, and no duplicate after restart.
- [ ] Check locked-screen behavior, permission denial, existing draft, and manual fallback.
- [ ] Reboot with background location permission; verify monitoring resumes.

## v3.0
Material 3 theme, bottom navigation, edge-to-edge insets, dashboard animations and state-gated attendance overflow actions. Automatic retry is limited to MANUAL_REQUIRED within the configured window; attempted/clicked messages require manual verification to avoid duplicates. Existing preferences and package ID retained. Build with `gradle wrapper --gradle-version 8.9` then `./gradlew :app:assembleDebug`. Android compilation and device tests are not verified in the source-generation environment.

## v3.1 live presence
Home requests GPS fixes approximately every five seconds while resumed, independently of the attendance service and schedule. Leaving Home or pausing the activity removes the listener. Fixes older than 20 seconds and mock fixes are rejected; accuracy over 35 m is weak. An uncertainty band around the configured radius avoids falsely claiming inside/outside. The display does not create attendance or send messages. Confirm the office pin and grant precise location first. GPS delivery intervals are not guaranteed by Android. Existing background attendance logic is unchanged.

## Manual attendance
Manual Send previews the current IST message and configured group, warns about location and duplicates, copies the message and opens WhatsApp. Select the group and send yourself. Review manual sends to confirm actual sending. Manual records are separate from verified automatic arrivals; automatic attendance may still run.

## 3.4 hybrid location update
Google Play Services Location 21.3.0 is used alongside native GPS, fused and network providers. The app cancels subscriptions when their owning screen/service stops and retries stalled dashboard/service acquisition. Workplace selection times out after 30 seconds; approximate fixes up to 100 m require confirmation. A recent cached fix may seed workplace selection and dashboard only. Attendance still requires two distinct recent fixes, maximum 35 m accuracy, distance plus accuracy inside the configured radius, eligible schedule and non-mock readings. Provider diversity does not guarantee independent measurement sources. Google Play Services is optional at runtime; native providers remain available. Android build and physical-device verification are required.

## 3.5 update
Manual Send queues a separate persistent accessibility send job after confirmation; without accessibility it retains the clipboard fallback. Manual pending jobs expire after two minutes. Launch retries are bounded by the existing navigation deadline; send clicks are never retried automatically. A click is not proof of delivery. Existing chats are left via Back without overwriting drafts. Home requests fresh fixes, refreshes older preferred fixes, and shows provider. Google fused requests wait for accurate location. Verify the saved office pin against a known map reference; reported accuracy is not guaranteed. Strict attendance gate remains unchanged. Android compilation and WhatsApp device testing are required.
# GeoNotify
