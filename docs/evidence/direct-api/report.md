# Direct API migration — 2026-12-22

## Change

The computer proxy was a local key-holding HTTP service reached over ADB reverse. It failed whenever the proxy process or USB tunnel stopped. AccessPath now calls Gemini and openrouteservice over HTTPS from the phone. Gemini and ORS keys are entered once in Settings, encrypted with an Android Keystore AES-GCM key, and excluded from the APK and Git. Existing camera and outdoor-location consent controls remain required. Debug and release manifests grant internet access; debug cleartext traffic is disabled. No app source contains a localhost proxy endpoint.

Vision keeps one request in flight, samples the latest frame when available, shrinks JPEGs to 720px/quality 85 after slow responses, rejects observations older than 12 seconds, and delays new requests after HTTP 429. This prevents old camera descriptions being spoken as current. It cannot make a slow network respond in real time. As requested, the consumer screen only speaks fresh API scene descriptions; with no valid API response it shows a waiting/setup state without inventing objects. Routing stays local for the fictional venue; outdoor discovery and route requests now go directly to openrouteservice after consent and a usable location fix.

## Checks

`gradlew.bat --offline :app:testDebugUnitTest :app:assembleDebug` PASS, 51 unit tests, exit 0. APK SHA-256 `5FAD68AD89659FF6730391F54427A2C994D6D7E6EA35CE901B07B1A83BE5A3D7`. `rg` found no `127.0.0.1`, `8765`, or computer-proxy reference in app source. Merged debug manifest includes `INTERNET` and `android:usesCleartextTraffic="false"`. `adb install -r` PASS on Vivo Android 16. MainActivity launch command exited 0. The phone was locked with Vivo’s notification shade foreground, so Settings rendering, key entry, live Gemini output, slow-network behavior, and outdoor API response are **NOT RUN** on device yet.

## Remaining verification

The user must unlock the phone for a live API check. With no connection or valid key, API-only observations cannot be guaranteed. Physical phone tests should check one still scene, a changed scene, poor connectivity, dim light with automatic torch, and Stop. Outdoor routing additionally needs a usable GPS fix and a selected destination. No independent-navigation safety claim is made.

## Demo credential update — 2026-12-22

User explicitly authorized bundling their existing Gemini and ORS keys in a demo APK and asked that keys saved later in Settings override them. The debug build reads the two Windows user environment variables at build time and generates debug-only BuildConfig fields. The values are not in tracked source or this report. Release BuildConfig fields are blank. `DeviceApi` first decrypts a saved device key; if none is usable, it reads the debug default. Saving a new key persists it in the app's private preferences encrypted by Android Keystore. Clearing the saved override restores the debug default. **Anyone who obtains this debug APK can extract its bundled credentials; it must not be distributed as a production build.**

`gradlew.bat --offline --no-daemon :app:testDebugUnitTest :app:assembleDebug` PASS after a compile error in the first attempt was corrected. 51 tests, 0 failures. Generated BuildConfig fields matched both existing user environment values in a local comparison that printed only booleans. APK SHA-256: `1439B0EFC97D0717219EC855A013EA07D126F92613B9389840DFF7FF8BE2FCE7`. `adb install -r` PASS on Vivo Android 16; activity launch command PASS, but `mCurrentFocus` remained Vivo `NotificationShade`. Actual Gemini scene output, ORS response, saved-key override, slow-network behavior, and torch response are **NOT RUN** on this APK. The user has been asked to unlock and test Explore while stationary. No raw image, response text, key, or device identifier was recorded in this report.

### Unlocked-phone update

After the user opened Explore, the installed APK recorded seven accepted Gemini vision responses in `AccessPathCloud` at 1,522, 1,776, 2,000, 2,071, 2,202, 5,506 and 7,398 ms (median 2,071 ms; observed range 1,522–7,398 ms). Four camera-to-audio-start readings were 1,674, 2,168, 5,516 and 7,599 ms (median 3,842 ms). JPEGs were 960×1280 at quality 88 for these requests. The user reported both nonprivate objects were described correctly and the descriptions changed. This is a **PASS (user-observed)** for direct Gemini scene description and a timing-log **PASS** for speech initiation. Slow-network failure, key replacement, automatic torch in darkness, and outdoor ORS call remain **NOT RUN**. No frames or response text were captured.
