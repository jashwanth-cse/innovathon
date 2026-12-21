# AccessPath — test and benchmark protocol
All thresholds below are provisional engineering gates, not safety certification. Human approves changes. Report actual measurements and sample counts, not estimates. Test on a sighted operator in a controlled area; no blindfold, traffic, stairs or real emergency trials. Never use the prototype as sole navigation aid.

## Standard loop
1. Inspect `git status --short`, `java -version`, SDK environment, `adb devices -l`, free disk, Gradle wrapper. Ask before network downloads. If multiple devices, choose serial with human and use `adb -s SERIAL`; redact serial in reports. If unauthorized, ask user to unlock phone and accept USB debugging. Never change device settings without permission.
2. Implement pure logic and tests before live integration. Use fake providers and fixed fixtures. Build using repo wrapper (`./gradlew --offline :app:testDebugUnitTest :app:assembleDebug`, Windows `gradlew.bat`); if cache missing, stop and request dependency approval. Adapt tasks to actual repo. Run lint and instrumentation (`:app:connectedDebugAndroidTest`) when configured. Install using `adb -s SERIAL install -r <actual-apk-path>`; do not uninstall or clear data without permission. Launch actual package/activity via adb or user. Collect scoped Logcat and app metrics; do not dump unrelated private logs.
3. Ask human to perform the physical steps below. ADB cannot verify real camera content, audible quality or vibration alone. Record observations as human-confirmed, not automated. Airplane mode with Wi-Fi off; Bluetooth only for watch test. USB debugging remains connected. Do not change connectivity automatically.
4. Write evidence report and update status; request gate approval. No next module until approval for current gate. Independent owners may continue their separately approved work.

## Model benchmark (M01/M07/M08)
Record device model, Android version, runtime/model version, exact artifact hash/bytes, input resolution, threads/delegate, lighting, battery/thermal conditions, warmup count, sample count. Compare candidates under identical conditions. For vision: 20 warmup frames, >=100 measured inference frames, >=60 labeled object trials (10 each for five supported classes plus 10 negatives), include different angles/lighting and stationary clutter; count TP/FP/FN using agreed label and IoU >=0.5 when boxes are annotated. Report precision/recall, per-class results, false alerts, p50/p95 inference and camera-to-event latency, effective FPS, peak observed PSS via scoped `dumpsys meminfo`, model size, crashes, thermal degradation over 5 min. Separate inference latency from speech latency. For audio: measure command-to-intent and event-to-audio-start where observable; human confirms intelligibility. Keep test media local; use consented or synthetic fixtures. Do not claim general accuracy from this small sample.

Candidate selection: mandatory license/runtime/offline/label compatibility; provisional vision targets precision >=0.80, recall >=0.70 on controlled set, p95 inference <=350ms, >=3 processed FPS, no crash over 5 min. Prefer higher recall/precision and stable latency, then smaller storage/RAM; report tradeoffs and ask human to select. If no candidate meets gate, report FAIL and propose tuning or narrower scope; no automatic second download. Measure memory and battery/thermal trends, no unsupported battery-life claim.

## Module acceptance matrix
| ID | Automated checks | Human/device test and provisional pass gate |
|---|---|---|
| M00 | Build, unit smoke, fake event | APK launches, debug menu usable, inventory recorded; no unresolved toolchain blocker |
| M01 | Box transforms, filtering, fake detector, lifecycle | Benchmark above; 5 supported classes; target search 8/10 controlled trials; permission denial, background/resume and 5 min no crash |
| M02 | Queue priority, expiry, dedup, stop | English/Tamil essential phrases intelligible (10/10 scripted), vibration observed, urgent event interrupts normal speech, stop works, offline with no cloud fallback; TalkBack controls labeled |
| M03 | 20+ cases: stale, duplicate, confidence, missing depth, priority | 10 stationary obstacle presentations and 10 negatives; report alerts/misses; target >=8/10 appropriate alerts and <=2/10 false alerts; no false clear-path claims; event-to-alert p95 target <=1.5s where measured |
| M04 | >=12 graph cases: disconnected, invalid, blocked, unknown accessibility, tie, floor, facility, no route | Display known route and facility list; expected distances match fixtures; confirmed block reroutes or reports no route |
| M05 | Invalid payload, wrong venue/version/node | 10 valid QR scans, >=9 correct within 3s in controlled lighting; 5 invalid codes rejected; manual known-node fallback accessible |
| M06 | State transitions, wrong checkpoint, stale pose, block, arrival | 3 supervised sighted checkpoint routes; correct next-node guidance, pause on mismatch, arrival only confirmed; no unverified steering |
| M07 | Intent parser, unsupported locale, denied permission | 20 commands per supported language, >=85% correct intent, p95 <=3s after utterance end; offline; no cloud fallback; accessible buttons remain available |
| M08 | Missing/stale depth, alignment, invalid samples | Runtime capability check; measure tape-reference distances 0.5/1/2/3m, 5 readings each, varied surfaces; report median absolute error, p95 and invalid rate; provisional <=0.3m median error at 0.5–2m and >=80% valid; if fail omit distance; no safety claim |
| M09 | Core regressions, navigation and guidance integration | 3 complete offline demos, 10 min stable, TalkBack onboarding/home/stop/navigation, camera permission recovery, no misleading guidance; release build excludes debug harness |
| M10 | Step/heading math, drift and reset | 3 controlled 10m walks and turns with sighted operator; report distance/heading error, target median distance error <=20%; uncertainty triggers confirmation; advisory only |
| M11 | Notification generation, opt-out | 5 local notifications with Bluetooth on and Wi-Fi/data off; report delivery/vibration, target 5/5; no direct watch sensor claims |
| M12 | Schema, hash, corrupt ZIP, traversal, size limit | Import valid pack, reject corrupt pack, navigate offline, retain prior valid pack after failed update; cloud optional |

## Integrated demo script
User unlocks phone, opens app with TalkBack, selects English/Tamil, enters Explore, points camera at supported chair, hears caution; Find Bottle filters detections; selects known entrance or scans checkpoint; selects restroom; sees route/facilities and hears guidance; confirms simulated or real controlled route block (label simulation), reroutes if alternative exists; confirms arrival; stop. Repeat in airplane mode. Test unsupported depth/voice, no venue, invalid QR, denied permissions, no route and background/resume. No unsafe walking directions.

## Evidence report template
- Module / owner / commit / date / gate status:
- Objective and implementation decisions:
- Device/OS, model/version/hash/license, conditions:
- Commands and exit codes; APK path/hash:
- Automated tests passed/failed/not run:
- Physical test steps and human observations:
- Metrics table (sample count, p50/p95, accuracy, memory, artifact size as relevant):
- Evidence paths (redacted logs, screenshots with consent):
- Failures, limitations, safety/privacy checks:
- Changed files, integration contract changes:
- Next action / exact approval question:
