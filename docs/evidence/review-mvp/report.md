# Review MVP checkpoint — 2026-12-21

## Objective and decisions
Build a consumer-facing demonstration from the approved M00 shell and M01 camera harness. The attached layout reference informed pale blue surfaces, deep teal actions, white rounded cards, and large controls. The route uses invented sample-college nodes and distances; its start position and accessibility are unverified. It is explicitly simulated. The local vision model remains a debug aid with an open M01 accuracy gate. Cloud AI is unavailable because the local key is not visible and no free-tier eligibility has been verified. No camera or audio is sent off-device.

## Changed files
- `app/src/main/java/org/accesspath/prototype/MainActivity.kt`: onboarding, home, feature cards, facilities, sample route, reroute control, local speech, settings, explicit unavailable state.
- `app/src/main/java/org/accesspath/prototype/Venue.kt`: sample graph and shortest-path engine.
- `app/src/test/java/org/accesspath/prototype/VenueTest.kt`: route, reroute, invalid destination, disconnected route tests.
- `app/src/main/AndroidManifest.xml`: app label.
- `STATUS.md`: checkpoint state.

## Commands and evidence
- `gradlew.bat --offline :app:testDebugUnitTest :app:assembleDebug --no-daemon --console=plain --max-workers=2`: exit 0, 9 tests, 0 failures, debug APK assembled.
- Final layout-fixed APK: `app/build/outputs/apk/debug/app-debug.apk`, 62,226,152 bytes, SHA-256 `F3CDFA6A0F0BF1D68AC2D1E317EB06B1EF5DE5AF49CE3CCE5C8AE5CEBED93BE4`.
- The phone reconnected after the first ADB check. `adb install -r`: exit 0 (`Success`); `am start`: exit 0; `dumpsys activity` showed `MainActivity` resumed. Real device Android 16, 1080×2400, 440 dpi; model and serial redacted from this report.
- On-device screenshots: `review-screen.png`, `home-screen.png`, `route-screen.png`, `route-detail.png`, `final-home.png`. `final-home.png` shows the status bar spacing fix. The screenshots are UI evidence, not proof of speech quality or camera accuracy.
- Human reported **PASS** for audible route speech, Stop silencing it, route/map and controls readable, and live camera preview starting while stationary. TalkBack on this new build: **NOT RUN**. Reroute on device: **NOT RUN**; Dijkstra reroute unit test: **PASS**.
- Windows user environment variable `ACCESSPATH_GEMINI_API_KEY`: became visible after installation. Cloud request test: **NOT RUN** pending free-tier/billing confirmation. No API calls were made; the key value was never printed or committed.
- Model: inherited EfficientDet-Lite0 int8; see M01 report for source/hash. The approved 0.4 confidence experiment is in this APK but no physical retest has been run. Existing 0.6 results must not be attributed to this build.

## Manual review demo after reconnect
1. Launch AccessPath; select English or Tamil and Continue. Confirm text and buttons are readable with TalkBack.
2. Open Explore surroundings or Find an object, start camera, and point at an ordinary object while stationary. These currently lead to the M01 test harness; do not treat a missing detection as a clear path.
3. Open Find facilities, choose Restroom, and inspect the sample route/list/map. Tap Speak route, then Stop guidance. Confirm spoken words can be heard and stopped.
4. Tap Simulate confirmed north corridor block. Confirm the route switches through South corridor; remove the block to restore it. This is a simulation, with no indoor localization.
5. Open Settings and switch language and speech speed. Open AI assistant and confirm the unavailable message is honest.

## Limitations and next action
Verify local key visibility and free-tier status before cloud work. M01 five-class benchmark remains failed/incomplete and requires a separate 0.4 controlled retest. No safe independent navigation claim.
