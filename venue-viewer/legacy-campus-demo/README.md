# Campus pack demo viewer

The fictional campus pack is [`app/src/main/assets/campus.accesspack`](../app/src/main/assets/campus.accesspack). It is a versioned JSON container with a floor-plan SVG, graph, facility metadata, mapped sample hazards, and checkpoint identifiers. The Android app and this viewer read that same file. Both calculate routes locally.

Open [`index.html`](index.html) in a browser and select the `.accesspack` file when prompted. Alternatively, from the repository root run `python -m http.server 8766 --bind 127.0.0.1` and open `http://127.0.0.1:8766/venue-viewer/`; the viewer will load the bundled pack automatically. No network service is needed.

Click a corridor to set the demo starting pin, choose Library or Restroom, compare the accessibility-first and shortest routes, confirm any mapped warning before simulating the shortest route, and use Reroute to model a corridor closure. Scroll to zoom and drag to pan. The map and positioning are fictional; they cannot guide real walking.
