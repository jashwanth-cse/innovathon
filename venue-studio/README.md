# Vali Thunai

## Make a venue map

1. Search for your venue in the map search box and select the result.
2. Choose **Draw walking path**, **Add a place**, or **Draw building** in the right panel. Draw directly on the same Google map. Click to add points on the visible Google map, then choose **Finish drawing** for a path or building. For a place, click once.
3. Name the new item and choose its type, then press **Done**.
4. Choose **Preview & publish**. The status reads **Not published yet** until a publish succeeds. Sign in with Google, review the map, and press **Publish venue**. After a successful Firestore write it reads **Published** with a version number. You can also save a draft before publishing.

Accessibility information is owner reported and unverified. Do not use the map as a sole navigation aid.

Standalone map editor for owner-reported venue accessibility data. The Android app remains unchanged. Published packs are suggestions for review, not proof of a safe or accessible route.

## Local setup

1. In Firebase project `vali-thunai`, enable Google Auth and create Firestore. Add your local and Hosting domains to Auth authorized domains.
2. Register a Firebase web app and put its web configuration in `.env` or `.env.local` in this directory. Fill in `VITE_FIREBASE_API_KEY` and `VITE_FIREBASE_APP_ID`. Firebase web config is public metadata, not a service-account secret. Never place service-account credentials here.
3. In the same environment file, add `VITE_GOOGLE_MAPS_API_KEY` for Maps JavaScript API and Places API (New). Add `VITE_GOOGLE_MAP_ID` for vector map tilt. Restrict a production browser key to your development and Hosting domains and enable the required APIs in Google Cloud. A Google Maps Demo Key may be used for limited prototyping without billing; a standard production key requires billing and may incur charges. Rebuild after changing environment variables.
4. Run `pnpm install --ignore-scripts`, then `node node_modules/vite/bin/vite.js --host 127.0.0.1`. Run `node node_modules/vitest/vitest.mjs run` and `node node_modules/typescript/bin/tsc -b; node node_modules/vite/bin/vite.js build` before deployment. This pnpm version blocks the usual scripts until dependency build scripts are reviewed.

The map and place search use Google's Maps JavaScript API and Places Autocomplete. Selecting a prediction moves the map to that place. Drawing uses this same Google map. A 3D tilt requires a vector Map ID and coverage; satellite imagery remains top-down where Google does not provide 3D. The portal does not use camera or audio. The **Current location** control asks for browser permission and moves the Google map to your position; Google receives the viewed map area as part of its map service.

## Firebase CLI deployment

```powershell
cd venue-viewer
pnpm install --ignore-scripts
node node_modules/vitest/vitest.mjs run
node node_modules/typescript/bin/tsc -b
node node_modules/vite/bin/vite.js build
firebase login
firebase use vali-thunai
firebase deploy --only firestore:rules,firestore:indexes --project vali-thunai
firebase deploy --only hosting --project vali-thunai
```

Install Firebase CLI separately if absent, with human approval for the toolchain download. Deployment and Firebase provisioning have not been run.

## Pack contract

The `packs` collection stores immutable published documents with `status`, `geoCell`, `center`, `version`, `venueId`, and `pack`. The pack uses the existing Android `CampusPackReader` schema version 1, metre coordinates, nodes, edges, floors, and `floor_svg`. An Android client can query `packs` for `status == published` and neighboring `geoCell` values, then let the user confirm before downloading. The Android app does not currently implement this Firestore query or download flow. Published data is owner reported and unverified. Geo cell proximity only suggests a venue; it cannot establish indoor position.

`public/srit-map.kml` is the repository's SRIT fixture. Select **Load SRIT sample** to import it. Imported paths default to `accessible: false`; a venue owner must inspect connectivity and attributes before publishing. The editor exports GeoJSON, KML, and `.accesspack` JSON.

## Known limits

Path endpoint checks do not split geometric crossings into graph junctions. Google Maps features are selectable in viewing modes; geometry editing uses the Edit tab. Vertex editing and intersection snapping require further work. Firebase emulator rules tests, live sign-in, Firestore save/publish, browser interaction, Hosting deployment, and Android download remain untested.
