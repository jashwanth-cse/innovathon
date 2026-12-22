# Camera voice follow-up checkpoint

The home orb now opens Explore directly. The camera's Ask control stops ongoing TTS, invokes the phone speech service, and sends the next sampled camera image with the heard question to Gemini. Normal sample spacing changed from 5,000 ms to 2,500 ms while retaining request serialization and stale-response rejection.

Offline debug build and 64 Android tests: PASS. Release variant: PASS. Release-key signed branch APK installed on Vivo Android 16 with `adb install -r`: PASS. Camera UI and spoken question correctness: NOT RUN; ADB became unresponsive before inspection and human observation is pending. Actual camera-to-audio latency in this build: NOT RUN.

This uses discrete HTTPS image requests and a user-triggered Android speech prompt. It is not Gemini Live, has no always-listening microphone and cannot promise instantaneous answers. The existing Gemini key and camera consent remain required. No new model or dependency was downloaded.
