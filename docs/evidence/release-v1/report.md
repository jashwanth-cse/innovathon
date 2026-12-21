# Vali Thunai v1.0.0 release checkpoint

## Actual checks

| Area | Result | Evidence |
| --- | --- | --- |
| Android debug unit tests | PASS | 60 tests, 0 failures. |
| Android debug/release builds | PASS | Offline Gradle `:app:testDebugUnitTest :app:assembleDebug :app:assembleRelease`, exit 0. |
| Release camera packaging | PASS (static) | APK manifest includes `VisionHarnessActivity`; `MainActivity.openVision` no longer gates on debug. No release-device runtime check. |
| Signing | PASS | APK Signature Scheme v2/v3 verified, one signer. SHA-256 `6F60B6B90ECD1FC1A770E9ADAD1B3F0EDFCCA91F2AFD4BBF984113AD293C64F5`. Keystore and password remain in ignored `.local-signing/`; backup required. |
| Currency speech | PASS (unit) | Test proves two ₹100 notes are spoken as “two notes of 100 rupees each” with total ₹200. Release TTS on phone NOT RUN. |
| Studio unit tests/build | PASS | 5 domain tests; TypeScript and Vite production bundle. |
| Firebase deploy | PASS | Rules compiled and deployed, indexes deployed, Hosting URL `https://vali-thunai.web.app` returns HTTP 200. |
| Live Maps/Auth/pack publish | NOT RUN | Browser interaction and Firebase authentication unavailable to automated checks here. |
| Mobile published-pack retrieval | NOT IMPLEMENTED | APK uses bundled campus packs only. |
| Release APK physical test | NOT RUN | User opted to install from GitHub Releases later; ADB lists no phone. |
| Real SRIT walking turns/arrival | NOT RUN | Requires supervised outdoor physical trial with adequate GPS. |

## External requirements

Gemini and openrouteservice keys must be entered in the release app Settings; none are bundled. Currency counting needs the teammate's Flask/Ollama backend through its configurable HTTPS URL. Studio uses Google Maps and Firebase services; live use depends on those project configurations and network access. No image or location was sent in this release packaging check.

## Scope of publication

The signed APK includes Explore/Find, currency scanning, SRIT and sample campus activities, and Vali Thunai branding. Mobile download of Studio-published packs and live feature acceptance remain open. This is an MVP release, not a validated mobility aid.
