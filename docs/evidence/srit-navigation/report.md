# SRIT campus GPS navigation — 2026-12-22

## Scope and source

The user supplied `Map.kml` and approved MapLibre 11.13.1, free visible-area tiles, and a firsthand-confirmed 3.9 m connection between the Hostel–CSE and CSE–Stage path endpoints. The KML is stored at `data/srit/Map.kml`, SHA-256 `CEADF827AA7091062706D7BC305D53A4801C2C0CEFCB75D7514063C5584223D4`. The reproducible converter `tools/build_srit_pack.py` created `app/src/main/assets/srit.accesspack` and `srit-campus.geojson`.

The source has 8 placemarks, 7 paths, and 365.1 m of original path geometry. The converted graph has 17 nodes and 16 edges including the user-verified 3.9 m connector; all nodes are connected. POI markers lie 0.3–8.8 m from the mapped path approach points. The KML does **not** identify surveyed entrances, building footprints, stairs, slopes or accessible alternatives. Every POI therefore has `entrance_verified=false`, and every graph edge has `accessible=false`. Routing ends at a path approach point; no line is drawn from that point to an assumed doorway. The graph has no alternative paths, so an accessibility-weighted alternative cannot be offered.

## Implementation

`SritNavigationActivity` uses MapLibre OpenGL with a 55° tracking camera, OpenFreeMap Positron tiles, local KML GeoJSON overlays, a cyan route and map-position arrow. It uses the existing Fused Location dependency, local `CampusGraph` Dijkstra route engine and voice/TTS controls. Movement is based only on accepted GPS fixes. Fixes older than 5 s or worse than 12 m accuracy are rejected for routing. Route progress comes from projecting valid positions onto route segments. Turn speech needs a fix within 8 m accuracy and a mapped turn within about 20 m. Arrival needs two accepted fixes within 5 m of the approach point and at most 6 m reported accuracy. Poor or stale GPS pauses guidance and asks the user to stop and assess. Rerouting is limited to mapped paths. The old fictional campus activity remains separate; Home's Campus map opens SRIT.

The tile provider receives the visible map area, as approved; the app does not send GPS fixes or route decisions to it. The app displays OpenFreeMap and OpenStreetMap attribution. Where OpenMapTiles building features have an actual `render_height`, the renderer may extrude them; the KML supplies no building heights. Gemini vision and object finding code is unchanged.

## Checks

- Pack converter: 8 POIs, 7 KML paths, 365.1 m source paths, 3.9 m user-confirmed connector, 17 nodes, 16 edges; PASS.
- `python -m unittest tools/test_srit_pack.py -v`: 4 tests, 0 failures; PASS, including connected mapped routes to Canteen and Washroom approach points.
- MapLibre dependency: `org.maplibre.gl:android-sdk:11.13.1`, Maven Central AAR 18,320,607 bytes, BSD-2-Clause. SHA-256 `879B38462882C75EDA3855B9874188FF882942BF54229385AF588F6AC4E2283D`; published Maven SHA-1 matched. Transitive libraries resolved after user approval; no model or tile dataset downloaded.
- First Android build: 54 tests, 1 failure because a legacy voice test expected the old fictional-map command. Updated the command expectation for the new SRIT map.
- Second Android build: `gradlew.bat --offline --no-daemon :app:testDebugUnitTest :app:assembleDebug`, 55 tests, 0 failures; PASS.
- The generated debug BuildConfig temporarily lost the previously bundled Gemini and ORS keys when Gradle ran without Windows user environment values. Added an ignored `demo-api-keys.properties` local input; both generated fields match the user environment values without printing secrets. Release keys remain blank.
- ADB install and launch on Vivo Android 16: **PASS**. The first `phone-map-initial.png` screenshot showed a genuine tilted tile map and 3D building but poor framing. `phone-canteen-no-fix.png` showed the correctly paused route state with no GPS fix. Later `phone-washroom-no-fix.png` showed KML path geometry and a destination pin. Place names were not visible, so the latest source switches to local bitmap labels; its visual result is still **NOT RUN** after the phone disconnected again.
- GPS movement, voice turns, reroute and arrival: **NOT RUN** outdoors. The user reported that the app repeatedly showed insufficient GPS accuracy. The phone remained indoors for the screenshots, and no accuracy-only device log has yet been collected.

## Location recovery correction

Source review found a definite logic error: `OutdoorFixFilter` rejected fresh stationary fixes as insufficient motion, while the stale-position timer watched only the last movement-accepted fix. Standing still could therefore lead to a false stale warning even with fresh accurate samples. A single lower-quality fix also immediately cleared the route state. The correction tracks the last fresh precise fix separately from marker movement, tolerates an isolated lower-quality fix until the precise fix becomes stale, and logs provider, fix age, reported accuracy and GNSS satellite counts without coordinates in debug Logcat. It requests fine and coarse permissions together, checks device and network-location settings through Google Play services, and can show Android's consent-based resolution dialog. It requests fresh Fused high-accuracy updates while navigation is active. The 12 m route and 8 m turn thresholds are unchanged; a wider cell or Wi-Fi fix cannot be treated as a corridor-level position. Compass/rotation vector continues to orient the map but does not manufacture coordinates.

The final offline `:app:testDebugUnitTest :app:assembleDebug` build passed with **56 tests, 0 failures**, after one unit test build raced a source edit and was rerun. Final APK SHA-256: `06DB4930F6C7BD3B680FC2225DFE44F856B0D9255F2985340316D1910BE4A9EF`. This APK has **NOT** been installed; ADB listed no device. The user chose to perform the outdoor stationary check later. Actual Vivo fix ages/accuracies, final bitmap place-label rendering, outdoor movement, turn speech, rerouting and arrival remain **NOT RUN**. The earlier phone screenshots are evidence only for the preceding APK, whose location warning was user-observed.

## Physical test gate

After install, inspect Home and the full-screen SRIT map while stationary. Outdoors in an open, level area with a sighted helper, enable precise location, select Canteen and then Washroom by voice, and move only if a usable fix is shown. Check pointer motion, turn timing, remaining distance, Stop, Pause/Resume and arrival at the mapped path approach point. Do not use this prototype as a substitute for a cane, guide dog or sighted assistance. No real-walk result is claimed until recorded from the phone and user observation.
