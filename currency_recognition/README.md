# Offline Indian Currency Recognition (Ollama `moondream:1.8b`)

Isolated image-upload + browser camera prototype on branch `currency-model`. Existing Android M00 files in `app/` are untouched.

## Features
- **Offline voice output (TTS)**: after successful recognition (`ok`/`partial` with `total_amount > 0`), automatically announces `"Total amount: <amount> rupees."` strictly from the Python-calculated total using built-in local Windows SAPI voices (`Microsoft Hazel Desktop` / `Zira` / `David`, zero downloads, zero cloud fallback). Includes **Replay Audio**, **Stop Audio**, and **Auto-speak total** controls, caches the WAV in memory for instant replay, and works for both uploaded and camera-captured images.
- **Upload or capture**: keeps the drag-and-drop/file-picker upload workflow and adds **Open Camera** (`getUserMedia()`), live `<video>` preview, **Capture Photo**, **Retake**, and **Close Camera** controls. Camera tracks are stopped immediately after capture, when closing the camera, on Clear, or when leaving the page. Captured photos (`camera-capture.jpg`) reuse the exact same `/api/recognize` pipeline.
- **100% offline after model download**: talks only to local Ollama (`http://localhost:11434/api/generate`), refuses non-local URLs by default, sets `trust_env=False` so proxies never intercept localhost, and serves a self-contained HTML UI with zero external CDNs, fonts, or telemetry.
- **No disk retention**: uploaded images are validated, EXIF-rotated, resized, and encoded purely in memory.
- **Supported denominations**: ₹10, ₹20, ₹50, ₹100, ₹200, ₹500.
- **Python calculation**: denomination-wise counts are validated and multiplied strictly in Python (`sum(denom * count)`), ignoring any total emitted by the model.
- **Robust error handling**:
  - Blank, very dark, overexposed, or heavily blurred images (fast local pre-check)
  - Unsupported denominations (e.g., ₹2000, ₹1000, ₹5, fractional rupees, foreign currencies like USD/EUR)
  - Unclear/non-currency images: Pass 1 (`"Describe this image."`) acts as a neutral gatekeeper so `moondream:1.8b` does not hallucinate rupee notes on non-note objects, and Pass 2 (`"What text and numbers are printed on this image?"`) reads printed denominations while reusing Ollama's warm image KV cache.
  - Empty, punctuation-only, garbled, repeating, or malformed JSON model responses
  - Ollama connection errors, timeouts, missing model (HTTP 404; never auto-downloads), and invalid HTTP responses
- **CPU optimization for Intel i9-13900H / 16 GB RAM / Intel Iris Xe**:
  - `num_gpu=0` (CPU-only; avoids iGPU fallback overhead)
  - `num_thread=10` (configurable 1–20; leaves headroom without hyperthreading contention)
  - `num_ctx=1024` (fits `moondream`'s ~729 image tokens + prompt + short answer in less RAM)
  - `num_predict=96`, `temperature=0`
  - `keep_alive="10m"` (keeps the 1.7 GB model warm in RAM and reuses Ollama's image KV cache on pass 2: prompt eval drops from ~7.4s to ~0.3s)
  - Image downscaling to max side `512` px (configurable `384` / `512` / `768`)

## Prerequisites
Already verified locally on this machine:
- Python 3.12 with `Flask`, `Pillow`, `requests`, `pytest` (no extra downloads needed)
- Ollama running locally at `http://localhost:11434`
- `moondream:1.8b` already pulled locally (digest `55fc3abd386771e5b5d1bbcc732f3c3f4df6e9f9f08f1131f9cc27ba2d1eec5b`, 1.7 GB, Apache-2.0)

> Note: On a new machine, install Ollama and pull `moondream:1.8b` manually once while online (`ollama pull moondream:1.8b`). This app never downloads models automatically.

## Hybrid Recognition Configuration (`.env`)
Copy [`.env.example`](.env.example) to `currency_recognition/.env` (ignored by git) and set your key if you want remote recognition as the primary provider with local Ollama `moondream:1.8b` as the automatic offline fallback:
```env
ENABLE_CLOUD_RECOGNITION=true
GEMINI_API_KEY=<your-key>
GEMINI_MODEL=gemini-2.5-flash
GEMINI_TIMEOUT_SECONDS=20
```
If `GEMINI_API_KEY` is blank or `ENABLE_CLOUD_RECOGNITION=false`, the app runs strictly via local Ollama `moondream:1.8b`. When configured and online, images are sent in memory to the remote API for recognition; on any network/API/parse failure it automatically falls back to local Ollama. All totals are always computed strictly in Python.

## Run the Web UI
From the repository root (`innovathon`):
```powershell
ollama serve   # skip if Ollama is already running in the background
python -m currency_recognition.app
```
Open `http://127.0.0.1:5000` in your browser, upload an image of Indian currency notes, and click **Recognize Currency**.

Optional environment variables:
- `OLLAMA_HOST_URL` (default `http://localhost:11434`)
- `CURRENCY_OLLAMA_MODEL` (default `moondream:1.8b`)
- `CURRENCY_UI_HOST` (default `127.0.0.1`)
- `CURRENCY_UI_PORT` (default `5000`)

## Run via CLI
```powershell
python -m currency_recognition.cli path\to\notes.jpg
python -m currency_recognition.cli path\to\notes.jpg --mode single_pass --threads 10 --json
python -m currency_recognition.cli path\to\notes.jpg --speak
```

## Run Unit Tests
```powershell
pytest currency_recognition/tests -v
```

## Limitations & Safety Notes
- This is an **assistive testing prototype**, not a certified currency reader or counterfeit detector.
- `moondream:1.8b` is a compact 1.8B vision-language model (phi2 + clip). On real photographs with overlapping, folded, worn, or low-light notes, it may misread denominations or miscount notes (even synthetic drawings showed double-counting when the same number appeared twice on one note). Always evaluate with real controlled photos before relying on accuracy.
- Strict JSON prompting is unreliable on `moondream:1.8b` (it often emits malformed JSON with bounding-box coordinates). Use the default `two_pass` mode for best results.
- Browser camera capture requires user permission and a secure context (`http://127.0.0.1:5000` / `localhost` or HTTPS). Live camera testing with a physical webcam requires manual confirmation in your browser.
