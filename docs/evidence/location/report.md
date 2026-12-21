# Local GPS capability — 2026-12-21

Voice command “Where am I?” requests Android precise-location permission and obtains a current `LocationManager` fix on Android 11+ (last-known fallback on older supported Android). `LocationQuality` rejects fixes older than 15 seconds or with accuracy worse than 50 metres; unavailable, stale, and low-accuracy states say guidance is paused. Coordinates remain on device and are not logged or sent to Gemini. This does not implement routing, indoor positioning, or verified accessibility.

Offline Gradle `:app:testDebugUnitTest :app:assembleDebug`: exit 0, 23 tests, 0 failures, including three new location-quality cases. Merged debug manifest contains `ACCESS_FINE_LOCATION`. `adb install -r`: exit 0 on Android 16 real phone (identifiers redacted). Scoped AndroidRuntime Logcat: no crash entry. APK SHA-256 `7A2CD14C09D37A239964447EFE9DBB844520992155F4AE360248E57B162DEF86`. Human permission/GPS result: **PENDING**. No location coordinates are stored in this report.

The openrouteservice key `ACCESSPATH_ORS_API_KEY` remains absent. Real pedestrian routing, turn instructions, arrival, nearby facility search, and outdoor rerouting: **BLOCKED/NOT RUN**. The currently displayed sample venue is not a real outdoor route.
