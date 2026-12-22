package org.accesspath.prototype

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import java.io.IOException
import java.io.ByteArrayOutputStream
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.Executors

/** Sends only the one image selected for a requested scan; frames are never persisted. */
class CurrencyScanActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(AppLanguage.localized(newBase))
    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private val networkExecutor = Executors.newSingleThreadExecutor()
    private var cameraProvider: ProcessCameraProvider? = null
    private var capture: ImageCapture? = null
    private var previewView: PreviewView? = null
    private var active = true
    private var phase by mutableStateOf("Opening camera…")
    private var result by mutableStateOf<CurrencyResult?>(null)
    private var speaking by mutableStateOf(false)
    @Volatile private var requestInFlight = false
    @Volatile private var captureInFlight = false
    private var scanStartedAt = 0L
    private var goodFrames = 0
    @Volatile private var scanGeneration = 0
    private var scanAttempts = 0
    private var lastQualityNoticeAt = 0L
    private var lastSpoken = ""
    private lateinit var tts: TextToSpeech
    private var ttsReady = false
    private val settings by lazy { getSharedPreferences("accesspath_preferences", MODE_PRIVATE) }
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCamera() else { phase = "Camera permission is needed to count notes."; say(phase) }
    }
    private val voice = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { response ->
        val phrase = response.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.lowercase().orEmpty()
        when {
            listOf("repeat", "மீண்டும் சொல்", "दोहराओ").any { it in phrase } -> if (lastSpoken.isNotBlank()) say(lastSpoken)
            listOf("rescan", "scan again", "count", "identify", "மீண்டும்", "படமெடு", "फिर", "स्कैन").any { it in phrase } -> beginScan()
            listOf("home", "stop", "முகப்பு", "நிறுத்து", "मुखपृष्ठ", "रुको").any { it in phrase } -> finish()
            phrase.isNotBlank() -> say("Say rescan, repeat, or home.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(236, 254, 255)
        window.navigationBarColor = android.graphics.Color.rgb(236, 254, 255)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        tts = TextToSpeech(this) { code -> ttsReady = code == TextToSpeech.SUCCESS; if (ttsReady) say(getString(R.string.scan_position)) }
        setContent {
            AccessPathTheme {
                Box(Modifier.fillMaxSize().background(AccessPathColors.background)) {
                    val context = LocalContext.current
                    AndroidView(factory = {
                        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER; previewView = this }
                    }, modifier = Modifier.fillMaxSize())
                    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
                        Surface(shape = RoundedCornerShape(22.dp), elevation = 8.dp, color = AccessPathColors.card.copy(alpha = 0.96f)) {
                            Column(Modifier.fillMaxWidth().padding(18.dp)) {
                                Button(onClick = { finish() }, modifier = Modifier.heightIn(min = 56.dp)) { Text("‹") }
                                Text(getString(R.string.count_money), style = MaterialTheme.typography.h5, color = AccessPathColors.text)
                                Text(phase, color = AccessPathColors.muted)
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            result?.let { amount ->
                                Surface(shape = RoundedCornerShape(22.dp), elevation = 8.dp, color = AccessPathColors.card.copy(alpha = 0.96f)) {
                                    Column(Modifier.fillMaxWidth().padding(18.dp)) {
                                        Text(getString(R.string.scan_total), color = AccessPathColors.muted)
                                        Text("${if (amount.currency.equals("INR", true)) "₹" else amount.currency} ${amount.totalAmount}", style = MaterialTheme.typography.h4, color = AccessPathColors.primary)
                                        amount.notes.forEach { Text("${it.count} × ${it.denomination} = ${it.subtotal}", color = AccessPathColors.text) }
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Button(onClick = { listen() }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(getString(R.string.speak_command)) }
                                Button(onClick = { beginScan() }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(getString(R.string.rescan)) }
                                Button(onClick = { finish() }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(getString(R.string.home)) }
                            }
                        }
                    }
                }
            }
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else permission.launch(Manifest.permission.CAMERA)
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (!active) return@addListener
            try {
                val provider = future.get()
                val preview = Preview.Builder().build().also { useCase -> useCase.surfaceProvider = previewView?.surfaceProvider }
                val imageCapture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
                val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(cameraExecutor) { image ->
                    try {
                        if (active && !captureInFlight && !requestInFlight && SystemClock.uptimeMillis() - scanStartedAt > 3500) {
                            val y = image.planes[0]
                            val q = AdaptiveVisionEngine.analyze(y.buffer, image.width, image.height, y.rowStride, y.pixelStride, 0.0)
                            val settled = SystemClock.uptimeMillis() - scanStartedAt > 6_000
                            val clear = q.issue == null && (q.laplacianVariance >= 8.0 || settled)
                            goodFrames = if (clear) goodFrames + 1 else 0
                            if (goodFrames >= 3) {
                                captureInFlight = true
                                runOnUiThread { captureOne() }
                            } else if (SystemClock.uptimeMillis() - scanStartedAt > 8000 && SystemClock.uptimeMillis() - lastQualityNoticeAt > 8_000) {
                                lastQualityNoticeAt = SystemClock.uptimeMillis()
                                runOnUiThread { phase = when { q.meanLuma < 55 -> "Move the notes into better light."; q.clippedFraction > 0.7 -> "Reduce glare on the notes."; else -> "Hold the phone steady and bring the notes into focus." }; say(phase) }
                            }
                        }
                    } catch (_: Exception) { } finally { image.close() }
                }
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture, analysis)
                cameraProvider = provider
                capture = imageCapture
                beginScan()
            } catch (_: Exception) { phase = "Camera could not open. Try again."; say(phase) }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun beginScan(retry: Boolean = false) {
        if (requestInFlight) { say("Please wait for this scan to finish."); return }
        if (captureInFlight) return
        if (!retry) scanAttempts = 0
        scanGeneration++
        result = null
        phase = getString(R.string.scan_position)
        goodFrames = 0
        captureInFlight = false
        scanStartedAt = SystemClock.uptimeMillis()
        say("Hold the notes flat in good light. Scanning now.")
    }

    private fun captureOne() {
        val selected = capture ?: run { captureInFlight = false; return }
        val generation = scanGeneration
        scanAttempts++
        phase = getString(R.string.scan_reading)
        selected.takePicture(cameraExecutor, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                try {
                    if (!active || generation != scanGeneration) return
                    val buffer = image.planes.firstOrNull()?.buffer ?: throw IOException("Empty camera image")
                    val raw = ByteArray(buffer.remaining()).also { buffer.get(it) }
                    val bytes = normalizeJpeg(raw, image.imageInfo.rotationDegrees)
                    if (bytes.size > 8_000_000) throw IOException("Image too large")
                    requestInFlight = true
                    networkExecutor.execute { sendImage(bytes, generation) }
                } catch (_: Exception) { runOnUiThread { phase = "Image unclear. Rescan the notes."; say(phase); captureInFlight = false } }
                finally { image.close() }
            }
            override fun onError(exception: ImageCaptureException) { runOnUiThread { phase = "Camera could not capture. Please rescan."; say(phase); captureInFlight = false } }
        })
    }

    private fun sendImage(bytes: ByteArray, generation: Int) {
        val outcome = try {
            val url = settings.getString("currency_base_url", CurrencyApi.DEFAULT_BASE_URL) ?: CurrencyApi.DEFAULT_BASE_URL
            val api = CurrencyApi(url)
            if (!api.health()) throw CurrencyServiceException("Currency service is unavailable. Please try again later.")
            Result.success(api.recognize(bytes))
        } catch (e: Exception) { Result.failure(e) }
        runOnUiThread {
            if (!active || generation != scanGeneration) return@runOnUiThread
            requestInFlight = false
            captureInFlight = false
            if (outcome.isSuccess) {
                result = outcome.getOrNull()
                phase = if (result?.totalNotes == 0) getString(R.string.scan_no_notes) else getString(R.string.scan_complete)
                result?.let { if (it.totalNotes == 0 && scanAttempts < 3) retryAfterAdjustment(generation)
                    else say(it.spoken(AppLanguage.selected(this))) }
            } else {
                phase = if (AppLanguage.selected(this) != AppLanguage.ENGLISH) getString(R.string.scan_unavailable) else when (val error = outcome.exceptionOrNull()) {
                    is UnknownHostException -> "Currency service is unreachable. Check the service URL and connection."
                    is SocketTimeoutException -> "The scan is taking too long. Please try again."
                    is CurrencyServiceException -> error.message ?: "Currency scan failed. Please try again."
                    else -> "Currency scan could not finish. Please try again."
                }
                if ((outcome.exceptionOrNull() as? CurrencyServiceException)?.retryable == true && scanAttempts < 3) retryAfterAdjustment(generation)
                else say(phase)
            }
        }
    }

    private fun normalizeJpeg(raw: ByteArray, rotation: Int): ByteArray {
        val bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: throw IOException("Image decode failed")
        val scale = minOf(1f, 1800f / maxOf(bitmap.width, bitmap.height))
        val resized = if (scale < 1f) Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true) else bitmap
        val upright = if (rotation != 0) Bitmap.createBitmap(resized, 0, 0, resized.width, resized.height, Matrix().apply { postRotate(rotation.toFloat()) }, true) else resized
        return try {
            val out = ByteArrayOutputStream()
            if (!upright.compress(Bitmap.CompressFormat.JPEG, 88, out)) throw IOException("Image encode failed")
            out.toByteArray()
        } finally {
            if (upright !== resized) upright.recycle()
            if (resized !== bitmap) resized.recycle()
            bitmap.recycle()
        }
    }

    private fun retryAfterAdjustment(generation: Int) {
        phase = "Adjust the notes and hold steady. Trying again…"
        say(phase)
        captureInFlight = false
        Handler(Looper.getMainLooper()).postDelayed({ if (active && scanGeneration == generation) beginScan(retry = true) }, 2_500)
    }

    private fun listen() {
        tts.stop()
        try { voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, AppLanguage.selected(this@CurrencyScanActivity).speechTag)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Say rescan, repeat, or home")
        }) } catch (_: Exception) { phase = "Speech control is unavailable. Use the buttons below." }
    }

    private fun say(message: String) {
        if (ttsReady && active) {
            if (tts.setLanguage(Locale.forLanguageTag(AppLanguage.selected(this).speechTag)) < 0) { phase = getString(R.string.speech_unavailable); return }
            tts.speak(message, TextToSpeech.QUEUE_FLUSH, null, "currency")
            lastSpoken = message
        }
    }

    override fun onDestroy() {
        active = false
        scanGeneration++
        cameraProvider?.unbindAll()
        cameraExecutor.shutdown()
        networkExecutor.shutdown()
        tts.stop(); tts.shutdown()
        super.onDestroy()
    }
}
