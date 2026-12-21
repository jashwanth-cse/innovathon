"""Local, text-only review proxy. No third-party Python packages required."""

import json
import os
import base64
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen


KEY = os.environ.get("ACCESSPATH_GEMINI_API_KEY", "")
MODEL = "gemini-3.5-flash-lite"
ENDPOINT = f"https://generativelanguage.googleapis.com/v1beta/models/{MODEL}:generateContent"


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *_args):
        pass  # Never log a prompt, key, or client address.

    def do_POST(self):
        if self.path not in ("/ask", "/vision") or not KEY:
            return self.reply(503, {"error": "Local AI proxy is unavailable."})
        try:
            length = int(self.headers.get("Content-Length", "0"))
            if length < 1 or length > (500000 if self.path == "/vision" else 2048):
                return self.reply(400, {"error": "Question is too long."})
            incoming = json.loads(self.rfile.read(length))
            if self.path == "/vision":
                image = incoming.get("image", "")
                target = incoming.get("target", "All")
                if target not in ("All", "person", "chair", "bottle", "backpack", "cup") or len(image) > 400000:
                    return self.reply(400, {"error": "Invalid image request."})
                try:
                    raw = base64.b64decode(image, validate=True)
                except ValueError:
                    return self.reply(400, {"error": "Invalid image encoding."})
                if not raw.startswith(b"\xff\xd8") or len(raw) > 300000:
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

    def reply(self, status, value):
        body = json.dumps(value).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


if __name__ == "__main__":
    if not KEY:
        raise SystemExit("Set ACCESSPATH_GEMINI_API_KEY before starting the proxy.")
    print("AccessPath text-only proxy listening on 127.0.0.1:8765")
    HTTPServer(("127.0.0.1", 8765), Handler).serve_forever()
