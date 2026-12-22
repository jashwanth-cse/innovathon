package org.accesspath.prototype

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Matrix
import android.graphics.Bitmap
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.speech.tts.TextToSpeech
import android.speech.RecognizerIntent
import android.content.Intent
import android.speech.tts.UtteranceProgressListener
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.Camera
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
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
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt
import org.json.JSONObject

class VisionHarnessActivity : ComponentActivity(), SensorEventListener {
    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(AppLanguage.localized(newBase))
    private fun speakLocalized(message: String, id: String) {
        if (voice.setLanguage(java.util.Locale.forLanguageTag(AppLanguage.selected(this).speechTag)) >= 0)
            voice.speak(message, TextToSpeech.QUEUE_FLUSH, null, id)
        else cloudObservation = getString(R.string.speech_unavailable)
    }
    private val executor = Executors.newSingleThreadExecutor()
    private val cloudExecutor = Executors.newSingleThreadExecutor()
    private val deviceApi by lazy { DeviceApi(this) }
    private lateinit var voice: TextToSpeech
    private var cloudEnabled by mutableStateOf(false)
    private val cloudBusy = AtomicBoolean(false)
    @Volatile private var pendingQuestion: String? = null
    private val voiceQuestion = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { response ->
        val heard = response.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
        if (!heard.isNullOrBlank()) {
            pendingQuestion = heard.take(180)
            lastCloudAt = 0L
            cloudObservation = heard
        }
    }
    private fun listenToQuestion() {
        voice.stop()
        try {
            voiceQuestion.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, AppLanguage.selected(this@VisionHarnessActivity).speechTag)
            })
        } catch (_: Exception) { cloudObservation = getString(R.string.speech_unavailable) }
    }
    @Volatile private var lastCloudAt = 0L
    @Volatile private var cloudSlow = false
    private var lastAnnouncement = ""
    private var lastAnnouncementAt = 0L
    @Volatile private var lastCloudSpeechFrameAt = 0L
    private var cloudObservation by mutableStateOf("Cloud vision off")
    private val autoTorch = AutoTorchController()
    @Volatile private var torchPending = false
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
    private var lastQualityNoticeAt = 0L
    private var poorFrames = 0
    private var camera: Camera? = null
    private val exposureController = AdaptiveExposureController()
    @Volatile private var exposurePending = false
    private var lastMetadataLoggedAt = 0L
    private var captureFramesSinceLog = 0
    @Volatile private var lastAeState: Int? = null
    private lateinit var sensors: SensorManager
    @Volatile private var angularSpeed = 0.0
    private var torchOn by mutableStateOf(false)
    private var torchAvailable by mutableStateOf(false)
    private var lowLightBoostSupported = false
    private var cameraQualityIssue by mutableStateOf<String?>(null)

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_GYROSCOPE) {
            val radians = sqrt(event.values.sumOf { (it * it).toDouble() })
            angularSpeed = Math.toDegrees(radians)
        }
    }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    override fun onStart() {
        super.onStart()
        sensors = getSystemService(SENSOR_SERVICE) as SensorManager
        sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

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
                            Button(onClick = { stopCamera(); finish() }, modifier = Modifier.heightIn(min = 56.dp)) { Text("‹") }
                            Text(when(AppLanguage.selected(this@VisionHarnessActivity)) { AppLanguage.TAMIL -> if (target == "All") "சுற்றுப்புறம்" else "${GuidanceLanguage.objectName(target, AppLanguage.TAMIL)} தேடல்"; AppLanguage.HINDI -> if (target == "All") "आसपास देखें" else "${GuidanceLanguage.objectName(target, AppLanguage.HINDI)} खोजें"; else -> if (target == "All") "EXPLORE" else "FIND ${target.uppercase()}" }, color = AccessPathColors.primary, style = MaterialTheme.typography.h6)
                            Text(when(AppLanguage.selected(this@VisionHarnessActivity)) { AppLanguage.TAMIL -> if (cloudEnabled) "கவனிக்கிறது" else "காட்சி உதவி நிறுத்தப்பட்டுள்ளது"; AppLanguage.HINDI -> if (cloudEnabled) "देखा जा रहा है" else "दृश्य सहायता रुकी है"; else -> if (cloudEnabled) "Observing" else "Visual assistance paused" }, color = AccessPathColors.text)
                        }
                    }
                    Card(backgroundColor = Color(0xF2FFFFFF), shape = RoundedCornerShape(22.dp), modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).fillMaxWidth()) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(cloudObservation, color = AccessPathColors.text, style = MaterialTheme.typography.h6)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(onClick = {
                                    cloudEnabled = !cloudEnabled && getSharedPreferences("accesspath_preferences", MODE_PRIVATE).getBoolean("cloud_vision_consent", false)
                                    cloudObservation = if (cloudEnabled) "Observing…" else "Visual assistance paused"
                                }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(when(AppLanguage.selected(this@VisionHarnessActivity)) { AppLanguage.TAMIL -> if (cloudEnabled) "இடைநிறுத்து" else "தொடர்"; AppLanguage.HINDI -> if (cloudEnabled) "रोकें" else "जारी रखें"; else -> if (cloudEnabled) "Pause" else "Resume" }) }
                                Button(onClick = { listenToQuestion() }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(when(AppLanguage.selected(this@VisionHarnessActivity)) { AppLanguage.TAMIL -> "கேளுங்கள்"; AppLanguage.HINDI -> "पूछें"; else -> "Ask" }) }
                                Button(onClick = { stopCamera(); finish() }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(when(AppLanguage.selected(this@VisionHarnessActivity)) { AppLanguage.TAMIL -> "முடி"; AppLanguage.HINDI -> "बंद करें"; else -> "Stop" }) }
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
                    Button(onClick = { cloudEnabled = !cloudEnabled; cloudObservation = if (cloudEnabled) "Cloud vision on: sampled images go directly to Gemini." else "Cloud vision off" }) {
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
                if (assets.list("")?.contains("efficientdet_lite0_int8.tflite") == true) {
                val options = ObjectDetector.ObjectDetectorOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath("efficientdet_lite0_int8.tflite").build())
                    .setRunningMode(RunningMode.IMAGE)
                    .setScoreThreshold(VisionLogic.scoreThreshold)
                    .setMaxResults(10)
                    .build()
                detector = ObjectDetector.createFromOptions(this, options)
                }
                val selectedInfo = provider.getCameraInfo(CameraSelector.DEFAULT_BACK_CAMERA)
                val camera2Info = Camera2CameraInfo.from(selectedInfo)
                val afModes = camera2Info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: intArrayOf()
                val aeModes = camera2Info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES) ?: intArrayOf()
                val lowLightMode = if (Build.VERSION.SDK_INT >= 35) CaptureRequest.CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY else -1
                lowLightBoostSupported = Build.VERSION.SDK_INT >= 35 && aeModes.contains(lowLightMode)
                Log.i("AccessPathCamera", "cameraId=${camera2Info.cameraId} afContinuous=${afModes.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)} lowLightBoostSupported=$lowLightBoostSupported")
                val previewBuilder = Preview.Builder()
                val interop = Camera2Interop.Extender(previewBuilder)
                if (afModes.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)) {
                    interop.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                }
                interop.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
                interop.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, if (lowLightBoostSupported) lowLightMode else CaptureRequest.CONTROL_AE_MODE_ON)
                interop.setSessionCaptureCallback(object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                        lastAeState = result.get(CaptureResult.CONTROL_AE_STATE)
                        val now = SystemClock.uptimeMillis()
                        captureFramesSinceLog++
                        if (now - lastMetadataLoggedAt < 3_000) return
                        val captureFps = if (lastMetadataLoggedAt > 0) captureFramesSinceLog * 1000 / (now - lastMetadataLoggedAt) else 0
                        lastMetadataLoggedAt = now
                        captureFramesSinceLog = 0
                        Log.i("AccessPathCamera", "captureFps=$captureFps ae=${result.get(CaptureResult.CONTROL_AE_STATE)} af=${result.get(CaptureResult.CONTROL_AF_STATE)} awb=${result.get(CaptureResult.CONTROL_AWB_STATE)} iso=${result.get(CaptureResult.SENSOR_SENSITIVITY)} shutterNs=${result.get(CaptureResult.SENSOR_EXPOSURE_TIME)}")
                    }
                })
                val preview = previewBuilder.build().also { it.surfaceProvider = view.surfaceProvider }
                val resolution = ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(android.util.Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(resolution)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(executor) { image ->
                    try {
                        val y = image.planes[0]
                        val quality = AdaptiveVisionEngine.analyze(y.buffer, image.width, image.height, y.rowStride, y.pixelStride, angularSpeed)
                        val capturedAt = SystemClock.uptimeMillis()
                        maybeAdjustExposure(quality, capturedAt)
                        maybeAdjustTorch(quality, capturedAt)
                        poorFrames = if (quality.issue == null) 0 else poorFrames + 1
                        if (poorFrames >= 2 && consumer && cloudEnabled && quality.angularSpeedDegreesPerSecond <= 25.0 && capturedAt - lastQualityNoticeAt > 12_000) {
                            lastQualityNoticeAt = capturedAt
                            runOnUiThread {
                                cameraQualityIssue = quality.issue
                                cloudObservation = GuidanceLanguage.cameraIssue(quality.issue ?: "Camera view unclear.", AppLanguage.selected(this@VisionHarnessActivity))
                                speakLocalized(cloudObservation, "quality-warning")
                            }
                        } else if (quality.issue == null && cameraQualityIssue != null) runOnUiThread { cameraQualityIssue = null }
                        val raw = image.toBitmap()
                        try {
                            val rotation = image.imageInfo.rotationDegrees
                            val bitmap = if (rotation == 0) raw else android.graphics.Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
                            try {
                                if (poorFrames < 2) maybeSendCloudFrame(bitmap)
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
                                    Log.i("AccessPathCamera", "analysis=${image.width}x${image.height} format=${image.format} yRowStride=${y.rowStride} yPixelStride=${y.pixelStride} rotation=$rotation mean=${quality.meanLuma.toInt()} dark=${"%.3f".format(quality.darkFraction)} clip=${"%.3f".format(quality.clippedFraction)} contrast=${quality.contrast} lapVar=${quality.laplacianVariance.toInt()} gyroDps=${quality.angularSpeedDegreesPerSecond.toInt()}")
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
                camera = provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                torchAvailable = camera?.cameraInfo?.hasFlashUnit() == true
                Log.i("AccessPathCamera", "exposureRange=${camera?.cameraInfo?.exposureState?.exposureCompensationRange} exposureStep=${camera?.cameraInfo?.exposureState?.exposureCompensationStep}")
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

    private fun maybeAdjustExposure(quality: FrameQuality, now: Long) {
        val active = camera ?: return
        if (exposurePending || quality.angularSpeedDegreesPerSecond > 10.0) return
        if (lastAeState != CaptureResult.CONTROL_AE_STATE_CONVERGED) return
        val state = active.cameraInfo.exposureState
        if (!state.isExposureCompensationSupported) return
        val range = state.exposureCompensationRange
        val next = exposureController.nextIndex(quality, state.exposureCompensationIndex, range.lower, range.upper, state.exposureCompensationStep.toDouble(), now) ?: return
        exposurePending = true
        val future = active.cameraControl.setExposureCompensationIndex(next)
        future.addListener({
            try { future.get(); Log.i("AccessPathCamera", "evIndex=$next") }
            catch (error: Exception) { Log.w("AccessPathCamera", "exposureAdjustmentFailed=${error.javaClass.simpleName}") }
            exposurePending = false
        }, ContextCompat.getMainExecutor(this))
    }

    private fun stopCamera() {
        cloudEnabled = false
        running = false
        opening = false
        cameraProvider?.unbindAll()
        cameraProvider = null
        camera?.cameraControl?.enableTorch(false)
        camera = null
        torchOn = false
        torchPending = false
        autoTorch.reset()
        cameraQualityIssue = null
        detector?.close()
        detector = null
        detections = emptyList()
        message = "Camera stopped"
    }

    override fun onStop() { sensors.unregisterListener(this); stopCamera(); super.onStop() }
    private fun toggleTorch() {
        val active = camera ?: return
        if (!torchAvailable) return
        val next = !torchOn
        active.cameraControl.enableTorch(next).addListener({ torchOn = next }, ContextCompat.getMainExecutor(this))
    }

    private fun maybeAdjustTorch(quality: FrameQuality, now: Long) {
        if (!consumer || !torchAvailable || torchPending || quality.angularSpeedDegreesPerSecond > 15.0) return
        val active = camera ?: return
        val next = autoTorch.next(quality, torchOn, now) ?: return
        torchPending = true
        val future = active.cameraControl.enableTorch(next)
        future.addListener({
            try { future.get(); torchOn = next; Log.i("AccessPathCamera", "autoTorch=$next") }
            catch (error: Exception) { Log.w("AccessPathCamera", "autoTorchFailed=${error.javaClass.simpleName}") }
            torchPending = false
        }, ContextCompat.getMainExecutor(this))
    }

    private fun maybeSendCloudFrame(bitmap: Bitmap) {
        val now = SystemClock.uptimeMillis()
        if (!cloudEnabled || (pendingQuestion == null && now - lastCloudAt < 2500L) || !cloudBusy.compareAndSet(false, true)) return
        lastCloudAt = now
        if (!deviceApi.hasKey("gemini")) {
            cloudBusy.set(false)
            lastCloudAt = now + 30_000L
            runOnUiThread { cloudObservation = "Add a Gemini key in Settings to enable descriptions." }
            return
        }
        val sampledTarget = target
        val sampledQuestion = pendingQuestion
        pendingQuestion = null
        val frame = try { bitmap.copy(Bitmap.Config.ARGB_8888, false) } catch (_: Exception) { null }
        if (frame == null) { cloudBusy.set(false); return }
        cloudExecutor.execute {
            val observation = try {
                val maxEdge = maxOf(frame.width, frame.height)
                val scale = minOf(1f, (if (cloudSlow) 720f else 1280f) / maxEdge)
                val sample = if (scale == 1f) frame else Bitmap.createScaledBitmap(frame, (frame.width * scale).toInt().coerceAtLeast(1), (frame.height * scale).toInt().coerceAtLeast(1), true)
                var bytes = try { ByteArrayOutputStream().use { stream -> sample.compress(Bitmap.CompressFormat.JPEG, if (cloudSlow) 85 else 88, stream); stream.toByteArray() } }
                    finally { if (sample !== frame) sample.recycle() }
                var sentWidth = (frame.width * scale).toInt()
                var sentHeight = (frame.height * scale).toInt()
                var sentQuality = if (cloudSlow) 85 else 88
                if (bytes.size > 900_000) {
                    val smallerScale = minOf(1f, 960f / maxEdge)
                    val smaller = Bitmap.createScaledBitmap(frame, (frame.width * smallerScale).toInt().coerceAtLeast(1), (frame.height * smallerScale).toInt().coerceAtLeast(1), true)
                    bytes = try { ByteArrayOutputStream().use { stream -> smaller.compress(Bitmap.CompressFormat.JPEG, 85, stream); stream.toByteArray() } }
                        finally { if (smaller !== frame) smaller.recycle() }
                    sentWidth = (frame.width * smallerScale).toInt()
                    sentHeight = (frame.height * smallerScale).toInt()
                    sentQuality = 85
                }
                Log.i("AccessPathCloud", "jpegWidth=$sentWidth jpegHeight=$sentHeight jpegBytes=${bytes.size} quality=$sentQuality")
                if (bytes.size > 900_000) throw IllegalStateException("Image too large")
                JSONObject().put("speech", deviceApi.describe(bytes, sampledTarget, sampledQuestion))
            } catch (error: Exception) {
                if (error is ApiHttpException && error.statusCode == 429) lastCloudAt = SystemClock.uptimeMillis() + 30_000L
                Log.w("AccessPathCloud", "visionRequestFailed=${error.javaClass.simpleName}")
                null
            } finally { frame.recycle() }
            runOnUiThread {
                cloudBusy.set(false)
                val elapsed = SystemClock.uptimeMillis() - now
                cloudSlow = elapsed > 8_000L
                Log.i("AccessPathCloud", "visionResponseMs=$elapsed accepted=${elapsed < 12000L && running && cloudEnabled}")
                if (running && cloudEnabled && elapsed < 12000L) {
                    val spoken = observation?.optString("speech")?.takeIf { it.isNotBlank() }
                    if (spoken != null) cloudObservation = spoken
                    if (spoken == null) {
                        cloudObservation = "Waiting for a fresh scene description…"
                    } else if (spoken != lastAnnouncement && SystemClock.uptimeMillis() - lastAnnouncementAt > 6000L) {
                        lastCloudSpeechFrameAt = now
                        speakLocalized(spoken, "cloud-observation")
                        lastAnnouncement = spoken
                        lastAnnouncementAt = SystemClock.uptimeMillis()
                    }
                }
            }
        }
    }

    override fun onDestroy() { stopCamera(); executor.shutdown(); cloudExecutor.shutdown(); voice.stop(); voice.shutdown(); super.onDestroy() }
}
