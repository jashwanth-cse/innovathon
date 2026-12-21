# Direct API migration — 2026-12-22

## Change

The computer proxy was a local key-holding HTTP service reached over ADB reverse. It failed whenever the proxy process or USB tunnel stopped. AccessPath now calls Gemini and openrouteservice over HTTPS from the phone. Gemini and ORS keys are entered once in Settings, encrypted with an Android Keystore AES-GCM key, and excluded from the APK and Git. Existing camera and outdoor-location consent controls remain required. Debug and release manifests grant internet access; debug cleartext traffic is disabled. No app source contains a localhost proxy endpoint.

Vision keeps one request in flight, samples the latest frame when available, shrinks JPEGs to 720px/quality 85 after slow responses, rejects observations older than 12 seconds, and delays new requests after HTTP 429. This prevents old camera descriptions being spoken as current. It cannot make a slow network respond in real time. As requested, the consumer screen only speaks fresh API scene descriptions; with no valid API response it shows a waiting/setup state without inventing objects. Routing stays local for the fictional venue; outdoor discovery and route requests now go directly to openrouteservice after consent and a usable location fix.

## Checks

`gradlew.bat --offline :app:testDebugUnitTest :app:assembleDebug` PASS, 51 unit tests, exit 0. APK SHA-256 `5FAD68AD89659FF6730391F54427A2C994D6D7E6EA35CE901B07B1A83BE5A3D7`. `rg` found no `127.0.0.1`, `8765`, or computer-proxy reference in app source. Merged debug manifest includes `INTERNET` and `android:usesCleartextTraffic="false"`. `adb install -r` PASS on Vivo Android 16. MainActivity launch command exited 0. The phone was locked with Vivo’s notification shade foreground, so Settings rendering, key entry, live Gemini output, slow-network behavior, and outdoor API response are **NOT RUN** on device yet.

## Remaining verification

User must unlock the phone and enter their Gemini key in AccessPath Settings; the Windows environment variable cannot securely populate the phone. The outdoor key is separate. With no key or connection, API-only observations cannot be guaranteed. Physical phone tests should check one still scene, a changed scene, poor connectivity, dim light with automatic torch, and Stop. Outdoor routing additionally needs a usable GPS fix and a selected destination. No independent-navigation safety claim is made.
