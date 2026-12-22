# GeoNotify v5.0 – Location Points (incremental patch for v4.9)

This patch changes **multiple simultaneously enabled workplaces** to **multiple saved Location Points with one selected active point**. It does not change the WhatsApp session, attendance history or current IN/OUT send rules.

## Features
- Save named location points with individual geofence radius (10–10000 metres; 100 metres default).
- Existing primary Nithil Innovations location remains available, along with existing additional locations.
- Tap a point to make it active; only this point is considered by automatic attendance and live presence.
- Add/edit/delete supplementary location points; existing point IDs are migrated when saved.
- Import coordinates directly from Google Maps URLs, `geo:` links, plain coordinate pairs, and the Google Maps Android Share sheet.
- For `https://goo.gl/maps/...` and `https://maps.app.goo.gl/...` short URLs, resolve trusted HTTPS redirects in the background. Not all Google Maps links contain a unique precise pin; if resolution fails, nothing is saved. Some place-only Google Maps URLs require a Maps pin share instead.
- When the active point changes, monitoring resets its two-fix verification gate; existing manual IN entries continue preventing duplicate automatic attendance.

## Apply without losing local user data

From your GeoNotify project root:

```bash
# Recommended: commit or stash your own source changes before applying any patch
cp app/src/main/java/com/geonotify/attendance/MainActivity.kt /tmp/GeoNotify-MainActivity-before-v5.kt
cp app/src/main/java/com/geonotify/attendance/Store.kt /tmp/GeoNotify-Store-before-v5.kt
unzip -o /path/to/GeoNotify-v5.0-Location-Points-Patch.zip
./gradlew :app:assembleDebug
adb -s 9LMZNBVO6T79DM4D install -r app/build/outputs/apk/debug/app-debug.apk
```

Use the provided ZIP in place of `/path/to/...`. **Do not run `adb uninstall` or clear app data**; those actions may remove attendance records and the WhatsApp session. The ZIP intentionally does not contain `whatsapp.aar`; it uses your existing app library.

## Test safely
1. Open **Settings → Location Points → Add Location Point**.
2. Paste a map share URL and tap **Resolve link**. The coordinates must populate; review them before saving.
3. Save the point, then tap its row to make it **ACTIVE**.
4. Return to Home and verify presence shows the selected point, not any other saved point.
5. Check the `GeoNotifyMonitor` log tag for point and GPS status. Do not reset a successful IN to force a duplicate test.
6. Verify the intended point and attendance window on a new attendance day before relying on automatic sending.

## Validation limits
The parser was compiled with Kotlin and passed static input examples (plain coordinates, Maps `@` link, Google Maps query, Maps `!3d!4d` pin). A full Android Gradle compile and a physical-device/WhatsApp test were **not** possible in this environment. Live Google redirect extraction depends on the particular share link, connectivity and Google's redirect behavior. No claim of guaranteed WhatsApp delivery.
