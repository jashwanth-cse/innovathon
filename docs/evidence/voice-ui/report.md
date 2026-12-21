# Voice-first dark UI checkpoint — 2026-12-21

Objective: apply the attached dark/lime visual reference to the existing Compose shell and connect user-initiated voice commands to actual app actions. This is an integration slice, not the final product.

Changes: `MainActivity.kt` dark palette and global voice action; `VoiceCommand.kt` deterministic parser; `VoiceCommandTest.kt` five cases; `VisionHarnessActivity.kt` requested target and auto-start; plan/status updates. No new dependency or model download. The device speech recognition service may use network; tapping Speak explicitly launches it. No background microphone session is created.

Build: `gradlew.bat --offline :app:testDebugUnitTest :app:assembleDebug --no-daemon --console=plain --max-workers=2`, exit 0, 14 tests, 0 failures. APK SHA-256 `07F842CD76967AB23BA72969BC5F09344FB6E47E1A55FDEB5C00F5659F07A5C1`. `adb install -r`, exit 0; launched on Android 16 real phone (identifiers redacted). No AndroidRuntime crash appeared in scoped Logcat check. Dark home screenshot: `docs/evidence/review-mvp/dark-home.png` (local, ignored from Git). Initial capture was a black transition frame; later capture showed rendered UI.

Commands implemented: explore opens camera; find bottle/chair/person/backpack/cup passes a supported target to the camera harness; mapped sample destinations open the sample route; alternate route applies a **simulated** block; repeat, stop, home, English and Tamil update local actions. Unknown requests such as a nearby hospital return an unavailable response. These are deterministic local intents, not Gemini function calls. Voice recognition and audible outcomes on this build: **PENDING human check**. Camera model accuracy at 0.4: **NOT RUN**. TalkBack, Tamil recognition, full end-to-end journey: **NOT RUN**.

Manual check: tap Speak a command; say “Take me to the restroom” and confirm sample route plus spoken warning. Return and say “Explore my surroundings”; while stationary, confirm the camera starts. Then say “Stop” from the main screen. Report any recognition failure or unexpected state. Do not walk or use this as independent navigation.
