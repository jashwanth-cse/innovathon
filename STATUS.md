# AccessPath — shared development status
Adaptive camera quality slice: diagnosed source-level AI image downscaling (default analysis preference, then 480px JPEG quality 60); requested 720p analysis, bounded quality-88/85 uploads, capability-gated AE/AF/AWB/Low Light Boost, histogram quality and gradual EV control, motion/uncertainty warnings, technical reconnecting text removed. Final APK built offline (28 Android tests, 3 proxy tests) and installed. User confirmed final Explore preview and descriptions work in normal indoor light. Native-camera comparison, varied-light tests and post-change latency NOT RUN. See `docs/evidence/adaptive-vision/report.md`.

Outdoor route integration: local key-holding ORS adapter and consent-gated mapped facility/route UI built offline; 25 Android unit tests plus 3 Python proxy tests PASS. Public-coordinate API checks returned a route and 9 mapped POIs. Final APK installed and launched on connected Android 16 Vivo; USB proxy tunnel active. Phone route test NOT RUN because no usable GPS fix has been observed. No live verified turn guidance. See `docs/evidence/outdoor-route/report.md`.

Local GPS capability: “Where am I?” requests precise permission and reports fix accuracy/freshness without sending coordinates off device. Build 23 tests PASS. Initial phone check safely reported no fix indoors; network-provider fallback built and installed. Human retest still reported no fix or low accuracy, so real GPS guidance is NOT RUN. ORS key still absent; no real outdoor routing. See `docs/evidence/location/report.md`.
Navigation/cyan checkpoint: deterministic sample-venue session with pause/resume/confirmed node/blocked-edge reroute and centralized cyan UI built and installed; 20 tests PASS; cyan home screenshot PASS; human confirmed sample restroom, entrance, pause, resume, stop voice commands. Real outdoor routing BLOCKED by absent ORS key. No verified position or turn guidance. See `docs/evidence/navigation-cyan/report.md`.
Consumer correction build: installed after inspecting actual home/camera/route screenshots. Home is voice-centred, camera AI auto-starts after saved consent, technical controls removed, sample map moved ahead of destination controls, speech is cancelled on camera transition, cloud errors retry. Build 14 tests PASS. Installed home screenshot PASS after unlock; user reported voice Find and camera work on new build. Camera screenshot NOT RUN because screen had returned home by ADB check. See `docs/evidence/consumer-correction/report.md`.
Consumer camera correction: user reported generic venue/mobility advice during bottle finding and a diagnostic-heavy camera screen. A separate vision prompt, target-specific response wording, full-screen consumer preview, compact controls, and simplified home were implemented. Build 14 tests PASS; human confirmed full-screen view and bottle appearance/disappearance updates. Final home APK installed and launched; optional screenshot blocked by later USB disconnect. See `docs/evidence/cloud-vision/report.md`.
Cloud vision sprint: sampled JPEG frames through local proxy to Gemini multimodal are built and installed. Human confirmed changing on-screen observations and speech when changing objects; exact labels and latency not measured. Targeted bottle check pending. See `docs/evidence/cloud-vision/report.md`. Outdoor routing, nearby real facilities, QR, and unified navigation remain unimplemented; no completion claim.
Final brief update (2026-12-21): dark/lime voice-first integration is in progress on `feat/review-mvp`. The final product definition is not met; outdoor navigation, nearby real facilities, cloud camera understanding, QR checkpoints and full voice scenarios remain NOT RUN or unimplemented. See `docs/evidence/voice-ui/report.md`.
Review-phase priority changed by user on 2026-12-21: build a cohesive consumer-facing MVP, with cloud AI if a free-tier key and safe proxy are available. Earlier module sequencing and offline-first MVP rules are superseded by that user request; safety and honest evidence rules remain. Existing M00/M01 results are preserved. Review app implementation is on `feat/review-mvp`.
M00 audit performed 2026-12-21. The repository contains planning files only and has no commits or Android project. Local JDK 21, Android SDK platforms 34–37, build tools, Gradle distributions and Android dependency cache were found. ADB lists no device. No build or device test has run. Integration lead coordinates edits.

| Module | Owner | State | Evidence / blocker |
|---|---|---|---|
| M00 | Integration lead (provisional) | APPROVED | Debug APK built, 1 unit test passed, installed and launched on Android 16 phone. User confirmed screen, controls, fake event and TalkBack checks work. Lint incomplete. See docs/evidence/M00/report.md. |
| M01 | Integration lead (provisional) | FAIL — 0.4 RETEST PENDING | Label-only ADB trials at 0.6: person 10/10, chair 9/10, bottle 6/10, backpack 0/10 (confirmed upright retest), cup NOT RUN, valid blank-wall false positives 0/10. User approved a debug-only 0.4 experiment, which built and passed unit tests but has not been physically retested. Five-class gate incomplete. See docs/evidence/M01/report.md. |
| Review shell | Integration lead | BUILD/INSTALL PASS; PARTIAL DEVICE PASS | Consumer Compose shell, live vision entry points, simulated venue facilities/route/reroute, TTS and preferences. Nine unit tests pass. APK installed and launched on Android 16. Human confirmed speech, Stop, route/map readability and camera preview. TalkBack and live reroute NOT RUN. See docs/evidence/review-mvp/report.md. |
| Text AI demo | Integration lead | PHONE UI PASS (USER-OBSERVED) | User confirmed free tier/billing disabled and approved text-only call. `gemini-3.5-flash-lite` returned a nonempty response through local proxy, and user saw text answer on phone. Debug APK installed with ADB reverse. No camera/audio/location uploaded; key remains outside Git and APK. |
| Voice/UI slice | Integration lead | BUILD/INSTALL PASS; 2 VOICE COMMANDS PASS (USER-OBSERVED) | Dark/lime screen rendered on Android 16; 14 unit tests pass. User-initiated Android speech recognition routes supported commands to camera, sample venue, settings and stop. Human confirmed spoken restroom command opened and narrated the simulated route; explore opened and started camera. Other commands NOT RUN. No background listening. |
| M02 | C (proposed) | NOT STARTED | Verify offline voices |
| M03 | A/D (confirm) | NOT STARTED | M01/M02 |
| M04 | B (proposed) | NOT STARTED | Need surveyed venue fixture |
| M05 | B (proposed) | NOT STARTED | Bundled scanner approval |
| M06 | B/D (confirm) | NOT STARTED | M04/M05 |
| M07 | C (proposed) | NOT STARTED | Offline STT capability |
| M08 | A (proposed) | NOT STARTED | Depth capability test |
| M09 | D (proposed) | NOT STARTED | Approved core modules |
| M10 | B (proposed) | NOT STARTED | Sensor inventory |
| M11 | C (proposed) | NOT STARTED | Exact watch model |
| M12–13 | Unassigned | DEFERRED | Future scope |

## Decisions / approvals
On 2026-12-21 the user approved M00 dependency resolution after the missing Compose artifacts were reported. No AI model, SDK, dataset, language pack, cloud provisioning, push or merge has been approved. See docs/evidence/M00/report.md.
On 2026-12-21 the user confirmed all requested M00 physical checks work and said to proceed. This approves the M00 gate and authorizes beginning M01 planning, but does not approve a detector model download.
The user requested periodic commits after each completed module/feature. M00 was committed on `feat/M00` as `56790fb`. No push or merge has occurred.
The user then approved M01 EfficientDet-Lite0 int8 and pinned CameraX/MediaPipe dependencies, authorized local main integration and GitHub push. `main` was advanced locally to the M00 baseline and `feat/M01` was created. No push yet; M01 gate remains open.
The M00 baseline was pushed to GitHub `main`; M01 checkpoint commit `487438e` was pushed to `feat/M01` without merging. M01 gate remains open.

## Handoff
Each agent records branch, commit, changed files, contract changes, build/test status, evidence, blockers and next action. Do not overwrite another agent's entry. Coordinate merge through integration lead.
