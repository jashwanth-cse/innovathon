package org.accesspath.prototype

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Matrix
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.util.Base64
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.Card
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import java.util.concurrent.Executors
import java.net.HttpURLConnection
import java.net.URL
import java.io.ByteArrayOutputStream
import org.json.JSONObject

class VisionHarnessActivity : ComponentActivity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val cloudExecutor = Executors.newSingleThreadExecutor()
    private lateinit var voice: TextToSpeech
    private var cloudEnabled by mutableStateOf(false)
    private var cloudBusy = false
    private var lastCloudAt = 0L
    private var lastAnnouncement = ""
    private var lastAnnouncementAt = 0L
    private var lastCloudErrorAt = 0L
    @Volatile private var lastCloudSpeechFrameAt = 0L
    private var cloudObservation by mutableStateOf("Cloud vision off")
    private var consumer = false
    private var cameraProvider: ProcessCameraProvider? = null
    private var opening = false
    private var detector: ObjectDetector? = null
    private var running by mutableStateOf(false)
    private var message by mutableStateOf("Camera stopped")
    private var detections by mutableStateOf(emptyList<VisionDetection>())
    private var target by mutableStateOf("All")
    private var frameWidth by mutableIntStateOf(1)
    private var frameHeight by mutableIntStateOf(1)
    private var measuredFrames by mutableIntStateOf(0)
    private var lastInferenceMs by mutableLongStateOf(0L)
    private var firstFrameMs by mutableLongStateOf(0L)
    private var lastFrameMs by mutableLongStateOf(0L)
    private var inferenceSamples by mutableStateOf(emptyList<Long>())
    private var tally by mutableStateOf(TrialTally())
    private var lastLoggedAt = 0L

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) running = true else message = "Camera permission denied. Open camera again to retry."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        voice = TextToSpeech(this) { }
        voice.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {
                if (utteranceId == "cloud-observation" && lastCloudSpeechFrameAt > 0L) {
                    Log.i("AccessPathCloud", "cameraToAudioStartMs=${SystemClock.uptimeMillis() - lastCloudSpeechFrameAt}")
                }
            }
            override fun onDone(utteranceId: String) = Unit
            @Deprecated("Deprecated in Java") override fun onError(utteranceId: String) = Unit
        })
        consumer = intent.getBooleanExtra("consumer", false)
        target = intent.getStringExtra("target")?.takeIf { it in VisionLogic.targets } ?: "All"
        if (consumer) cloudObservation = "Visual assistance needs camera consent in Settings."
        if (consumer && getSharedPreferences("accesspath_preferences", MODE_PRIVATE).getBoolean("cloud_vision_consent", false)) {
            cloudEnabled = true
            cloudObservation = if (target == "All") "Observing…" else "Looking for $target…"
        }
        if (intent.getBooleanExtra("autoStart", false)) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) running = true
            else permission.launch(Manifest.permission.CAMERA)
        }
        setContent {
            val context = LocalContext.current
            if (consumer) {
                AccessPathTheme {
                Box(Modifier.fillMaxSize().background(AccessPathColors.background)) {
                    AndroidView(factory = { PreviewView(it).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }, update = { view ->
                        if (running && cameraProvider == null && !opening) startCamera(view)
                    }, modifier = Modifier.fillMaxSize())
                    Card(backgroundColor = Color(0xECFFFFFF), shape = RoundedCornerShape(22.dp), modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(16.dp).fillMaxWidth()) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(if (target == "All") "EXPLORE" else "FIND ${target.uppercase()}", color = AccessPathColors.primary, style = MaterialTheme.typography.h6)
                            Text(if (cloudEnabled) "Observing" else "Visual assistance paused", color = AccessPathColors.text)
                        }
                    }
                    Card(backgroundColor = Color(0xF2FFFFFF), shape = RoundedCornerShape(22.dp), modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).fillMaxWidth()) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(cloudObservation, color = AccessPathColors.text, style = MaterialTheme.typography.h6)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(onClick = {
                                    cloudEnabled = !cloudEnabled && getSharedPreferences("accesspath_preferences", MODE_PRIVATE).getBoolean("cloud_vision_consent", false)
                                    cloudObservation = if (cloudEnabled) "Observing…" else "Visual assistance paused"
                                }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(if (cloudEnabled) "Pause" else "Resume") }
                                Button(onClick = { stopCamera(); finish() }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text("Stop") }
                            }
                        }
                    }
                }
                }
                return@setContent
            }
            MaterialTheme {
                Column(Modifier.fillMaxSize().padding(16.dp)) {
                    Text("M01 vision harness", style = MaterialTheme.typography.h5)
                    Text("Stationary supervised test only. Detections do not establish a clear path or distance.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) running = true
                            else permission.launch(Manifest.permission.CAMERA)
                        }, enabled = !running) { Text("Start camera") }
                        Button(onClick = { stopCamera() }, enabled = running) { Text("Stop camera") }
                    }
                    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
                    Text(message)
                    Text("Target: $target")
                    Button(onClick = { cloudEnabled = !cloudEnabled; cloudObservation = if (cloudEnabled) "Cloud vision on: sampled camera frames leave this phone for Gemini through the local computer proxy." else "Cloud vision off" }) {
                        Text(if (cloudEnabled) "Stop cloud vision" else "Enable cloud vision (sends sampled images)")
                    }
                    Text(cloudObservation)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        VisionLogic.targets.forEach { item ->
                            if (item == "All" || item == "chair" || item == "bottle") {
                                Button(onClick = { target = item }) { Text(item) }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        VisionLogic.targets.filter { it != "All" && it != "chair" && it != "bottle" }.forEach { item ->
                            Button(onClick = { target = item }) { Text(item) }
                        }
                    }
                    val sortedSamples = inferenceSamples.sorted()
                    val p50 = if (sortedSamples.isEmpty()) "—" else sortedSamples[(sortedSamples.size * 0.50).toInt().coerceAtMost(sortedSamples.lastIndex)].toString()
                    val p95 = if (sortedSamples.isEmpty()) "—" else sortedSamples[(sortedSamples.size * 0.95).toInt().coerceAtMost(sortedSamples.lastIndex)].toString()
                    val fps = if (lastFrameMs > firstFrameMs) (measuredFrames - 1) * 1000f / (lastFrameMs - firstFrameMs) else 0f
                    Text("Frames: $measuredFrames; measured after 20 warmup: ${inferenceSamples.size}; inference p50/p95: $p50/$p95 ms; processed FPS: ${"%.1f".format(fps)}")
                    val shown = VisionLogic.visible(detections, target, SystemClock.uptimeMillis())
                    Text(if (shown.isEmpty()) "No current supported observation. This does not mean the area is clear." else shown.joinToString { "${it.label}, ${VisionLogic.horizontalPosition(it.box)}, ${(it.confidence * 100).toInt()} percent" })
                    Text("Human trial tally: ${tally.summary()}")
                    Text("Select a target, then judge each presentation. Counts are manual and reset when this screen closes.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { tally = tally.hit(target) }, enabled = target != "All") { Text("Correct") }
                        Button(onClick = { tally = tally.miss(target) }, enabled = target != "All") { Text("Miss") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { tally = tally.negativeFalse() }) { Text("False detection") }
                        Button(onClick = { tally = tally.negativeCorrect() }) { Text("Correct negative") }
                    }
                    Button(onClick = { tally = TrialTally() }) { Text("Reset trial tally") }
                    Box(Modifier.fillMaxWidth().height(320.dp)) {
                        AndroidView(factory = { PreviewView(it).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }, update = { view ->
                            if (running && cameraProvider == null && !opening) startCamera(view)
                        }, modifier = Modifier.fillMaxSize())
                        Canvas(Modifier.fillMaxSize()) {
                            shown.forEach { detection ->
                                val b = VisionLogic.previewBox(detection.box, frameWidth, frameHeight, size.width, size.height)
                                drawRect(
                                    color = AccessPathColors.warning,
                                    topLeft = androidx.compose.ui.geometry.Offset(b.left, b.top),
                                    size = androidx.compose.ui.geometry.Size(b.width, b.height),
                                    style = Stroke(width = 4.dp.toPx())
                                )
                            }
                        }
                    }
                    }
                }
            }
        }
    }

    private fun startCamera(view: PreviewView) {
        opening = true
        message = "Opening camera"
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                if (!running) { opening = false; return@addListener }
                val provider = future.get()
                val options = ObjectDetector.ObjectDetectorOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath("efficientdet_lite0_int8.tflite").build())
                    .setRunningMode(RunningMode.IMAGE)
                    .setScoreThreshold(VisionLogic.scoreThreshold)
                    .setMaxResults(10)
                    .build()
                detector = ObjectDetector.createFromOptions(this, options)
                val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(executor) { image ->
                    try {
                        val raw = image.toBitmap()
                        try {
                            val rotation = image.imageInfo.rotationDegrees
                            val bitmap = if (rotation == 0) raw else android.graphics.Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
                            try {
                                maybeSendCloudFrame(bitmap)
                                val started = SystemClock.uptimeMillis()
                                val result = detector?.detect(BitmapImageBuilder(bitmap).build())
                                val now = SystemClock.uptimeMillis()
                                val values = result?.detections()?.mapNotNull { d ->
                                    val c = d.categories().firstOrNull() ?: return@mapNotNull null
                                    val r = d.boundingBox()
                                    VisionDetection(c.categoryName(), c.score(), VisionBox(
                                        (r.left / bitmap.width).coerceIn(0f, 1f),
                                        (r.top / bitmap.height).coerceIn(0f, 1f),
                                        (r.right / bitmap.width).coerceIn(0f, 1f),
                                        (r.bottom / bitmap.height).coerceIn(0f, 1f)
                                    ), now)
                                } ?: emptyList()
                                if (now - lastLoggedAt >= 1_000L) {
                                    val supported = VisionLogic.visible(values, "All", now)
                                    val labels = if (supported.isEmpty()) "none" else supported.joinToString(",") { "${it.label}:${(it.confidence * 100).toInt()}" }
                                    Log.i("AccessPathM01", "timeMs=$now labels=$labels inferenceMs=${now - started}")
                                    lastLoggedAt = now
                                }
                                runOnUiThread {
                                    if (running) {
                                        frameWidth = bitmap.width
                                        frameHeight = bitmap.height
                                        detections = values
                                        measuredFrames += 1
                                        lastInferenceMs = now - started
                                        if (firstFrameMs == 0L) firstFrameMs = now
                                        lastFrameMs = now
                                        if (measuredFrames > 20) inferenceSamples = (inferenceSamples + lastInferenceMs).takeLast(120)
                                    }
                                }
                            } finally { if (bitmap !== raw) bitmap.recycle() }
                        } finally { raw.recycle() }
                    } catch (e: Exception) {
                        runOnUiThread { message = "Analysis unavailable: ${e.javaClass.simpleName}" }
                    } finally { image.close() }
                }
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                cameraProvider = provider
                opening = false
                message = "Camera running; observations are unverified"
            } catch (e: Exception) {
                opening = false
                running = false
                message = "Camera unavailable: ${e.javaClass.simpleName}"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun stopCamera() {
        cloudEnabled = false
        running = false
        opening = false
        cameraProvider?.unbindAll()
        cameraProvider = null
        detector?.close()
        detector = null
        detections = emptyList()
        message = "Camera stopped"
    }

    override fun onStop() { stopCamera(); super.onStop() }
    private fun maybeSendCloudFrame(bitmap: Bitmap) {
        val now = SystemClock.uptimeMillis()
        if (!cloudEnabled || cloudBusy || now - lastCloudAt < 5000L) return
        lastCloudAt = now
        cloudBusy = true
        val sampledTarget = target
        val sample = Bitmap.createScaledBitmap(bitmap, 480, (bitmap.height * 480f / bitmap.width).toInt().coerceAtLeast(1), true)
        val bytes = ByteArrayOutputStream().use { stream -> sample.compress(Bitmap.CompressFormat.JPEG, 60, stream); stream.toByteArray() }
        sample.recycle()
        cloudExecutor.execute {
            val observation = try {
                val connection = (URL("http://127.0.0.1:8765/vision").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; doOutput = true; connectTimeout = 4000; readTimeout = 15000
                    setRequestProperty("Content-Type", "application/json")
                }
                try {
                    val request = JSONObject().put("target", sampledTarget).put("image", Base64.encodeToString(bytes, Base64.NO_WRAP))
                    connection.outputStream.use { it.write(request.toString().toByteArray()) }
                    if (connection.responseCode !in 200..299) throw IllegalStateException("Cloud service error")
                    JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                } finally { connection.disconnect() }
            } catch (_: Exception) { null }
            runOnUiThread {
                cloudBusy = false
                if (running && cloudEnabled && SystemClock.uptimeMillis() - now < 20000L) {
                    val spoken = observation?.optString("speech")?.takeIf { it.isNotBlank() }
                    cloudObservation = spoken ?: "Visual assistance reconnecting. Camera preview remains active."
                    if (spoken == null) {
                        lastCloudAt = SystemClock.uptimeMillis() + 10000L
                        if (SystemClock.uptimeMillis() - lastCloudErrorAt > 30000L) {
                            voice.speak("Visual assistance unavailable. Retrying.", TextToSpeech.QUEUE_FLUSH, null, "cloud-error")
                            lastCloudErrorAt = SystemClock.uptimeMillis()
                        }
                    } else if (spoken != lastAnnouncement && SystemClock.uptimeMillis() - lastAnnouncementAt > 6000L) {
                        lastCloudSpeechFrameAt = now
                        voice.speak(spoken, TextToSpeech.QUEUE_FLUSH, null, "cloud-observation")
                        lastAnnouncement = spoken
                        lastAnnouncementAt = SystemClock.uptimeMillis()
                    }
                }
            }
        }
    }

    override fun onDestroy() { stopCamera(); executor.shutdown(); cloudExecutor.shutdown(); voice.stop(); voice.shutdown(); super.onDestroy() }
}
