# Adaptive camera acquisition — 2026-12-21

Module: review camera quality slice. Objective: retain working Explore, Find, voice, Gemini and cyan UI while improving image quality and replacing technical reconnecting text. Branch `feat/review-mvp`. Gate: **PARTIAL — physical image-quality comparison pending**.

## Diagnosis and decisions

- Source-confirmed loss of detail in the AI path: CameraX `ImageAnalysis` was left at its default resolution preference (documented 640×480), and every cloud frame was then scaled to **480 pixels wide** and compressed at **JPEG quality 60**. That can reduce recognizability of small or distant objects. The code used `ImageProxy.toBitmap()`, so there is no custom YUV conversion to blame. The raw Y plane is now sampled with its actual row and pixel strides for quality metrics; CameraX still performs bitmap conversion.
- The app selected `DEFAULT_BACK_CAMERA` and bound Preview plus Analysis once per activity start. Existing `STRATEGY_KEEP_ONLY_LATEST` and `finally { image.close() }` were retained. Source inspection did not show repeated per-frame rebinding or a Compose brightness filter.
- ADB camera service inventory showed a back camera with AE compensation range **−20…+20 indices at 0.1 EV per index**, continuous AF mode, and flash availability. Android Low Light Boost AE mode was absent from that rear camera's listed modes; the code checks capability before enabling it. The camera also has other physical IDs with different capabilities, so the selected CameraX camera is logged at runtime rather than inferred from hardware inventory alone.
- The old proxy returned HTTP 200 for one synthetic, nonprivate JPEG and the text endpoint returned HTTP 200. The user's earlier “Visual assistance reconnecting” therefore cannot be attributed to a persistent proxy outage; intermittent network or request failure remains possible. The app now shows “Camera preview live. Visual description unavailable” on a failed description and never displays “reconnecting.” The failure remains visible rather than implying a valid observation.
- A native camera/PreviewView/raw-frame/exact-sent-JPEG side-by-side comparison under identical light was **NOT RUN** because the requested controlled scene capture was deferred. Preview overexposure and focus recovery are therefore **not yet proven fixed**.

## Implementation

`AdaptiveVisionEngine.kt` samples Y luminance and calculates mean, dark and highlight fractions, percentile contrast and variance of Laplacian; the gyroscope reports angular speed. Persistent dark/overexposed/fast-motion frames give a short uncertainty warning and are not uploaded as if current. A bounded exposure controller changes at most one EV index after repeated evidence, 1.5 s cooldown, only after AE convergence and while motion is low. It respects the device's reported EV range. Camera2 interop requests continuous picture AF, AE and AWB; Low Light Boost is enabled only if advertised. Torch is a visible user action only for dark conditions, never automatic.

Analysis requests 1280×720 with CameraX's supported-resolution fallback; actual resolution is logged. Preview and analysis share one camera session. Cloud frames are copied off the analyzer, encoded asynchronously at up to 1280 pixels on the long edge and JPEG quality 88. If the payload exceeds 900 KB, it falls back to 960 pixels and quality 85. The local proxy's size limits were raised accordingly. Stale cloud responses over 10 s are rejected. Scoped Logcat records metadata, image statistics, JPEG dimensions/bytes and timings without storing frame pixels or narration text.

No CLAHE, gamma, denoising or sharpening was enabled: their benefit versus the original frame has not been demonstrated, and blind enhancement could erase or invent detail. The higher-resolution original is the current inference input.

## Evidence

- `gradlew.bat --offline :app:testDebugUnitTest :app:assembleDebug`: exit 0; **28/28 Android tests**, including three adaptive-quality/exposure tests; no new dependency download.
- `python -m py_compile tools/review_ai_proxy.py`: exit 0. `python -m unittest discover -s tools -p test_review_ai_proxy.py -q`: exit 0, **3/3** proxy tests.
- Final debug APK: `app/build/outputs/apk/debug/app-debug.apk`; SHA-256 `44EC1DD038F0E126CEAEE90F25C79D2CEB5B33D897D1623CA02986411D8DA3D4`; `adb install -r`: exit 0 on Vivo Android 16 (identifier redacted). Local proxy and ADB reverse active.
- User observed Explore preview and descriptions working on the first installed camera build. After the final APK with JPEG fallback was installed, the user again reported “Camera ready; descriptions work” in normal indoor light: **PASS (user-observed)** for live preview and a description. The exact description, visual clarity relative to native camera, and absence of transient error text were not independently captured. ADB found AccessPath at Home by the next scoped read, so post-change frame metrics were **NOT RUN**.
- Seven camera-to-audio-start timings from the preceding build's scoped logs were **2329, 3108, 3841, 4379, 5256, 6023, 9694 ms** (p50 4379 ms, p95 9694 ms by nearest-rank on seven samples). Scene and network conditions were not controlled, so this is a limited pre-change reference, not a validated benchmark. Post-change latency: **NOT RUN**.
- Actual raw/preview/JPEG screenshots, recognition accuracy, false-positive rate, exposure/focus recovery, preview FPS and varied-light trials: **NOT RUN**. No claim of sub-second response or improved recognition accuracy.

## Required physical check

With a nonprivate object, remain stationary and compare native camera and AccessPath Explore in the same indoor light. Repeat in bright, backlit and dim conditions; never walk or use stairs. Report whether preview and spoken descriptions match the scene, whether the optional Torch control appears only when dark, and any crash. A sanitized one-frame capture and scoped Logcat metrics are needed to locate any remaining preview-versus-analysis mismatch. See `TEST_PROTOCOL.md` for the broader controlled benchmark; it has not passed.

Files: `AdaptiveVisionEngine.kt`, `AdaptiveVisionEngineTest.kt`, `VisionHarnessActivity.kt`, `MainActivity.kt`, `tools/review_ai_proxy.py`, `STATUS.md`, this report. No model, SDK or dependency was downloaded. No API key or camera frame was committed.
