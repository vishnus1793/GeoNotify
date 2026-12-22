# GeoNotify — Working Days alignment fix

Apply on top of the GeoNotify v5.1 Attendance Schedule UI patch.

## Changed
- First row: Mon, Tue, Wed, Thu; second: Fri, Sat, Sun.
- Consistent four-column widths with 44dp minimum touch height.
- No label wrapping on narrow devices.
- Selected and unselected states remain accessible and save through the existing `checks` map.
- All other schedule and attendance logic unchanged.

## Apply
Back up your existing `MainActivity.kt`, then extract this ZIP into the project root. Build with `./gradlew :app:assembleDebug` and install with `adb install -r`.

This is a source-only patch. Android build/device validation has not been performed.
