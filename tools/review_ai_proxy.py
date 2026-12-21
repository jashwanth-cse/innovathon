"""Local key-holding proxy for consented AI and outdoor route requests."""

import json
import os
import base64
import math
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen


KEY = os.environ.get("ACCESSPATH_GEMINI_API_KEY", "")
ORS_KEY = os.environ.get("ACCESSPATH_ORS_API_KEY", "")
MODEL = "gemini-3.5-flash-lite"
ENDPOINT = f"https://generativelanguage.googleapis.com/v1beta/models/{MODEL}:generateContent"
ORS_POI = "https://api.heigit.org/openpoiservice/v0/pois"
ORS_DIRECTIONS = "https://api.heigit.org/openrouteservice/v2/directions/foot-walking/geojson"


def coordinate(value):
    """Validate WGS84 [longitude, latitude] without retaining the input."""
    if not isinstance(value, list) or len(value) != 2 or any(isinstance(n, bool) or not isinstance(n, (int, float)) for n in value):
        raise ValueError("Invalid coordinate")
    lon, lat = value
    if not math.isfinite(lon) or not math.isfinite(lat) or abs(lon) > 180 or abs(lat) > 90:
        raise ValueError("Invalid coordinate")
    return [lon, lat]


def ors_post(url, payload):
    request = Request(url, data=json.dumps(payload).encode(), headers={
        "Content-Type": "application/json", "Authorization": ORS_KEY,
    })
    with urlopen(request, timeout=18) as response:
        return json.load(response)


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *_args):
        pass  # Never log a prompt, key, or client address.

    def do_POST(self):
        if self.path in ("/outdoor/discover", "/outdoor/route"):
            return self.outdoor()
        if self.path not in ("/ask", "/vision") or not KEY:
            return self.reply(503, {"error": "Local AI proxy is unavailable."})
        try:
            length = int(self.headers.get("Content-Length", "0"))
            if length < 1 or length > (1250000 if self.path == "/vision" else 2048):
                return self.reply(400, {"error": "Question is too long."})
            incoming = json.loads(self.rfile.read(length))
            if self.path == "/vision":
                image = incoming.get("image", "")
                target = incoming.get("target", "All")
                if target not in ("All", "person", "chair", "bottle", "backpack", "cup") or len(image) > 1200000:
                    return self.reply(400, {"error": "Invalid image request."})
                try:
                    raw = base64.b64decode(image, validate=True)
                except ValueError:
                    return self.reply(400, {"error": "Invalid image encoding."})
                if not raw.startswith(b"\xff\xd8") or len(raw) > 900000:
                    return self.reply(400, {"error": "Expected a small JPEG frame."})
                prompt = ("Analyze ONLY this camera frame. Return JSON with keys visible (boolean), object, position, hazard, uncertain, speech. "
                          "Position is left/center/right/unknown. Hazard is potential/none/unknown. "
                          "For a named target, visible means that target appears in THIS frame; do not describe other objects. "
                          "For All, describe one prominent visible object or say that the view is unclear. "
                          "Speech must be one short camera-specific sentence. Never mention venues, mobility aids, app policy, path safety or distances. "
                          f"Target: {target}.")
                parts = [{"text": prompt}, {"inline_data": {"mime_type": "image/jpeg", "data": image}}]
            else:
                prompt = incoming.get("prompt", "").strip()
                if not 1 <= len(prompt) <= 500:
                    return self.reply(400, {"error": "Enter a short question."})
                parts = [{"text": prompt}]
            payload = {
                "systemInstruction": {"parts": [{"text": ("Describe only visible content in the supplied image. Return concise JSON; no generic advice or navigation instructions." if self.path == "/vision" else "You are AccessPath's optional general information assistant. Keep answers concise. Never claim a path is clear, accessible, or safe; never give live navigation instructions.")}]},
                "contents": [{"role": "user", "parts": parts}],
                "generationConfig": {"maxOutputTokens": 160, "temperature": 0.2, **({"responseMimeType": "application/json"} if self.path == "/vision" else {})},
            }
            request = Request(ENDPOINT, data=json.dumps(payload).encode(), headers={
                "Content-Type": "application/json", "x-goog-api-key": KEY,
            })
            with urlopen(request, timeout=18) as response:
                result = json.load(response)
            parts = result.get("candidates", [{}])[0].get("content", {}).get("parts", [])
            answer = " ".join(part.get("text", "") for part in parts).strip()
            if self.path == "/vision":
                observation = json.loads(answer)
                if target != "All":
                    visible = observation.get("visible") is True
                    position = str(observation.get("position", "unknown")).lower()
                    if position not in ("left", "center", "right"):
                        position = "unknown"
                    spoken = (f"Possible {target} visible" + (f" on the {position}" if position != "unknown" else "") + ".") if visible else f"{target.capitalize()} not visible in this camera frame."
                else:
                    spoken = str(observation.get("speech", "View unclear."))[:140]
                self.reply(200, {"object": str(observation.get("object", "unknown"))[:60],
                                 "position": str(observation.get("position", "unknown"))[:12],
                                 "hazard": str(observation.get("hazard", "unknown"))[:12],
                                 "uncertain": bool(observation.get("uncertain", True)),
                                 "speech": spoken})
            else:
                self.reply(200, {"answer": answer or "AI returned no text."})
        except (HTTPError, URLError, ValueError, KeyError, IndexError):
            self.reply(502, {"error": "AI request failed. Check free-tier quota or proxy connection."})

    def outdoor(self):
        if not ORS_KEY:
            return self.reply(503, {"error": "Outdoor routing is unavailable."})
        try:
            length = int(self.headers.get("Content-Length", "0"))
            if length < 1 or length > 1024:
                return self.reply(400, {"error": "Invalid route request."})
            incoming = json.loads(self.rfile.read(length))
            origin = coordinate(incoming.get("origin"))
            if self.path == "/outdoor/discover":
                category = incoming.get("category")
                if category != "facilities":
                    return self.reply(400, {"error": "Unsupported facility type."})
                result = ors_post(ORS_POI, {"request": "pois", "geometry": {
                    "geojson": {"type": "Point", "coordinates": origin}, "buffer": 500},
                    "limit": 10, "sortby": "distance", "filters": {"category_group_ids": [160]}})
                places = []
                for feature in result.get("features", [])[:10]:
                    point = feature.get("geometry", {}).get("coordinates", [])
                    try:
                        point = coordinate(point[:2])
                    except ValueError:
                        continue
                    properties = feature.get("properties", {})
                    tags = properties.get("osm_tags", {}) or {}
                    name = str(tags.get("name") or properties.get("name") or "Unnamed facility")[:80]
                    places.append({"name": name, "coordinate": point,
                                   "category": str(properties.get("category_ids", "facility"))[:50]})
                return self.reply(200, {"places": places, "source": "openrouteservice / OpenStreetMap; attributes unverified"})
            destination = coordinate(incoming.get("destination"))
            result = ors_post(ORS_DIRECTIONS, {"coordinates": [origin, destination],
                                                   "instructions": True, "preference": "recommended"})
            feature = result.get("features", [])[0]
            geometry = feature.get("geometry", {})
            properties = feature.get("properties", {})
            points = geometry.get("coordinates", [])
            if geometry.get("type") != "LineString" or not points or len(points) > 3000:
                raise ValueError("Invalid route geometry")
            summary = properties.get("summary", {})
            steps = [str(step.get("instruction", ""))[:120] for segment in properties.get("segments", []) for step in segment.get("steps", [])][:100]
            return self.reply(200, {"distanceMeters": summary.get("distance"),
                                    "durationSeconds": summary.get("duration"),
                                    "points": [coordinate(point[:2]) for point in points],
                                    "steps": steps,
                                    "source": "openrouteservice / OpenStreetMap; route and accessibility unverified"})
        except (HTTPError, URLError, ValueError, KeyError, IndexError, TypeError):
            self.reply(502, {"error": "Outdoor route unavailable. Stop and assess; try again later."})

    def reply(self, status, value):
        body = json.dumps(value).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


if __name__ == "__main__":
    if not KEY and not ORS_KEY:
        raise SystemExit("Set ACCESSPATH_GEMINI_API_KEY or ACCESSPATH_ORS_API_KEY before starting the proxy.")
    print("AccessPath local proxy listening on 127.0.0.1:8765")
    ThreadingHTTPServer(("127.0.0.1", 8765), Handler).serve_forever()
