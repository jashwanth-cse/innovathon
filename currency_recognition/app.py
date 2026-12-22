"""Self-contained offline Flask web UI for Indian currency note upload recognition.

Zero external CDNs, fonts, analytics, or telemetry. No uploaded images are persisted to disk.
"""

from __future__ import annotations

import os
from dataclasses import replace
from pathlib import Path

from flask import Flask, Response, jsonify, request
from werkzeug.exceptions import HTTPException

from currency_recognition.config import (
    ALLOWED_EXTENSIONS,
    MAX_UPLOAD_BYTES,
    SUPPORTED_DENOMINATIONS,
    VALID_PROMPT_MODES,
    AppConfig,
    default_num_thread,
)
from currency_recognition.gemini_client import GeminiClient
from currency_recognition.ollama_client import OllamaClient
from currency_recognition.service import CurrencyRecognitionService
from currency_recognition.tts import (
    TTSError,
    format_total_announcement,
    get_default_voice_name,
    list_local_voices,
    synthesize_wav,
)

INDEX_HTML = r"""<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>AccessPath — Offline Indian Currency Recognition</title>
  <style>
    :root {
      --bg: #0f172a;
      --card: #111827;
      --panel: #1e293b;
      --border: #334155;
      --text: #f8fafc;
      --muted: #cbd5e1;
      --accent: #38bdf8;
      --accent-dark: #0284c7;
      --ok: #22c55e;
      --warn: #f59e0b;
      --err: #ef4444;
      --focus: #fde047;
    }
    * { box-sizing: border-box; }
    body {
      margin: 0;
      font-family: system-ui, -apple-system, "Segoe UI", Roboto, sans-serif;
      background: var(--bg);
      color: var(--text);
      line-height: 1.5;
    }
    main {
      max-width: 960px;
      margin: 0 auto;
      padding: 24px 16px 48px;
    }
    header {
      display: flex;
      flex-wrap: wrap;
      justify-content: space-between;
      align-items: center;
      gap: 12px;
      margin-bottom: 16px;
    }
    h1 { font-size: 1.55rem; margin: 0; }
    h2 { font-size: 1.15rem; margin: 0 0 10px; }
    p.subtitle { margin: 4px 0 0; color: var(--muted); font-size: 0.95rem; }
    .badge {
      display: inline-flex;
      align-items: center;
      gap: 8px;
      padding: 6px 12px;
      border-radius: 999px;
      font-size: 0.85rem;
      font-weight: 600;
      background: var(--panel);
      border: 1px solid var(--border);
    }
    .dot { width: 10px; height: 10px; border-radius: 50%; background: var(--muted); }
    .dot.ok { background: var(--ok); }
    .dot.warn { background: var(--warn); }
    .dot.err { background: var(--err); }
    .notice {
      background: #172554;
      border: 1px solid #1d4ed8;
      border-radius: 10px;
      padding: 10px 14px;
      font-size: 0.9rem;
      margin-bottom: 18px;
      color: #dbeafe;
    }
    .grid {
      display: grid;
      grid-template-columns: 1fr 1fr;
      gap: 18px;
    }
    @media (max-width: 780px) { .grid { grid-template-columns: 1fr; } }
    .card {
      background: var(--card);
      border: 1px solid var(--border);
      border-radius: 12px;
      padding: 18px;
    }
    .dropzone {
      border: 2px dashed var(--accent);
      border-radius: 10px;
      padding: 20px;
      text-align: center;
      background: var(--panel);
      cursor: pointer;
    }
    .dropzone.dragover { background: #0c4a6e; border-color: var(--focus); }
    .dropzone input[type="file"] {
      margin-top: 10px;
      max-width: 100%;
      color: var(--text);
    }
    .preview-wrap {
      margin-top: 14px;
      text-align: center;
      background: #020617;
      border: 1px solid var(--border);
      border-radius: 8px;
      padding: 8px;
      min-height: 120px;
      display: flex;
      align-items: center;
      justify-content: center;
    }
    .preview-wrap img,
    .preview-wrap video {
      max-width: 100%;
      max-height: 280px;
      border-radius: 6px;
    }
    .camera-actions {
      display: flex;
      flex-wrap: wrap;
      gap: 10px;
      margin-top: 12px;
    }
    .voice-controls {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 10px;
      margin-bottom: 12px;
    }
    .voice-toggle {
      display: inline-flex;
      flex-direction: row;
      align-items: center;
      gap: 6px;
      font-size: 0.88rem;
      color: var(--muted);
    }
    .muted { color: var(--muted); font-size: 0.9rem; }
    .actions {
      display: flex;
      flex-wrap: wrap;
      gap: 10px;
      margin-top: 14px;
    }
    button {
      border: none;
      border-radius: 8px;
      padding: 10px 16px;
      font-size: 0.95rem;
      font-weight: 600;
      cursor: pointer;
    }
    button.primary { background: var(--accent); color: #082f49; }
    button.primary:hover:not(:disabled) { background: #7dd3fc; }
    button.secondary { background: var(--panel); color: var(--text); border: 1px solid var(--border); }
    button:disabled { opacity: 0.5; cursor: not-allowed; }
    :focus-visible { outline: 3px solid var(--focus); outline-offset: 2px; }
    details.settings {
      margin-top: 14px;
      background: var(--panel);
      border: 1px solid var(--border);
      border-radius: 8px;
      padding: 10px 12px;
    }
    details.settings summary { cursor: pointer; font-weight: 600; }
    .form-grid {
      display: grid;
      grid-template-columns: 1fr 1fr;
      gap: 10px;
      margin-top: 10px;
    }
    label { display: flex; flex-direction: column; gap: 4px; font-size: 0.85rem; color: var(--muted); }
    select, input[type="number"] {
      background: var(--bg);
      color: var(--text);
      border: 1px solid var(--border);
      border-radius: 6px;
      padding: 6px 8px;
      font-size: 0.9rem;
    }
    .checkbox-row {
      grid-column: 1 / -1;
      display: flex;
      align-items: center;
      gap: 8px;
      color: var(--text);
      font-size: 0.88rem;
    }
    .total-box {
      background: var(--panel);
      border: 1px solid var(--border);
      border-radius: 10px;
      padding: 16px;
      text-align: center;
      margin-bottom: 14px;
    }
    .total-label { font-size: 0.9rem; color: var(--muted); }
    .total-value { font-size: 2.3rem; font-weight: 800; color: var(--accent); margin: 4px 0; }
    table {
      width: 100%;
      border-collapse: collapse;
      margin-top: 8px;
      font-size: 0.95rem;
    }
    th, td {
      padding: 8px 10px;
      border-bottom: 1px solid var(--border);
      text-align: right;
    }
    th:first-child, td:first-child { text-align: left; }
    tr.nonzero td { color: #dcfce7; font-weight: 700; }
    .alert {
      border-radius: 8px;
      padding: 10px 12px;
      margin-bottom: 12px;
      font-size: 0.92rem;
      border: 1px solid var(--border);
      background: var(--panel);
    }
    .alert.ok { border-color: var(--ok); background: #052e16; color: #dcfce7; }
    .alert.warn { border-color: var(--warn); background: #451a03; color: #fef3c7; }
    .alert.err { border-color: var(--err); background: #450a0a; color: #fee2e2; }
    pre {
      background: #020617;
      border: 1px solid var(--border);
      border-radius: 8px;
      padding: 10px;
      overflow-x: auto;
      font-size: 0.82rem;
      color: #e2e8f0;
      white-space: pre-wrap;
      word-break: break-word;
    }
    .sr-only {
      position: absolute;
      width: 1px;
      height: 1px;
      overflow: hidden;
      clip: rect(0, 0, 0, 0);
      white-space: nowrap;
    }
  </style>
</head>
<body>
  <main>
    <header>
      <div>
        <h1>Indian Currency Recognition</h1>
        <p class="subtitle">Image-upload &amp; camera prototype with local offline fallback. Denominations: ₹10, ₹20, ₹50, ₹100, ₹200, ₹500.</p>
      </div>
      <div class="badge" id="healthBadge" role="status" aria-live="polite">
        <span class="dot" id="healthDot"></span>
        <span id="healthText">Checking Ollama…</span>
      </div>
    </header>

    <div class="notice">
      <strong>Prototype notice:</strong> Uses remote recognition when configured and online, with local offline fallback. Images are processed in memory and not saved to disk.
      This tool does <strong>not</strong> verify authenticity/counterfeits and must not be relied on as a certified financial aid.
    </div>

    <div class="grid">
      <section class="card" aria-labelledby="uploadHeading">
        <h2 id="uploadHeading">1. Upload or Capture Currency Image</h2>
        <div class="dropzone" id="dropzone" tabindex="0" role="button" aria-label="Choose or drop an image file">
          <div>Drop an image here or select a file (JPEG, PNG, WebP, BMP; max 15 MB)</div>
          <input type="file" id="imageInput" accept="image/jpeg,image/png,image/webp,image/bmp" />
        </div>

        <div class="camera-actions" aria-label="Camera controls">
          <button type="button" class="secondary" id="openCameraBtn">Open Camera</button>
          <button type="button" class="primary" id="captureBtn" hidden>Capture Photo</button>
          <button type="button" class="secondary" id="retakeBtn" hidden>Retake</button>
          <button type="button" class="secondary" id="closeCameraBtn" hidden>Close Camera</button>
        </div>

        <div class="preview-wrap" id="previewWrap">
          <span class="muted" id="previewPlaceholder">No image selected yet.</span>
          <video id="cameraVideo" autoplay playsinline muted aria-label="Live camera preview" hidden></video>
          <img id="previewImg" alt="Currency preview" hidden />
        </div>
        <canvas id="captureCanvas" hidden></canvas>

        <details class="settings">
          <summary>CPU &amp; Prompt Options</summary>
          <div class="form-grid">
            <label>
              Prompt mode
              <select id="promptMode">
                <option value="two_pass" selected>Two-pass (recommended, safer)</option>
                <option value="single_pass">Single-pass (faster)</option>
                <option value="json">Experimental JSON</option>
              </select>
            </label>
            <label>
              Max image side (px)
              <select id="maxSide">
                <option value="384">384 (smallest)</option>
                <option value="512">512 (balanced)</option>
                <option value="768" selected>768 (sharper text)</option>
                <option value="1024">1024 (highest detail)</option>
              </select>
            </label>
            <label>
              CPU threads (num_thread)
              <input type="number" id="numThread" min="1" max="20" value="__DEFAULT_THREADS__" />
            </label>
            <label>
              Max tokens (num_predict)
              <input type="number" id="numPredict" min="32" max="256" value="192" />
            </label>
            <label class="checkbox-row">
              <input type="checkbox" id="checkQuality" checked />
              Pre-check blur, darkness, and blank images locally
            </label>
          </div>
        </details>

        <div class="actions">
          <button type="button" class="primary" id="analyzeBtn" disabled>Recognize Currency</button>
          <button type="button" class="secondary" id="clearBtn">Clear</button>
          <button type="button" class="secondary" id="refreshHealthBtn">Check Ollama</button>
        </div>
      </section>

      <section class="card" aria-labelledby="resultsHeading">
        <h2 id="resultsHeading">2. Recognition Results</h2>
        <div id="statusAlert" class="alert" role="status" aria-live="polite">
          Upload an image and select <strong>Recognize Currency</strong>.
        </div>

        <div class="total-box">
          <div class="total-label">Calculated Total (Python)</div>
          <div class="total-value" id="totalAmount">₹0</div>
          <div class="muted" id="totalNotes">0 supported note(s)</div>
        </div>

        <div class="voice-controls" aria-label="Voice output controls">
          <button type="button" class="secondary" id="replayAudioBtn" disabled>Replay Audio</button>
          <button type="button" class="secondary" id="stopAudioBtn" hidden>Stop Audio</button>
          <label class="voice-toggle">
            <input type="checkbox" id="autoSpeakToggle" checked />
            Auto-speak total
          </label>
          <span class="muted" id="voiceStatus" role="status" aria-live="polite"></span>
        </div>

        <table aria-label="Denomination-wise note counts">
          <thead>
            <tr>
              <th>Denomination</th>
              <th>Count</th>
              <th>Subtotal</th>
            </tr>
          </thead>
          <tbody id="countsBody"></tbody>
        </table>

        <div id="unsupportedBox" class="alert warn" style="margin-top: 12px;" hidden></div>
        <div id="warningsBox" class="alert warn" style="margin-top: 12px;" hidden></div>

        <details id="debugDetails" style="margin-top: 12px;">
          <summary>Timing, Image/Base64 Info &amp; Raw Model Output</summary>
          <p class="muted" id="metaText">No run yet.</p>
          <pre id="rawOutput">No response yet.</pre>
        </details>
      </section>
    </div>
  </main>

  <script>
    const SUPPORTED = [10, 20, 50, 100, 200, 500];
    const imageInput = document.getElementById("imageInput");
    const dropzone = document.getElementById("dropzone");
    const previewImg = document.getElementById("previewImg");
    const previewPlaceholder = document.getElementById("previewPlaceholder");
    const cameraVideo = document.getElementById("cameraVideo");
    const captureCanvas = document.getElementById("captureCanvas");
    const openCameraBtn = document.getElementById("openCameraBtn");
    const captureBtn = document.getElementById("captureBtn");
    const retakeBtn = document.getElementById("retakeBtn");
    const closeCameraBtn = document.getElementById("closeCameraBtn");
    const analyzeBtn = document.getElementById("analyzeBtn");
    const clearBtn = document.getElementById("clearBtn");
    const refreshHealthBtn = document.getElementById("refreshHealthBtn");
    const statusAlert = document.getElementById("statusAlert");
    const totalAmount = document.getElementById("totalAmount");
    const totalNotes = document.getElementById("totalNotes");
    const countsBody = document.getElementById("countsBody");
    const unsupportedBox = document.getElementById("unsupportedBox");
    const warningsBox = document.getElementById("warningsBox");
    const metaText = document.getElementById("metaText");
    const rawOutput = document.getElementById("rawOutput");
    const debugDetails = document.getElementById("debugDetails");
    const replayAudioBtn = document.getElementById("replayAudioBtn");
    const stopAudioBtn = document.getElementById("stopAudioBtn");
    const autoSpeakToggle = document.getElementById("autoSpeakToggle");
    const voiceStatus = document.getElementById("voiceStatus");
    const healthDot = document.getElementById("healthDot");
    const healthText = document.getElementById("healthText");

    let selectedFile = null;
    let selectedSource = null;
    let objectUrl = null;
    let activeController = null;
    let cameraStream = null;
    let cameraRequestId = 0;
    let currentAudio = null;
    let cachedAudioUrl = null;
    let lastSpokenTotal = null;
    let lastAnnouncementText = "";
    let recognitionRunId = 0;
    let lastAutoAnnouncedRunId = 0;
    let speechRequestId = 0;

    function renderCounts(counts) {
      countsBody.innerHTML = "";
      for (const denom of SUPPORTED) {
        const count = Number((counts && counts[String(denom)]) || 0);
        const tr = document.createElement("tr");
        if (count > 0) tr.className = "nonzero";
        const tdD = document.createElement("td");
        tdD.textContent = "₹" + denom;
        const tdC = document.createElement("td");
        tdC.textContent = String(count);
        const tdS = document.createElement("td");
        tdS.textContent = "₹" + (denom * count).toLocaleString("en-IN");
        tr.append(tdD, tdC, tdS);
        countsBody.appendChild(tr);
      }
    }

    function setAlert(kind, text) {
      statusAlert.className = "alert" + (kind ? " " + kind : "");
      statusAlert.textContent = text;
    }

    function updateCameraButtons() {
      const live = Boolean(cameraStream);
      openCameraBtn.hidden = live;
      captureBtn.hidden = !live;
      closeCameraBtn.hidden = !live;
      retakeBtn.hidden = live || selectedSource !== "camera" || !selectedFile;
    }

    function stopCamera(restorePreview = true) {
      cameraRequestId += 1;
      if (cameraStream) {
        for (const track of cameraStream.getTracks()) {
          track.stop();
        }
        cameraStream = null;
      }
      cameraVideo.pause();
      cameraVideo.srcObject = null;
      cameraVideo.hidden = true;
      if (restorePreview) {
        if (selectedFile) {
          previewImg.hidden = false;
          previewPlaceholder.hidden = true;
          analyzeBtn.disabled = false;
        } else {
          previewImg.hidden = true;
          previewPlaceholder.hidden = false;
          analyzeBtn.disabled = true;
        }
      }
      updateCameraButtons();
    }

    function setFile(file, source = "upload") {
      if (cameraStream) {
        stopCamera(false);
      }
      if (objectUrl) {
        URL.revokeObjectURL(objectUrl);
        objectUrl = null;
      }
      selectedFile = file || null;
      selectedSource = selectedFile ? source : null;
      if (selectedFile) {
        objectUrl = URL.createObjectURL(selectedFile);
        previewImg.src = objectUrl;
        previewImg.hidden = false;
        previewPlaceholder.hidden = true;
        analyzeBtn.disabled = false;
        const label = source === "camera" ? "Captured photo ready: " : "Ready to analyze: ";
        setAlert("", label + selectedFile.name);
      } else {
        previewImg.hidden = true;
        previewImg.removeAttribute("src");
        previewPlaceholder.hidden = false;
        analyzeBtn.disabled = true;
      }
      updateCameraButtons();
    }

    function formatCameraError(err) {
      const name = (err && err.name) || "";
      if (name === "NotAllowedError" || name === "PermissionDeniedError") {
        return "Camera permission denied. Allow camera access in browser settings or upload an image file instead.";
      }
      if (name === "NotFoundError" || name === "DevicesNotFoundError") {
        return "No camera device found. Connect a camera or upload an image file instead.";
      }
      if (name === "NotReadableError" || name === "TrackStartError") {
        return "Camera is busy or unavailable (it may be in use by another app). Close other apps using the camera and retry.";
      }
      if (name === "OverconstrainedError" || name === "ConstraintNotSatisfiedError") {
        return "Camera does not support the requested resolution or mode.";
      }
      if (name === "SecurityError") {
        return "Camera access requires localhost (127.0.0.1) or HTTPS.";
      }
      return "Could not open camera: " + ((err && err.message) || "unknown error");
    }

    async function openCamera() {
      if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
        setAlert("err", "Camera API is unavailable in this browser/context. Open via localhost (127.0.0.1) or HTTPS, or use image upload.");
        return;
      }
      stopCamera(false);
      const reqId = ++cameraRequestId;
      openCameraBtn.disabled = true;
      retakeBtn.disabled = true;
      setAlert("", "Requesting camera access…");

      let stream = null;
      try {
        try {
          stream = await navigator.mediaDevices.getUserMedia({
            video: {
              facingMode: { ideal: "environment" },
              width: { ideal: 1280 },
              height: { ideal: 720 },
            },
            audio: false,
          });
        } catch (firstErr) {
          if (firstErr && (firstErr.name === "OverconstrainedError" || firstErr.name === "ConstraintNotSatisfiedError")) {
            stream = await navigator.mediaDevices.getUserMedia({ video: true, audio: false });
          } else {
            throw firstErr;
          }
        }

        if (reqId !== cameraRequestId) {
          for (const track of stream.getTracks()) track.stop();
          return;
        }

        cameraStream = stream;
        for (const track of stream.getVideoTracks()) {
          track.addEventListener("ended", () => {
            if (cameraStream === stream) {
              stopCamera(true);
              setAlert("warn", "Camera stream ended unexpectedly. Click Open Camera to reconnect.");
            }
          });
        }

        cameraVideo.srcObject = stream;
        cameraVideo.hidden = false;
        previewImg.hidden = true;
        previewPlaceholder.hidden = true;
        analyzeBtn.disabled = true;
        await cameraVideo.play();
        updateCameraButtons();
        setAlert("", "Camera is live. Position the currency note(s) clearly and click Capture Photo.");
      } catch (err) {
        if (stream) {
          for (const track of stream.getTracks()) track.stop();
        }
        if (reqId === cameraRequestId) {
          stopCamera(true);
          setAlert("err", formatCameraError(err));
        }
      } finally {
        openCameraBtn.disabled = false;
        retakeBtn.disabled = false;
      }
    }

    function capturePhoto() {
      if (!cameraStream) {
        setAlert("warn", "Camera is not active. Click Open Camera first.");
        return;
      }
      const vw = cameraVideo.videoWidth;
      const vh = cameraVideo.videoHeight;
      if (!vw || !vh) {
        setAlert("warn", "Camera frame is not ready yet. Wait a moment and try Capture Photo again.");
        return;
      }

      captureCanvas.width = vw;
      captureCanvas.height = vh;
      const ctx = captureCanvas.getContext("2d");
      if (!ctx) {
        setAlert("err", "Unable to initialize canvas to capture photo.");
        return;
      }
      ctx.drawImage(cameraVideo, 0, 0, vw, vh);

      captureBtn.disabled = true;
      captureCanvas.toBlob(
        (blob) => {
          captureBtn.disabled = false;
          stopCamera(false);
          if (!blob) {
            setAlert("err", "Failed to capture image from camera. Try again or upload a file.");
            stopCamera(true);
            return;
          }
          const capturedFile = new File([blob], "camera-capture.jpg", { type: "image/jpeg" });
          imageInput.value = "";
          setFile(capturedFile, "camera");
          setAlert("ok", "Photo captured and camera stopped. Click Recognize Currency or Retake.");
        },
        "image/jpeg",
        0.92
      );
    }

    function stopSpeech(clearStatus = false) {
      speechRequestId += 1;
      if (currentAudio) {
        currentAudio.pause();
        currentAudio.currentTime = 0;
        currentAudio = null;
      }
      if ("speechSynthesis" in window) {
        window.speechSynthesis.cancel();
      }
      stopAudioBtn.hidden = true;
      if (clearStatus) voiceStatus.textContent = "";
    }

    function clearSpeechCache() {
      stopSpeech(true);
      if (cachedAudioUrl) {
        URL.revokeObjectURL(cachedAudioUrl);
        cachedAudioUrl = null;
      }
      lastSpokenTotal = null;
      lastAnnouncementText = "";
      replayAudioBtn.disabled = true;
    }

    function speakWithLocalBrowserFallback(text, reqId) {
      if (!("speechSynthesis" in window)) {
        voiceStatus.textContent = "Offline voice unavailable.";
        return;
      }
      const voices = window.speechSynthesis.getVoices() || [];
      const localEnglish =
        voices.find((v) => v.localService && /^en-IN/i.test(v.lang)) ||
        voices.find((v) => v.localService && /^en-GB/i.test(v.lang)) ||
        voices.find((v) => v.localService && /^en/i.test(v.lang));
      if (!localEnglish) {
        voiceStatus.textContent = "Offline voice unavailable.";
        return;
      }
      const utt = new SpeechSynthesisUtterance(text);
      utt.voice = localEnglish;
      utt.lang = localEnglish.lang;
      utt.rate = 0.98;
      utt.onstart = () => {
        if (reqId === speechRequestId) {
          stopAudioBtn.hidden = false;
          voiceStatus.textContent = "Speaking: " + text;
        }
      };
      utt.onend = () => {
        if (reqId === speechRequestId) {
          stopAudioBtn.hidden = true;
          voiceStatus.textContent = "Spoken (" + localEnglish.name + ")";
        }
      };
      utt.onerror = () => {
        if (reqId === speechRequestId) {
          stopAudioBtn.hidden = true;
          voiceStatus.textContent = "Voice playback failed.";
        }
      };
      window.speechSynthesis.speak(utt);
    }

    async function playAnnouncement(totalAmountValue, announcementText) {
      if (!Number.isInteger(totalAmountValue) || totalAmountValue <= 0) return;
      const text = announcementText || ("Total amount: " + totalAmountValue + " rupees.");
      stopSpeech(false);
      const reqId = ++speechRequestId;

      const playBlobUrl = (url, label) => {
        if (reqId !== speechRequestId) return;
        const audio = new Audio(url);
        currentAudio = audio;
        stopAudioBtn.hidden = false;
        voiceStatus.textContent = "Speaking: " + text;
        audio.onended = () => {
          if (currentAudio === audio) {
            currentAudio = null;
            stopAudioBtn.hidden = true;
            voiceStatus.textContent = label || "Announcement complete.";
          }
        };
        audio.onerror = () => {
          if (currentAudio === audio) {
            currentAudio = null;
            stopAudioBtn.hidden = true;
            voiceStatus.textContent = "Audio playback failed.";
          }
        };
        audio.play().catch(() => {
          if (currentAudio === audio) {
            currentAudio = null;
            stopAudioBtn.hidden = true;
            voiceStatus.textContent = "Autoplay blocked — click Replay Audio.";
          }
        });
      };

      // Reuse cached WAV for instant Replay with zero re-synthesis.
      if (cachedAudioUrl && lastSpokenTotal === totalAmountValue) {
        playBlobUrl(cachedAudioUrl, "Replayed: " + text);
        return;
      }

      voiceStatus.textContent = "Generating voice…";
      try {
        const resp = await fetch("/api/speak", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ total_amount: totalAmountValue }),
        });
        if (reqId !== speechRequestId) return;
        if (!resp.ok) {
          throw new Error("HTTP " + resp.status);
        }
        const voiceName = resp.headers.get("X-TTS-Voice") || "local voice";
        const blob = await resp.blob();
        if (reqId !== speechRequestId) return;
        if (cachedAudioUrl) URL.revokeObjectURL(cachedAudioUrl);
        cachedAudioUrl = URL.createObjectURL(blob);
        lastSpokenTotal = totalAmountValue;
        lastAnnouncementText = text;
        playBlobUrl(cachedAudioUrl, "Spoken (" + voiceName + ")");
      } catch (err) {
        if (reqId !== speechRequestId) return;
        speakWithLocalBrowserFallback(text, reqId);
      }
    }

    function resetResults() {
      clearSpeechCache();
      totalAmount.textContent = "₹0";
      totalNotes.textContent = "0 supported note(s)";
      renderCounts({});
      unsupportedBox.hidden = true;
      unsupportedBox.textContent = "";
      warningsBox.hidden = true;
      warningsBox.textContent = "";
      metaText.textContent = "No run yet.";
      rawOutput.textContent = "No response yet.";
    }

    async function checkHealth() {
      healthDot.className = "dot";
      healthText.textContent = "Checking Ollama…";
      try {
        const resp = await fetch("/api/health", { cache: "no-store" });
        const data = await resp.json();
        if (data.remote_configured && data.reachable && data.model_available) {
          healthDot.className = "dot ok";
          healthText.textContent = "Ready (hybrid)";
        } else if (data.remote_configured) {
          healthDot.className = "dot ok";
          healthText.textContent = "Ready (fallback offline)";
        } else if (data.reachable && data.model_available) {
          healthDot.className = "dot ok";
          healthText.textContent = "Offline ready: " + data.model;
        } else if (data.reachable) {
          healthDot.className = "dot warn";
          healthText.textContent = "Model missing: " + data.model;
        } else {
          healthDot.className = "dot err";
          healthText.textContent = "Ollama unreachable";
        }
      } catch (err) {
        healthDot.className = "dot err";
        healthText.textContent = "Health check failed";
      }
    }

    imageInput.addEventListener("change", () => setFile(imageInput.files[0], "upload"));
    openCameraBtn.addEventListener("click", openCamera);
    captureBtn.addEventListener("click", capturePhoto);
    retakeBtn.addEventListener("click", openCamera);
    closeCameraBtn.addEventListener("click", () => {
      stopCamera(true);
      setAlert("", selectedFile ? "Camera closed. Ready to analyze: " + selectedFile.name : "Camera closed.");
    });
    window.addEventListener("pagehide", () => {
      stopCamera(false);
      stopSpeech(false);
    });
    window.addEventListener("beforeunload", () => {
      stopCamera(false);
      stopSpeech(false);
    });
    replayAudioBtn.addEventListener("click", () => {
      if (lastSpokenTotal !== null && lastSpokenTotal > 0) {
        playAnnouncement(lastSpokenTotal, lastAnnouncementText);
      }
    });
    stopAudioBtn.addEventListener("click", () => {
      stopSpeech(false);
      voiceStatus.textContent = "Audio stopped.";
    });
    dropzone.addEventListener("click", (e) => {
      if (e.target !== imageInput) imageInput.click();
    });
    dropzone.addEventListener("keydown", (e) => {
      if (e.key === "Enter" || e.key === " ") {
        e.preventDefault();
        imageInput.click();
      }
    });
    ["dragenter", "dragover"].forEach((evt) => {
      dropzone.addEventListener(evt, (e) => {
        e.preventDefault();
        dropzone.classList.add("dragover");
      });
    });
    ["dragleave", "drop"].forEach((evt) => {
      dropzone.addEventListener(evt, (e) => {
        e.preventDefault();
        dropzone.classList.remove("dragover");
      });
    });
    dropzone.addEventListener("drop", (e) => {
      if (e.dataTransfer && e.dataTransfer.files && e.dataTransfer.files.length > 0) {
        setFile(e.dataTransfer.files[0], "upload");
      }
    });

    clearBtn.addEventListener("click", () => {
      stopCamera(false);
      if (activeController) {
        activeController.abort();
        activeController = null;
      }
      imageInput.value = "";
      setFile(null);
      resetResults();
      setAlert("", "Cleared. Upload an image or open the camera to begin.");
    });

    refreshHealthBtn.addEventListener("click", checkHealth);

    analyzeBtn.addEventListener("click", async () => {
      if (!selectedFile) return;
      if (cameraStream) stopCamera(true);
      clearSpeechCache();
      if (activeController) activeController.abort();
      activeController = new AbortController();
      const currentRunId = ++recognitionRunId;

      analyzeBtn.disabled = true;
      setAlert("", "Running currency recognition…");
      unsupportedBox.hidden = true;
      warningsBox.hidden = true;

      const form = new FormData();
      form.append("image", selectedFile);
      form.append("prompt_mode", document.getElementById("promptMode").value);
      form.append("max_image_side", document.getElementById("maxSide").value);
      form.append("num_thread", document.getElementById("numThread").value);
      form.append("num_predict", document.getElementById("numPredict").value);
      form.append("check_image_quality", document.getElementById("checkQuality").checked ? "true" : "false");

      try {
        const resp = await fetch("/api/recognize", {
          method: "POST",
          body: form,
          signal: activeController.signal,
        });
        const data = await resp.json();

        totalAmount.textContent = "₹" + Number(data.total_amount || 0).toLocaleString("en-IN");
        totalNotes.textContent = String(data.total_notes || 0) + " supported note(s)";
        renderCounts(data.counts || {});

        if (data.status === "ok") setAlert("ok", data.message);
        else if (data.status === "partial" || data.status === "unsupported" || data.status === "unclear") {
          setAlert("warn", data.message);
        } else {
          setAlert("err", data.message || "Recognition failed.");
        }

        if (Array.isArray(data.unsupported_items) && data.unsupported_items.length > 0) {
          unsupportedBox.hidden = false;
          unsupportedBox.textContent = "Unsupported / excluded items: " + data.unsupported_items.join(", ");
        }
        if (Array.isArray(data.warnings) && data.warnings.length > 0) {
          warningsBox.hidden = false;
          warningsBox.textContent = "Warnings: " + data.warnings.join(" | ");
        }

        const t = data.timings || {};
        const info = data.image_info || {};
        const parts = [];
        if (t.total_wall_seconds !== undefined) {
          parts.push("Wall: " + t.total_wall_seconds + "s");
          parts.push("Load: " + t.load_seconds + "s");
          parts.push("Prompt eval: " + t.prompt_eval_seconds + "s (" + t.prompt_eval_tokens + " tok)");
          parts.push("Decode: " + t.eval_seconds + "s (" + t.eval_tokens + " tok)");
          parts.push("Passes: " + t.passes);
          if (t.done_reasons) parts.push("Stop: " + t.done_reasons);
        }
        if (info.processed_width) {
          parts.push("Image: " + info.original_width + "×" + info.original_height + " → " + info.processed_width + "×" + info.processed_height + " px");
          parts.push("JPEG q" + info.jpeg_quality + ": " + info.encoded_bytes + " B");
          parts.push("Base64: " + info.base64_length + " chars");
          parts.push("Edge var: " + info.edge_variance);
        }
        if (data.parse_mode && data.parse_mode !== "none") {
          parts.push("Parser: " + data.parse_mode);
        }
        metaText.textContent = parts.length ? parts.join(" · ") : "No timing data.";

        if (Array.isArray(data.raw_responses) && data.raw_responses.length > 0) {
          rawOutput.textContent = data.raw_responses
            .map((r) => "[" + r.step + "] Prompt: " + r.prompt + "\nTokens: " + (r.eval_tokens ?? "?") + " (done=" + (r.done_reason || "?") + ")\nResponse: " + r.response)
            .join("\n\n---\n\n");
        } else {
          rawOutput.textContent = "No model call was made.";
        }
        if (data.status !== "ok") {
          debugDetails.open = true;
        }

        // Speak strictly the Python-calculated total once per successful recognition run.
        const computedTotal = Number(data.total_amount || 0);
        if (
          (data.status === "ok" || data.status === "partial") &&
          Number.isInteger(computedTotal) &&
          computedTotal > 0
        ) {
          lastSpokenTotal = computedTotal;
          lastAnnouncementText = data.announcement_text || ("Total amount: " + computedTotal + " rupees.");
          replayAudioBtn.disabled = false;
          if (autoSpeakToggle.checked && lastAutoAnnouncedRunId !== currentRunId) {
            lastAutoAnnouncedRunId = currentRunId;
            playAnnouncement(computedTotal, lastAnnouncementText);
          }
        }
      } catch (err) {
        if (err.name === "AbortError") {
          setAlert("", "Request cancelled.");
        } else {
          setAlert("err", "Request failed: " + err.message);
        }
      } finally {
        activeController = null;
        analyzeBtn.disabled = !selectedFile;
      }
    });

    renderCounts({});
    checkHealth();
  </script>
</body>
</html>
"""


def _parse_int(value: str | None, default: int, minimum: int, maximum: int) -> int:
    if value is None or value == "":
        return default
    try:
        parsed = int(value)
    except ValueError:
        return default
    return max(minimum, min(maximum, parsed))


REST_API_EXTENSIONS: frozenset[str] = frozenset({".jpg", ".jpeg", ".png"})


def _api_error(code: str, message: str, http_status: int) -> tuple[Response, int]:
    return (
        jsonify(
            {
                "success": False,
                "error": {
                    "code": code,
                    "message": message,
                },
            }
        ),
        http_status,
    )


def _format_rest_success(counts: dict[str, int], *, unsupported_items: list[str] | None = None, warnings: list[str] | None = None) -> dict:
    """Build the standardized REST API payload using Python-only arithmetic."""
    notes: list[dict[str, int]] = []
    total_notes = 0
    total_amount = 0
    for denom in sorted(SUPPORTED_DENOMINATIONS):
        cnt = int(counts.get(str(denom), 0))
        if cnt <= 0:
            continue
        subtotal = denom * cnt
        notes.append(
            {
                "denomination": denom,
                "count": cnt,
                "subtotal": subtotal,
            }
        )
        total_notes += cnt
        total_amount += subtotal

    payload: dict = {
        "success": True,
        "message": "Currency recognized successfully",
        "currency": "INR",
        "notes": notes,
        "total_notes": total_notes,
        "total_amount": total_amount,
    }
    if unsupported_items:
        payload["unsupported_items"] = list(unsupported_items)
    if warnings:
        payload["warnings"] = list(warnings)
    return payload


def _run_recognition(
    *,
    raw_bytes: bytes,
    filename: str,
    prompt_mode: str,
    base_config: AppConfig,
    shared_service: CurrencyRecognitionService,
    injected_service: bool,
):
    """Shared recognition runner used by both /api/recognize and /api/recognize-currency."""
    if injected_service:
        return shared_service.recognize_bytes(
            raw_bytes, filename=filename, prompt_mode=prompt_mode
        )
    req_config = replace(
        base_config,
        max_image_side=_parse_int(
            request.form.get("max_image_side"), base_config.max_image_side, 256, 1024
        ),
        num_thread=_parse_int(
            request.form.get("num_thread"), base_config.num_thread, 1, 32
        ),
        num_predict=_parse_int(
            request.form.get("num_predict"), base_config.num_predict, 32, 256
        ),
        check_image_quality=(
            request.form.get("check_image_quality", "true").lower() not in ("false", "0", "no")
        ),
        prompt_mode=prompt_mode,
    )
    req_service = CurrencyRecognitionService(
        config=req_config,
        client=OllamaClient(req_config),
        gemini_client=GeminiClient(req_config) if req_config.remote_enabled else None,
    )
    return req_service.recognize_bytes(
        raw_bytes, filename=filename, prompt_mode=prompt_mode
    )


def create_app(
    config: AppConfig | None = None,
    service: CurrencyRecognitionService | None = None,
) -> Flask:
    """Create the Flask application with injectable config/service for testing."""
    app = Flask(__name__)
    app.config["MAX_CONTENT_LENGTH"] = MAX_UPLOAD_BYTES + 1024 * 1024

    base_config = config or AppConfig(num_thread=default_num_thread())
    shared_service = service or CurrencyRecognitionService(base_config)

    @app.get("/")
    def index() -> Response:
        html = INDEX_HTML.replace("__DEFAULT_THREADS__", str(base_config.num_thread))
        return Response(html, mimetype="text/html; charset=utf-8")

    @app.get("/api/health")
    def health() -> tuple[Response, int]:
        status = shared_service.client.check_health()
        remote_configured = bool(
            shared_service.gemini_client is not None and shared_service.gemini_client.configured
        )
        local_ready = status.reachable and status.model_available
        ready = remote_configured or local_ready
        code = 200 if ready else 503
        return jsonify(
            {
                "status": "ok" if ready else "degraded",
                "backend": "running",
                "recognition_mode": "hybrid" if remote_configured else "local_only",
                "remote_configured": remote_configured,
                "ollama_reachable": status.reachable,
                "reachable": status.reachable,
                "model_available": status.model_available,
                "model": status.model,
                "url": status.url,
                "available_models": list(status.available_models),
                "supported_denominations": list(SUPPORTED_DENOMINATIONS),
                "error": status.error,
            }
        ), code

    @app.get("/api/tts/status")
    def tts_status() -> tuple[Response, int]:
        try:
            voices = list_local_voices()
            default_voice = get_default_voice_name()
            return jsonify({"available": bool(voices), "default_voice": default_voice, "voices": voices}), 200
        except TTSError as exc:
            return jsonify({"available": False, "default_voice": "", "voices": [], "error": str(exc)}), 503

    @app.post("/api/speak")
    def speak() -> Response | tuple[Response, int]:
        body = request.get_json(silent=True)
        if not isinstance(body, dict) or "total_amount" not in body:
            return jsonify({"error": "Missing required integer field 'total_amount'."}), 400
        raw_total = body["total_amount"]
        try:
            text = format_total_announcement(raw_total)
        except ValueError as exc:
            return jsonify({"error": str(exc)}), 400
        try:
            audio = synthesize_wav(text)
        except TTSError as exc:
            return jsonify({"error": str(exc)}), 503
        return Response(
            audio.wav_bytes,
            mimetype="audio/wav",
            headers={
                "Cache-Control": "no-store",
                "X-Announcement-Text": audio.text,
                "X-TTS-Voice": audio.voice_name,
            },
        )

    @app.post("/api/recognize")
    def recognize() -> tuple[Response, int]:
        uploaded = request.files.get("image")
        if uploaded is None or not uploaded.filename:
            return jsonify(
                {
                    "status": "validation_error",
                    "error_code": "missing_file",
                    "message": (
                        "Please select an image file to upload "
                        f"({', '.join(sorted(ALLOWED_EXTENSIONS))})."
                    ),
                    "counts": {str(d): 0 for d in SUPPORTED_DENOMINATIONS},
                    "recognized_denominations": [],
                    "total_amount": 0,
                    "total_notes": 0,
                    "currency": "INR",
                    "supported_denominations": list(SUPPORTED_DENOMINATIONS),
                }
            ), 400

        prompt_mode = (request.form.get("prompt_mode") or base_config.prompt_mode).strip().lower()
        if prompt_mode not in VALID_PROMPT_MODES:
            return jsonify(
                {
                    "status": "validation_error",
                    "error_code": "invalid_prompt_mode",
                    "message": (
                        f"Invalid prompt_mode '{prompt_mode}'. "
                        f"Allowed: {', '.join(sorted(VALID_PROMPT_MODES))}."
                    ),
                    "counts": {str(d): 0 for d in SUPPORTED_DENOMINATIONS},
                    "total_amount": 0,
                    "total_notes": 0,
                }
            ), 400

        result = _run_recognition(
            raw_bytes=uploaded.read(),
            filename=uploaded.filename,
            prompt_mode=prompt_mode,
            base_config=base_config,
            shared_service=shared_service,
            injected_service=service is not None,
        )

        http_status = 200
        if result.status == "validation_error":
            http_status = 400
        elif result.status == "ollama_error":
            http_status = 503 if result.error_code in ("ollama_connection_error", "model_not_found") else 502

        return jsonify(result.to_dict()), http_status

    @app.post("/api/recognize-currency")
    def recognize_currency_api() -> tuple[Response, int]:
        uploaded = request.files.get("image")
        if uploaded is None or not uploaded.filename:
            return _api_error(
                "MISSING_IMAGE",
                "Please provide an image file using multipart/form-data field 'image'.",
                400,
            )

        ext = Path(uploaded.filename).suffix.lower()
        if ext not in REST_API_EXTENSIONS:
            return _api_error(
                "UNSUPPORTED_FORMAT",
                f"Unsupported image format '{ext or 'unknown'}'. Supported formats: JPG, JPEG, PNG.",
                400,
            )

        prompt_mode = (request.form.get("prompt_mode") or base_config.prompt_mode).strip().lower()
        if prompt_mode not in VALID_PROMPT_MODES:
            return _api_error(
                "INVALID_PROMPT_MODE",
                f"Invalid prompt_mode '{prompt_mode}'. Allowed: {', '.join(sorted(VALID_PROMPT_MODES))}.",
                400,
            )

        raw_bytes = uploaded.read()
        if not raw_bytes:
            return _api_error("INVALID_IMAGE", "Please provide a valid image.", 400)
        if len(raw_bytes) > MAX_UPLOAD_BYTES:
            limit_mb = MAX_UPLOAD_BYTES // (1024 * 1024)
            return _api_error(
                "FILE_TOO_LARGE",
                f"Uploaded file exceeds the {limit_mb} MB limit.",
                413,
            )

        try:
            result = _run_recognition(
                raw_bytes=raw_bytes,
                filename=uploaded.filename,
                prompt_mode=prompt_mode,
                base_config=base_config,
                shared_service=shared_service,
                injected_service=service is not None,
            )
        except Exception:
            return _api_error(
                "INTERNAL_SERVER_ERROR",
                "An unexpected error occurred while recognizing currency.",
                500,
            )

        if result.status in ("ok", "partial"):
            return (
                jsonify(
                    _format_rest_success(
                        result.counts,
                        unsupported_items=result.unsupported_items if result.status == "partial" else None,
                        warnings=result.warnings if result.status == "partial" else None,
                    )
                ),
                200,
            )

        if result.status == "validation_error":
            if "unsupported image file type" in result.message.lower():
                return _api_error("UNSUPPORTED_FORMAT", result.message, 400)
            return _api_error("INVALID_IMAGE", result.message or "Please provide a valid image.", 400)

        if result.status == "unclear":
            return _api_error("UNCLEAR_IMAGE", result.message, 422)

        if result.status == "unsupported":
            return _api_error("UNSUPPORTED_DENOMINATION", result.message, 422)

        if result.status == "invalid_response":
            return _api_error("INVALID_MODEL_RESPONSE", result.message, 502)

        if result.status == "ollama_error":
            if result.error_code == "ollama_connection_error":
                return _api_error("OLLAMA_UNAVAILABLE", result.message, 503)
            if result.error_code == "model_not_found":
                return _api_error("MODEL_NOT_FOUND", result.message, 503)
            if result.error_code == "ollama_timeout":
                return _api_error("OLLAMA_TIMEOUT", result.message, 504)
            return _api_error("RECOGNITION_FAILED", result.message, 502)

        return _api_error("RECOGNITION_FAILED", result.message or "Currency recognition failed.", 500)

    @app.errorhandler(413)
    def file_too_large(_err: object) -> tuple[Response, int]:
        limit_mb = MAX_UPLOAD_BYTES // (1024 * 1024)
        if request.path == "/api/recognize-currency":
            return _api_error(
                "FILE_TOO_LARGE",
                f"Uploaded file exceeds the {limit_mb} MB limit.",
                413,
            )
        return jsonify(
            {
                "status": "validation_error",
                "error_code": "file_too_large",
                "message": f"Uploaded file exceeds the {limit_mb} MB limit.",
                "counts": {str(d): 0 for d in SUPPORTED_DENOMINATIONS},
                "total_amount": 0,
                "total_notes": 0,
            }
        ), 413

    @app.errorhandler(404)
    def not_found(err: HTTPException) -> tuple[Response, int]:
        if request.path.startswith("/api/"):
            return _api_error("NOT_FOUND", f"API endpoint '{request.path}' was not found.", 404)
        return jsonify({"error": "Not found"}), 404

    @app.errorhandler(405)
    def method_not_allowed(_err: HTTPException) -> tuple[Response, int]:
        if request.path.startswith("/api/"):
            return _api_error(
                "METHOD_NOT_ALLOWED",
                f"HTTP method '{request.method}' is not allowed for '{request.path}'.",
                405,
            )
        return jsonify({"error": "Method not allowed"}), 405

    @app.errorhandler(500)
    def internal_error(_err: object) -> tuple[Response, int]:
        if request.path == "/api/recognize-currency":
            return _api_error(
                "INTERNAL_SERVER_ERROR",
                "An unexpected internal server error occurred.",
                500,
            )
        return jsonify({"error": "Internal server error"}), 500

    return app


def main() -> None:
    host = os.environ.get("CURRENCY_UI_HOST", "127.0.0.1")
    port = int(os.environ.get("CURRENCY_UI_PORT", "5000"))
    app = create_app()
    print(f"Starting AccessPath offline currency UI at http://{host}:{port}")
    app.run(host=host, port=port, debug=False, threaded=True)


if __name__ == "__main__":
    main()
