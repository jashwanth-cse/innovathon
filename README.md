# AccessPath review prototype

The current consumer build uses a light cyan theme. Its sample venue session supports spoken destination selection, explicit sample checkpoint confirmation, pause, resume, repeat, blocked-edge reroute, and stop. The sample map is illustrative and does not provide verified turns. “Where am I?” requests a device-local GPS fix and reports accuracy/freshness; it does not create an outdoor route. Real pedestrian routing awaits a free-tier `ACCESSPATH_ORS_API_KEY` and physical validation.

Android assistive prototype for a controlled, stationary demonstration. It does not establish a clear path, locate the user indoors, verify accessibility, or replace a cane, guide dog, or sighted support.

## Build and install

From this repository in PowerShell:

```powershell
.\gradlew.bat --offline :app:testDebugUnitTest :app:assembleDebug
adb devices -l
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n org.accesspath.prototype/.MainActivity
```

The debug APK bundles the previously approved local object detector. The `0.4` confidence experiment has not passed the M01 five-class physical gate. Camera observations are informational only. The sample venue map, facility names, distances, and simulated block are illustrations, not surveyed data.

The dark home screen has a **Speak a command** control. It launches the phone's speech service only after a tap; that service may use network. Verified spoken requests are “Take me to the restroom” and “Explore my surroundings.” Other supported phrases are parsed locally but have not been physically tested. No background listening or wake word is implemented.

## Optional text AI demo

In the **Ask AI** screen, only text a user types and explicitly sends goes to Gemini. The key stays on the computer. Microphone and location are not sent through this proxy. The computer and phone must stay connected by USB.
Cloud camera consent is set during onboarding or in Settings. After consent, opening Explore or Find starts sampled Gemini camera descriptions automatically. Small JPEG frames are sent through the local proxy no more than once every five seconds; no raw frame is saved. **Pause** stops uploads, and **Stop** closes the camera. Do not include people or private information in view during testing. Cloud descriptions are advisory and cannot establish a clear path. The diagnostic M01 controls remain in the Developer test lab.

Set the key as a Windows user environment variable named `ACCESSPATH_GEMINI_API_KEY` without putting it in Git. In a new PowerShell session:

```powershell
$env:ACCESSPATH_GEMINI_API_KEY = [Environment]::GetEnvironmentVariable('ACCESSPATH_GEMINI_API_KEY', 'User')
python tools/review_ai_proxy.py
```

In another terminal:

```powershell
adb reverse tcp:8765 tcp:8765
```

Open **AI assistant**, type a short general question, and tap **Ask AI**. If the proxy or USB link is absent, the app reports that the local proxy is unavailable. Stop the proxy with Ctrl+C after the demo. The proxy uses the Python standard library, binds to `127.0.0.1`, and makes a bounded text request to `gemini-3.5-flash-lite`. It does not write prompts or responses to disk. API availability and free-tier quotas remain controlled by the key owner's Google AI Studio project; see [model documentation](https://aistudio.google.com/docs/models) and [pricing](https://aistudio.google.com/docs/pricing).

## Suggested demo

1. Show the high-contrast home screen and stationary live camera observations. Do not use the camera while walking.
2. Open **Find facilities**, choose **Restroom**, and show the sample route, map, and spoken route. Tap **Stop guidance**.
3. Tap **Simulate confirmed north corridor block** to show the alternate graph route. Explain that the position and block are simulated.
4. Open **AI assistant** and ask a general text question if the local proxy is running. Do not enter personal information.

Evidence and known limitations are in [`docs/evidence/review-mvp/report.md`](docs/evidence/review-mvp/report.md) and [`STATUS.md`](STATUS.md).
