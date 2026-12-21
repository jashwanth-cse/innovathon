"""Local, text-only review proxy. No third-party Python packages required."""

import json
import os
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
        if self.path != "/ask" or not KEY:
            return self.reply(503, {"error": "Local AI proxy is unavailable."})
        try:
            length = int(self.headers.get("Content-Length", "0"))
            if length < 1 or length > 2048:
                return self.reply(400, {"error": "Question is too long."})
            prompt = json.loads(self.rfile.read(length)).get("prompt", "").strip()
            if not 1 <= len(prompt) <= 500:
                return self.reply(400, {"error": "Enter a short question."})
            payload = {
                "systemInstruction": {"parts": [{"text": "You are AccessPath's optional general information assistant. Keep answers concise. Never claim a path is clear, accessible, or safe; never give live navigation instructions. Remind users to confirm venue information and use their usual mobility aid."}]},
                "contents": [{"role": "user", "parts": [{"text": prompt}]}],
                "generationConfig": {"maxOutputTokens": 160, "temperature": 0.2},
            }
            request = Request(ENDPOINT, data=json.dumps(payload).encode(), headers={
                "Content-Type": "application/json", "x-goog-api-key": KEY,
            })
            with urlopen(request, timeout=18) as response:
                result = json.load(response)
            parts = result.get("candidates", [{}])[0].get("content", {}).get("parts", [])
            answer = " ".join(part.get("text", "") for part in parts).strip()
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
