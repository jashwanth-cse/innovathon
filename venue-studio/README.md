# AccessPath Studio

Standalone map editor for owner-reported venue accessibility data. The Android app remains unchanged. Published packs are suggestions for review, not proof of a safe or accessible route.

## Local setup

1. In Firebase project `vali-thunai`, enable Google Auth and create Firestore. Add your local and Hosting domains to Auth authorized domains.
2. Register a Firebase web app and copy `.env.example` to `.env.local`. Fill in `VITE_FIREBASE_API_KEY` and `VITE_FIREBASE_APP_ID`. Firebase web config is public metadata, not a service-account secret. Never place service-account credentials in this directory.
3. Run `pnpm install`, then `pnpm dev`. Run `pnpm test` and `pnpm build` before deployment.

The default map style uses public MapLibre demonstration tiles and location search uses OpenStreetMap Nominatim. These require network access and are unsuitable for guaranteed availability or heavy use. Replace `VITE_MAP_STYLE_URL` with a permitted production style before launch. Search sends the typed place query to Nominatim; the portal does not upload camera, audio, or device location.

## Firebase CLI deployment

```powershell
cd venue-studio
pnpm install
pnpm test
pnpm build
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

Path endpoint checks do not split geometric crossings into graph junctions. Geometry editing currently supports new drawings and feature metadata; vertex editing and intersection snapping require further work. Firebase emulator rules tests, live sign-in, Firestore save/publish, browser interaction, Hosting deployment, and Android download remain untested.
