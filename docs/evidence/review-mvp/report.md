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
- APK: `app/build/outputs/apk/debug/app-debug.apk`, 62,225,987 bytes, SHA-256 `C3F0F59CDD17F1FE4ABD1CCA8FBDBF1211A6A27367A05873D3A7275899272833`.
- `adb devices -l`: exit 0, no connected devices. Install, launch, TalkBack, TTS audio, camera, and on-device navigation UI checks: **BLOCKED / NOT RUN**.
- Windows user environment variable `ACCESSPATH_GEMINI_API_KEY`: absent as of this checkpoint. Cloud request test: **NOT RUN**. No API calls were made.
- Model: inherited EfficientDet-Lite0 int8; see M01 report for source/hash. The approved 0.4 confidence experiment is in this APK but no physical retest has been run. Existing 0.6 results must not be attributed to this build.

## Manual review demo after reconnect
1. Launch AccessPath; select English or Tamil and Continue. Confirm text and buttons are readable with TalkBack.
2. Open Explore surroundings or Find an object, start camera, and point at an ordinary object while stationary. These currently lead to the M01 test harness; do not treat a missing detection as a clear path.
3. Open Find facilities, choose Restroom, and inspect the sample route/list/map. Tap Speak route, then Stop guidance. Confirm spoken words can be heard and stopped.
4. Tap Simulate confirmed north corridor block. Confirm the route switches through South corridor; remove the block to restore it. This is a simulation, with no indoor localization.
5. Open Settings and switch language and speech speed. Open AI assistant and confirm the unavailable message is honest.

## Limitations and next action
Reconnect and authorize the phone, then install and perform the manual review. Verify local key visibility and free-tier status before cloud work. M01 five-class benchmark remains failed/incomplete and requires a separate 0.4 controlled retest. No safe independent navigation claim.
