package org.accesspath.prototype

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Matrix
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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

class VisionHarnessActivity : ComponentActivity() {
    private val executor = Executors.newSingleThreadExecutor()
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
        target = intent.getStringExtra("target")?.takeIf { it in VisionLogic.targets } ?: "All"
        if (intent.getBooleanExtra("autoStart", false)) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) running = true
            else permission.launch(Manifest.permission.CAMERA)
        }
        setContent {
            val context = LocalContext.current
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
                                    color = Color.Yellow,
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
    override fun onDestroy() { stopCamera(); executor.shutdown(); super.onDestroy() }
}
