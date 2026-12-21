# Immersive navigation checkpoint

The existing venue graph uses local fictional coordinates and a flat Compose Canvas. The outdoor feature reads location once through Android `LocationManager`; it has no continuous tracking. Neither MapLibre nor Google Play Services Location is cached.

Added `CampusProjection.kt`, an isolated pure Kotlin perspective transform for a 55° pitched view, and two unit tests. `gradlew.bat --offline :app:testDebugUnitTest` exited 0. This transform is **not yet connected to the app renderer**. No APK was built or installed for this checkpoint, and no immersive UI or live GPS result is claimed.

The required Fused Location Provider coordinate is `com.google.android.gms:play-services-location:21.4.0`, source `https://maven.google.com/`, Android phone runtime. Estimated download size including transitive artifacts: unknown. Google Play services terms apply. Approval has been requested before resolution. A stationary outdoor fix check has also been requested; the last indoor test did not yield a usable fix. Outdoor walking, marker tracking, camera following, voice turns and visual comparison are NOT RUN.

Next action after dependency approval and a usable outdoor fix: integrate continuous location updates, validate stale/jitter rejection locally, build the perspective presentation, install and inspect device screenshots, then conduct only a supervised controlled walk.
