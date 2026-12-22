# GeoNotify Permissions Page — Reference UI

UI-only patch against the previously supplied `GeoNotify-Location-Points-Reference-UI.zip` source.

## Changes
- Replaces the original Android permissions button panel with four individually tappable cards matching the screenshot's layout.
- Precise Location: requests precise/fine location when not granted; otherwise opens app settings to review precision.
- Background Location: uses the existing Android-version-aware `backgroundPermission()` flow.
- Exact Alarms: opens the OS's exact-alarm access settings on Android 12+; falls back to app details when unavailable.
- Battery Optimization: opens the battery optimization settings.
- Uses existing dark/light/accent styling and bottom navigation. No changes to location tracking, IN/OUT rules, WhatsApp, or data persistence.

## Apply
Back up your modified MainActivity.kt first. Review `permissions-ui.patch` if your local MainActivity.kt is different from the previous Location Points UI release. The ZIP includes a complete replacement MainActivity.kt based on that prior release; replacing it directly can overwrite unrelated changes.

```bash
cd ~/Projects/GeoNotify
git diff > ~/geonotify-before-permissions-ui.patch
unzip -o ~/Downloads/GeoNotify-Permissions-Reference-UI.zip
./gradlew :app:assembleDebug
adb -s 9LMZNBVO6T79DM4D install -r app/build/outputs/apk/debug/app-debug.apk
```

## Testing
Open Settings -> Permissions and test each card. Verify the OS settings open, back navigation returns to GeoNotify, and background location or exact alarms are not erroneously shown as granted. No runtime grants are bypassed.

Note: Source consistency and ZIP integrity checks were performed. Full Android compilation and phone visual testing were not performed in this environment.
