# GeoNotify Location Points UI patch

Implements the requested screenshot layout in Settings → Manage location points → Location Points.

- Saved Locations section and dynamic point count.
- Single selected point with radio-style selection and Active badge.
- Three-dot menu for Edit and Delete; deletion requires confirmation.
- Add Location Point and Import Google Maps Link action cards.
- Retains existing Store.selectPoint, Store.saveExtra, editWorkplace, showLocationLinkInput, and MonitorService.wakeRunning functionality.
- Does not modify Store.kt, MonitorService.kt, WhatsApp sender, or attendance records.

## Apply

This incremental patch is based on the previous GeoNotify Working Days Alignment Fix MainActivity.kt, which itself builds on v5.1 UI. Back up any later modifications before applying.

```bash
cd ~/Projects/GeoNotify
git diff > ~/geonotify-before-location-ui.patch
unzip -o ~/Downloads/GeoNotify-Location-Points-Reference-UI.zip
./gradlew :app:assembleDebug
adb -s 9LMZNBVO6T79DM4D install -r app/build/outputs/apk/debug/app-debug.apk
```

If your local MainActivity.kt has changed since the working-days patch, merge the `workplaceLocations()` function and the two drawable XMLs rather than overwriting the file.

## Validation
Static code and ZIP integrity inspected. Full Android compilation and physical-device rendering not run here.
