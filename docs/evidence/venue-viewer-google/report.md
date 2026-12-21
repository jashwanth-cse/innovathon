# Vali Thunai venue viewer checkpoint

Module ID: VS02. Objective: use Google Maps and Places in the user's active `venue-viewer` directory, retain editor and Firebase publishing.

Decision: preserved the old offline campus viewer in `venue-viewer/legacy-campus-demo`. The active Vite portal now lives at `venue-viewer/`; its existing `.env` remains local and ignored. The feature branch worktree is the source for the portal files. Google Maps and Places use a browser API key; tilted 3D requires a vector Map ID. The Google key and Map ID were not available at test time. No API request, Firebase deployment, or paid cloud action was run by the agent.

Changed files: `venue-viewer/**` except the user's existing `.env`, this report. The existing Android app was not changed.

Commands and exits: `pnpm install --offline --ignore-scripts` 1 (missing cached lightningcss tarball); `pnpm install --ignore-scripts` 0; TypeScript compiler 0; Vitest 0 (4/4 tests); Vite build 0. Browser interaction and live Google Maps/Places/Firebase tests NOT RUN. Device/OS: N/A. Model/version/hash: N/A.

Metrics: production JS 1,938.85 kB / gzip 512.78 kB; CSS 80.81 kB / gzip 13.09 kB. No network latency or rendering measurements.

Limitations: live satellite/Places and 3D BLOCKED until `VITE_GOOGLE_MAPS_API_KEY` and optional `VITE_GOOGLE_MAP_ID` are added to `venue-viewer/.env` and the site rebuilt. Google Auth provider/domain state is unverified. The Google viewing map shows published editor features; drawing remains on the Edit map. Google deprecated legacy 45-degree satellite imagery, so 3D requires vector map availability. No safe navigation claim.

Manual check: add restricted Maps browser key, enable Maps JavaScript and Places API (New), add vector Map ID if available, rebuild and preview. Search a place and select a prediction; verify map pans. Switch Map/Satellite/3D/Edit. Sign in with Google, verify account photo and persistence after refresh, save draft, sign out, verify publishing disabled, sign back in and publish a connected graph. Keep tests stationary or sighted supervised.

Next action: user supplies Google Maps key in the active directory and confirms Maps/Places services are enabled; then run browser end-to-end and Firebase rules tests.

UX update (2026-12-22): primary flow is search → choose Draw walking path/Add a place/Draw building → label → Preview & publish. Advanced import/export moved under More options. Normal path endpoints no longer block publishing; separate path networks still do. Draft save preserves an existing published version field. Google Maps key variable is now present in active `.env` (value not inspected or recorded); Map ID variable is absent. TypeScript PASS, 5/5 domain tests PASS, Vite build PASS. Live Google Maps, drawing interaction, Firebase save, and publish NOT RUN. Manual check: rebuild, choose Add a place, click map, label it, finish; draw a path with double-click to finish; preview and publish while signed in. No real accessibility verification implied.

Rendering/publishing correction (2026-12-22): removed the hidden MapLibre drawing surface. Paths, places, and buildings are now drawn on the visible Google map. **Finish drawing** is available after enough points. Current location asks for browser permission, centers the map, and shows a blue marker. Preview shows **Not published yet** before successful Firestore publication, and **Published** with the version number after a successful write or when an existing venue with latestVersion is opened. The owner-reported accessibility notice is independent of publish status. Signed-out sessions clear owner draft state. TypeScript PASS, 5/5 tests PASS, Vite production build PASS (JS 712.22 kB, gzip 188.67 kB). Hosting/index JSON parsed locally. Firebase CLI 15.33.0 is installed, but its version check showed a local update-config error; deployment NOT RUN. Live map rendering, location permission, Auth, Firestore save/publish, Firestore rules emulator, and Hosting remain NOT RUN. No physical device used. Next action: browser verification of real Maps/Auth/publish with approved API use, then deploy after reviewing Firebase project settings.
