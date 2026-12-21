# Currency recognition integration checkpoint — 2026-12-22

## Objective and decisions

Integrate the teammate's Flask + Ollama currency API into AccessPath. The user supplied `https://delana-subopposite-angelina.ngrok-free.dev` and requested direct image upload. The base URL is editable in Settings and stored in app-private preferences. The existing CameraX, Compose, TTS, and HTTPS stack was reused; no dependency, model, SDK, or data was downloaded. This feature does not attempt counterfeit detection.

## Changes

- `app/src/main/java/org/accesspath/prototype/CurrencyApi.kt`: HTTPS health check and multipart JPEG upload, bounded timeouts and response size, JSON validation of counts, subtotals and total, concise spoken breakdown.
- `app/src/main/java/org/accesspath/prototype/CurrencyScanActivity.kt`: full-screen live camera, automatic settled-frame capture, JPEG rotation/resize in memory, limited automatic retries, TTS and voice rescan/repeat/home with accessible touch controls.
- `app/src/main/java/org/accesspath/prototype/MainActivity.kt`, `VoiceCommand.kt`, `app/src/main/AndroidManifest.xml`: voice entry points, home entry, configurable URL and camera activity.
- `app/src/test/java/org/accesspath/prototype/VoiceCommandTest.kt`: three currency command tests.

## Actual checks

| Check | Result | Evidence |
| --- | --- | --- |
| Cached offline build and unit tests | PASS | `.\gradlew.bat --offline :app:assembleDebug :app:testDebugUnitTest --console=plain` exit 0; 59 unit tests across 12 suites. |
| Backend health | PASS | `GET /api/health` HTTP 200; response said backend running, Ollama reachable, `moondream:1.8b` available. No new model fetched by AccessPath. |
| Backend no-currency/error response | PASS | Generated 800×600 white JPEG POST to `/api/recognize-currency` returned HTTP 422 with `success:false`, `error.code:UNCLEAR_IMAGE`; no user image involved. |
| Device install | PARTIAL | `adb install -r app\build\outputs\apk\debug\app-debug.apk` exit 0, `Success`; Vivo V2334, Android 16. A full-frame update was installed after the initial single-note check. The subsequent error-specific retry correction built but has not been installed because ADB disconnected. |
| Single physical note, initial build | PASS | ADB UI text displayed `₹ 100` and `1 × 100 = 100`; user confirmed the note was ₹100 and speech matched once. No frame retained. |
| Final full-frame build, two denominations | NOT RUN | ADB disconnected just after opening scanner; no result read yet. |
| Final build: single note, blank scene, service unavailable, voice rescan/repeat/home | NOT RUN | Awaiting phone and physical tests. |
| Screenshot inspection | NOT RUN | The preview contains raw camera imagery; no screenshot was retained. UI hierarchy text was inspected instead. |

## Manual completion steps

1. Reconnect ADB and keep the phone unlocked. Open **Count money** from home or say **Count my money**.
2. Place a single ₹100 note flat in good light anywhere in the camera preview. Confirm one automatic capture, one spoken result and matching on-screen total.
3. Place two different notes side by side; say **Rescan** using Speak or tap Rescan. Record physical denominations and displayed breakdown/total.
4. Point at a blank surface and rescan. Confirm no amount is invented. Test **Repeat** and **Home** voice controls.
5. With the service intentionally unavailable, rescan and verify a clear error and no stale amount. Restore the service URL afterward.

## Limitations and gate

Recognition accuracy is determined by the teammate's backend and has only one physically confirmed note trial. The ngrok URL and Ollama process must remain available. Voice commands use the phone's existing user-initiated speech service. The latest APK needs installation; final full-frame capture and multiple-note correctness need physical confirmation. This checkpoint must not be called fully verified yet.
