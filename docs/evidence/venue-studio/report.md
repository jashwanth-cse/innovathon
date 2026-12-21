# Venue Studio checkpoint

Module ID: VS01. Objective: isolated venue editor and Android schema 1 pack export.

Decision: feature branch worktree preserves dirty Android checkout. Project ID is `vali-thunai`. No cloud deployment or model download. Public map tiles and search require browser network access. Accessibility fields are owner reported and unverified.

Changed files: `venue-studio/**`, this report, `STATUS.md`.

Commands and exit codes: `pnpm install` 1 (pnpm blocked dependency build scripts after packages installed); direct TypeScript compiler 0; Vitest 0 (4/4 tests); direct Vite build 0. Browser/device tests NOT RUN. Firebase rules emulator tests NOT RUN. No physical device used. Model/version/hash: N/A.

Measured metrics: production bundle JS 1,934.73 kB / gzip 511.43 kB; CSS 78.61 kB / gzip 12.59 kB, under local build conditions. No interaction or network latency measured.

Limitations: Firebase web app config unavailable; Auth/Firestore runtime tests BLOCKED. No live Firestore save, publish, or public query test. Browser drawing, import UI, 3D preview NOT RUN. Android proximity discovery/download not integrated. Geometry vertex editing and intersection snapping incomplete. Connectivity check only compares endpoints. Firestore rules not emulator validated. `pnpm` command scripts may require approving ignored dependency build scripts; direct local compiler, test runner, and bundler succeeded.

Manual test: configure `.env.local`, run the app, load SRIT sample, draw a line/marker/polygon, edit attributes, export `.accesspack`, inspect `schema_version`, save a draft, publish a connected graph, inspect Firestore visibility with separate owner/public accounts, and test 3D preview. Use sighted stationary review; do not navigate from this data.

Next action: obtain Firebase web app ID/API key and cloud provisioning authorization, then validate rules with Firebase emulator and execute browser end-to-end tests before deployment. This checkpoint does not pass the full feature gate.

Brand update (2026-12-22): portal title, visible brand and package name changed to Vali Thunai. The brand uses a local Papyrus/Copperplate/fantasy font stack, with no external font download. TypeScript PASS, 4/4 tests PASS, Vite build PASS. Android app name unchanged. Browser visual check NOT RUN.

Google Maps update (2026-12-22): Google Maps normal/satellite view, Places Autocomplete, optional Map ID tilted view, Firebase session/account photo controls, and explicit Edit mode added. A copy is in the user's active `D:\Desktop\Hackathons\innovathon\venue-viewer`; its old offline viewer was preserved in `legacy-campus-demo`. The active directory's `.env` contains Firebase variable names but no Maps key. TypeScript PASS, 4/4 tests PASS, production build PASS from active directory. Live browser Maps/Places/Auth tests NOT RUN. See `docs/evidence/venue-viewer-google/report.md` in the active checkout.

UX update (2026-12-22): simplified the active portal to search → draw path/place/building → label → preview/publish. Fixed a connectivity check that rejected ordinary terminal path endpoints, and preserved published version metadata on draft save. TypeScript PASS, 5/5 domain tests PASS, Vite build PASS in active `venue-viewer`. The active `.env` now has a Google Maps key variable; its value was not inspected. Live Maps/Firebase/browser interaction NOT RUN, and no vector Map ID is present.

Rendering/publishing correction (2026-12-22): drawing now happens directly on visible Google Maps; hidden MapLibre surface removed. Current-location button requests browser location and shows a marker. Preview explicitly distinguishes Not published yet from Published after successful Firestore write and displays the version. Signed-out sessions clear owner draft state. TypeScript PASS, 5/5 tests PASS, production build PASS in active `venue-viewer` (JS 712.22 kB / gzip 188.67 kB). Live browser Maps/location/Auth/Firestore and Hosting NOT RUN. Firebase CLI 15.33.0 installed but reported local update-config error on version check; deployment NOT RUN.
