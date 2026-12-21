# Campus Accessibility Pack checkpoint — 2026-12-21

## Scope and decisions

Implemented one fictional, offline campus pack and two readers: an Android Compose map and a standalone laptop HTML viewer. The pack has 13 graph nodes, 18 geometric edges, two destination facilities, stairs and a narrow passage, and schema placeholders for floors and QR checkpoints. Dijkstra computes both profiles from the snapped pin; accessibility-first excludes hard mapped hazards and shortest minimizes sample graph distance. Mapped obstacles are sample data, not surveyed facts. The Android screen now uses a full-screen cyan map with floating guidance and a compact route panel. The user chose to keep this an explicitly labelled demo after being told GPS cannot position a user on the fictional indoor graph.

No SDK, model, dependency, or external asset was downloaded. No API call is needed for route calculation. Android voice input uses the system speech service on user action; its offline availability has not been verified.

## Evidence

| Check | Result |
|---|---|
| `python -m unittest discover -s tools -p 'test_*.py' -q` | PASS, 7 tests, exit 0 |
| `node venue-viewer/test.js` | PASS, exit 0; library 49.22 m accessibility-first / 42.04 m shortest with narrow passage; restroom 48.00 m / 42.32 m with stairs |
| `./gradlew.bat --offline :app:testDebugUnitTest :app:assembleDebug` | PASS, 44 Android unit tests, exit 0; no network resolution |
| ADB install/launch | PASS on connected Vivo T3 5G, Android 16 (identifier omitted), exit 0 |
| Android sample map and route UI | PASS by ADB tap and screenshot: restroom 48 m / 42 m rounded, shortest warns of mapped stairs and requires confirmation |
| Simulated shortest restroom route | PASS: phone UI displayed `Simulated arrival at Restroom.` after stationary playback on the earlier build; final wording is `Demo arrival at Restroom.` and remains unit-tested |
| Simulated corridor blockage | PASS: phone UI reported recalculation and drew a different 48 m accessibility-first path after excluding a mapped segment |
| Voice commands | PASS by user observation: library destination, shortest profile, mapped-warning confirmation, start simulation, and stop |
| Manual pin on phone | PASS by ADB tap: status reported pin placed on a demo corridor; graph snapping has unit coverage. Zoom/pan gestures NOT RUN. |
| Laptop viewer visual rendering | PASS by local Chromium screenshot; library and restroom routing passed browser smoke test |
| Real walking/GPS indoor positioning | NOT IMPLEMENTED. The venue is fictional and lacks geographic anchors. Prior indoor GPS test had no usable fix. No real turn guidance is claimed. |

Screenshots: [full-screen phone map](phone-map-final.png), [restroom accessible route](phone-restroom-accessible.png), [shortest route warning](phone-restroom-shortest.png), [rerouted map](phone-reroute-fresh.png), [laptop viewer](laptop-viewer.png), [laptop library route](laptop-library.png). The older route screenshots precede the compact full-screen visual adjustment; routing behavior was unchanged.

Pack: `app/src/main/assets/campus.accesspack`, 10,535 bytes, SHA-256 `B3F9A6D0DDEF7A743C7A8191C35079EB4EBF735D85A86354E6EC35B139CC6F0D`.

APK: `app/build/outputs/apk/debug/app-debug.apk`, SHA-256 `D66227A4BF488450277EE26D85CF0859D2A0343FE35EA8EE2783AEAE97D76943`. The APK is a local debug build and is not committed.

## Manual demo

On the phone, open **Campus map**, choose Library or Restroom, then tap **Route options** to compare profiles. Shortest route warnings require confirmation. **Simulate** advances the fictional marker; **Reroute** blocks a sample corridor. The same pack opens on the laptop as described in `venue-viewer/README.md`. Stay stationary; this is a route preview, not live indoor guidance.

## Remaining blockers

Actual venue data, geographic control points and validated indoor positioning are needed for real walking navigation. Phone GPS cannot map a person onto the fictional indoor corridors. QR checkpoint scanning is a schema extension only. The speech recognizer may need a network speech service. Pin placement was ADB tested; zoom/pan gestures and offline speech have not been physically verified.
