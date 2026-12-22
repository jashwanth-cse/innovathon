# Vali Thunai v2.0.0 release evidence

- Source branch: `feat/v2-product`, based on v1 main through `feat/multilingual`.
- User stated they physically tested the installed v2 candidate; no detailed trial counts, GPS accuracy values or per-feature observations were provided. Physical feature pass status remains **USER REPORTED, UNQUANTIFIED**, not independently verified.
- `:app:testDebugUnitTest :app:assembleRelease --offline`: PASS, 66 Android unit tests, 0 failures; release build PASS.
- Release APK package `org.accesspath.prototype`, versionCode 3, versionName `2.0.0`, label Vali Thunai. Signed with existing local release keystore; APK Signature Scheme v2/v3 verified. SHA-256 `5CD7BF64A2DFA9D44569EB39140B8CAC10E983C68C6A4B77A42CA2615E0009F5`.
- Exact signed APK installed on Vivo Android 16 via `adb install -r`: PASS. Settings preserved. Post-install feature retest NOT RUN.
- Known limits: GPS turns require a fresh precise fix and surveyed route data; complete Tamil/Hindi localization has not been demonstrated and some English strings remain; Gemini and outdoor-route keys are entered at runtime; currency recognition needs teammate Flask/Ollama service; newly published Studio packs are not downloaded by this APK.
