# Vali Thunai

### A voice-first companion for everyday access

Vali Thunai brings live scene descriptions, object finding, mapped campus guidance, and currency counting into one accessible Android experience. It serves blind and low-vision users who benefit from spoken context and large, high-contrast controls. The name means *a companion for the journey*.

> **MVP boundary:** This assistive prototype cannot establish a clear path or guarantee safe independent navigation. Continue using a cane, guide dog, or sighted support. Campus directions require a reliable outdoor GPS fix; camera descriptions and currency estimates can be wrong.

## The experience

| Journey | What the MVP does | What it needs |
| --- | --- | --- |
| Explore surroundings | Opens a live camera and speaks sampled scene observations. | Camera permission, Gemini key, network, camera-sharing consent. |
| Find an object | Opens the vision flow with a named search target. | Supported target and vision prerequisites. |
| Navigate SRIT campus | Shows a tilted geographic map, mapped paths, place labels, position, and route guidance to KML-derived points. | Precise location and a fresh, accurate outdoor fix. Entrances and accessibility attributes are unverified. |
| Count money | Captures a settled full-frame JPEG, sends it to the configured Flask/Ollama service, validates totals, then displays and speaks the estimated breakdown. | Camera permission, active currency service, network. No counterfeit detection. |
| Ask AI | Sends a typed question to Gemini. | Gemini key and network. |

The home screen accepts phrases including **“Explore my surroundings,” “Find my bottle,” “Take me to the canteen,”** and **“Count my money.”** The currency screen supports **Rescan**, **Repeat**, and **Home** through speech and accessible buttons. Speech recognition starts when the user invokes it; there is no wake word or always-on microphone.

## Designed for clarity

- A premium Cyan 700 palette, legible cards, prominent voice actions, and minimal camera overlays.
- Local route calculation, position quality filtering, camera quality checks, and currency arithmetic validation.
- Consent-based cloud use: sampled frames go to Gemini; one selected image goes to the currency service per attempt. Images are not saved by default.
- Guidance pauses when position is stale or uncertain. The app does not infer a safe path from camera observations.

## Technology

| Layer | Implementation |
| --- | --- |
| Android UI | Kotlin, Jetpack Compose, Material, TalkBack-compatible controls |
| Camera | CameraX Preview and ImageAnalysis, automatic full-frame capture |
| Voice | Android speech recognition and TextToSpeech |
| Vision | Gemini descriptions and a local debug MediaPipe detector |
| Currency | Teammate Flask + Ollama API over HTTPS through a configurable ngrok URL |
| Navigation | Local KML-derived Venue Accessibility Pack, graph routing, Fused Location Provider, MapLibre |
| Networking | Direct HTTPS; user API keys kept on device with Android Keystore |

The currency URL can be changed in **Settings → Currency service URL**. Its Flask server and Ollama model must be available. Release builds include no Gemini or openrouteservice key: enter these in Settings. No computer proxy is needed.

## Get started

1. Install the APK from [GitHub Releases](https://github.com/jashwanth-cse/innovathon/releases) or build locally.
2. Grant camera and location permissions only for the features you use.
3. Add Gemini and outdoor route keys in Settings if needed; enable camera and location sharing separately.
4. For currency counting, hold notes flat in good light anywhere in the preview. Capture begins automatically.
5. For campus guidance, stand outdoors, wait for a good GPS fix, and speak a mapped destination. Use a sighted helper for controlled evaluation.

### Build from source

Use JDK 17, Android SDK 35 and a device or emulator. Offline builds require cached Gradle dependencies.

```powershell
.\gradlew.bat --offline :app:testDebugUnitTest :app:assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

The package ID remains `org.accesspath.prototype` so installed prototypes can update without losing settings. The displayed app name is **Vali Thunai**.

### Release links

- [Download v2.0.0 APK](https://github.com/jashwanth-cse/innovathon/releases/download/v2.0.0/Vali-Thunai-v2.0.0.apk)
- [Download v1.0.0 APK](https://github.com/jashwanth-cse/innovathon/releases/download/v1.0.0/Vali-Thunai-v1.0.0.apk)
- [Vali Thunai Studio](https://vali-thunai.web.app)

The release APK is signed with the Vali Thunai release key. An existing debug-signed prototype cannot be upgraded in place because its signing certificate differs; uninstalling it removes locally saved settings and API keys. Back up the release keystore for all future updates.

## Venue data and evidence

The SRIT geometry comes from the supplied `Map.kml`, converted into `app/src/main/assets/srit.accesspack` and GeoJSON. One small graph connector was confirmed by the venue contributor. Mapped POIs are approach points, not verified entrances. Sample indoor routes remain demonstrations.

See [STATUS.md](STATUS.md) and [test evidence](docs/evidence) for observed results and open limitations. Physical walking, currency accuracy across denominations, and unreliable-network behavior need further supervised trials.

![SRIT map on a test phone](docs/evidence/srit-navigation/phone-map-initial.png)

Studio builds and deploys separately from the Android APK. Its Firebase-hosted editor supports drawing paths and places, Google Maps display, draft management and publishing. Mobile retrieval of newly published Studio packs is not yet connected; the APK currently includes the bundled campus packs. Live Google Maps, authentication, publishing and mobile retrieval still need end-to-end verification.

## Product scope

Vali Thunai is a hackathon MVP for assistive access, not a certified mobility aid, payment verifier, or emergency service. Its goal is to reduce friction in daily tasks while keeping uncertainty visible and control with the user.
