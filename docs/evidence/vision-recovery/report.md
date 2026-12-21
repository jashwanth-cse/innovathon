# Vision recovery checkpoint — 2026-12-22

## Root cause

The camera preview is local CameraX, while detailed scene descriptions POST sampled JPEG frames to `http://127.0.0.1:8765/vision` through a computer proxy. At diagnosis, no process was listening on port 8765 and `adb devices -l` listed no device, so the proxy and USB reverse tunnel were unavailable. The prior consumer path replaced missing cloud speech with “Camera preview live. Visual description unavailable.” Although the bundled debug detector was still processing frames, its labels were not used for consumer speech. The current build therefore had a camera preview but no descriptions.

## Changes

- Consumer Explore now uses fresh, supported on-device detector labels for concise spoken fallback when cloud speech is unavailable. It does not infer a clear path or distance from missing detections.
- The cloud path continues retrying; a successful response restores cloud descriptions. An empty cloud response no longer replaces an existing local observation with the old “description unavailable” text.
- `AutoTorchController` requires 12 consecutive dark samples to enable torch and 24 bright samples to disable it, with a 3-second minimum between changes. Camera capability and motion gates still apply. Torch is disabled when the camera stops.

## Evidence

`gradlew.bat --offline :app:testDebugUnitTest :app:assembleDebug` exited 0; 51 Android unit tests passed, including two new torch hysteresis checks. Debug APK SHA-256: `0000D6D182DF8BBCF42A1BA20F4645BD337823B382DF5250DD7E76F0438EDCE2`.

Phone installation, live fallback speech, darkness transition, torch behavior, cloud recovery and camera-to-audio latency are **NOT RUN**: ADB listed no connected device, and the user chose to install/test later. The bundled detector supports only a limited set of labels and has not passed the M01 five-class accuracy gate. The fallback does not provide reliable general obstacle or independent navigation guidance.

## Manual phone check

Install `app/build/outputs/apk/debug/app-debug.apk`, open Explore while stationary, and point at a well-lit chair or bottle. Confirm a local “Possible …” label and speech when the proxy is unavailable. Then, with the existing consented proxy/tunnel running, confirm a specific cloud description replaces it. In a controlled dim room, confirm the torch turns on after sustained darkness and turns off after steady bright light; avoid aiming at people. Stop should turn the torch off. Record actual results before claiming device pass.
