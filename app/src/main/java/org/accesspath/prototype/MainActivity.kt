package org.accesspath.prototype

import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.SystemClock
import android.os.Bundle
import android.view.View
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import org.json.JSONObject

private val deepTeal = AccessPathColors.primary
private val ink = AccessPathColors.text
private val pale = AccessPathColors.background
private val sky = AccessPathColors.soft

class MainActivity : ComponentActivity() {
    private lateinit var speech: TextToSpeech
    private var speechReady by mutableStateOf(false)
    private var speechStatus by mutableStateOf("")
    private var heardCommand by mutableStateOf("")
    private var listening by mutableStateOf(false)
    private var locationStatus by mutableStateOf("Location not requested")
    private val settings by lazy { getSharedPreferences("accesspath_preferences", MODE_PRIVATE) }
    private val voiceLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        listening = false
        heardCommand = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
        if (heardCommand.isBlank()) speechStatus = "No voice command heard. Try again or use touch controls."
    }
    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) readCurrentLocation() else locationStatus = "Location permission denied. Route guidance paused."
    }

    private fun requestCurrentLocation() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) readCurrentLocation()
        else locationPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    @Suppress("MissingPermission")
    private fun readCurrentLocation() {
        val manager = getSystemService(LOCATION_SERVICE) as LocationManager
        val provider = when {
            manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            else -> { locationStatus = "Location service is off. Route guidance paused."; return }
        }
        locationStatus = "Finding current position…"
        val receive: (android.location.Location?) -> Unit = { fix ->
            locationStatus = if (fix == null || !fix.hasAccuracy()) "No current location fix. Route guidance paused."
            else {
                val age = (SystemClock.elapsedRealtimeNanos() - fix.elapsedRealtimeNanos) / 1_000_000
                LocationQuality.message(age, fix.accuracy)
            }
            if (speechReady) speech.speak(locationStatus, TextToSpeech.QUEUE_FLUSH, null, "location-status")
        }
        if (android.os.Build.VERSION.SDK_INT >= 30) manager.getCurrentLocation(provider, null, mainExecutor, receive)
        else receive(manager.getLastKnownLocation(provider))
    }

    private fun listen(language: String) {
        speech.stop()
        try {
            listening = true
            voiceLauncher.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (language == "ta") "ta-IN" else "en-IN")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Say an AccessPath command")
            })
        } catch (_: Exception) { listening = false; speechStatus = "Speech recognition unavailable on this phone." }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(236, 254, 255)
        window.navigationBarColor = android.graphics.Color.rgb(236, 254, 255)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        speech = TextToSpeech(this) { speechReady = it == TextToSpeech.SUCCESS }
        setContent {
            var language by remember { mutableStateOf(settings.getString("language", "en") ?: "en") }
            var welcomed by remember { mutableStateOf(settings.getBoolean("welcomed", false)) }
            var screen by remember { mutableStateOf(if (welcomed) "home" else "welcome") }
            var destination by remember { mutableStateOf("restroom") }
            var navigation by remember { mutableStateOf(NavigationSession()) }
            var showDestinations by remember { mutableStateOf(false) }
            var slowSpeech by remember { mutableStateOf(settings.getBoolean("slow_speech", false)) }
            var vibration by remember { mutableStateOf(settings.getBoolean("vibration", true)) }
            var cloudConsent by remember { mutableStateOf(settings.getBoolean("cloud_vision_consent", false)) }
            var aiPrompt by remember { mutableStateOf("") }
            var aiResponse by remember { mutableStateOf("Text-only AI demo requires the local proxy on your computer.") }
            var aiBusy by remember { mutableStateOf(false) }
            var lastSpoken by remember { mutableStateOf("") }
            val isTamil = language == "ta"
            fun label(en: String, ta: String) = if (isTamil) ta else en
            fun speak(text: String) {
                if (!speechReady) { speechStatus = label("Speech is unavailable on this phone", "இந்த சாதனத்தில் பேச்சு கிடைக்கவில்லை"); return }
                val result = speech.setLanguage(if (isTamil) Locale("ta", "IN") else Locale.US)
                if (result < 0) { speechStatus = label("Selected offline voice is unavailable", "தேர்ந்தெடுத்த குரல் கிடைக்கவில்லை"); return }
                speech.setSpeechRate(if (slowSpeech) 0.75f else 1f)
                speech.speak(text, TextToSpeech.QUEUE_FLUSH, null, "accesspath")
                lastSpoken = text
                speechStatus = ""
            }
            fun openVision(target: String = "All", consumer: Boolean = true) {
                if (BuildConfig.DEBUG) startActivity(Intent().setClassName(this@MainActivity, "org.accesspath.prototype.VisionHarnessActivity").putExtra("target", target).putExtra("autoStart", true).putExtra("consumer", consumer))
            }
            LaunchedEffect(heardCommand) {
                if (heardCommand.isNotBlank()) {
                    val command = VoiceCommandRouter.parse(heardCommand)
                    heardCommand = ""
                    when (command) {
                        VoiceCommand.Explore -> { speech.stop(); openVision() }
                        is VoiceCommand.Find -> { speech.stop(); openVision(command.target) }
                        is VoiceCommand.Route -> { destination = command.destination; navigation = navigation.selectDestination(command.destination); screen = "navigate"; speak(navigation.spokenSummary()) }
                        VoiceCommand.Facilities -> { screen = "facilities"; speak("Opening sample facilities.") }
                        VoiceCommand.Alternate -> { navigation = navigation.blockEdge("junction", "north"); screen = "navigate"; speak(navigation.spokenSummary()) }
                        VoiceCommand.Pause -> { navigation = navigation.pause(); speak(navigation.spokenSummary()) }
                        VoiceCommand.Resume -> { navigation = navigation.resume(); speak(navigation.spokenSummary()) }
                        VoiceCommand.WhereAmI -> requestCurrentLocation()
                        is VoiceCommand.ConfirmCheckpoint -> { navigation = navigation.confirmNode(command.node); screen = "navigate"; speak(navigation.spokenSummary()) }
                        VoiceCommand.Repeat -> if (screen == "navigate") speak(navigation.spokenSummary()) else if (lastSpoken.isNotBlank()) speak(lastSpoken)
                        VoiceCommand.Stop -> { speech.stop(); navigation = navigation.stop(); screen = "home"; speechStatus = "Guidance stopped" }
                        VoiceCommand.Home -> screen = "home"
                        VoiceCommand.Tamil -> { language = "ta"; settings.edit().putString("language", language).apply(); speak("தமிழ் தேர்ந்தெடுக்கப்பட்டது") }
                        VoiceCommand.English -> { language = "en"; settings.edit().putString("language", language).apply(); speak("English selected") }
                        VoiceCommand.Unknown -> speak("That command is not available. Try explore, find bottle, sample restroom, repeat, or stop.")
                    }
                }
            }
            AccessPathTheme {
                Surface(color = pale, modifier = Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (screen != "welcome") {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (screen != "home") Button(onClick = { screen = "home" }) { Text(label("Back", "பின்செல்")) }
                                Text("AccessPath", style = MaterialTheme.typography.h4, color = deepTeal, fontWeight = FontWeight.Bold)
                            }
                        }
                        if (screen != "welcome" && screen != "home") {
                            PrimaryAction(if (listening) "Listening…" else label("●  Speak a command", "●  கட்டளை பேசுங்கள்"), "Open device speech recognition") { listen(language) }
                        }
                        when (screen) {
                            "welcome" -> {
                                Spacer(Modifier.height(28.dp))
                                Text("AccessPath", style = MaterialTheme.typography.h3, color = deepTeal, fontWeight = FontWeight.Bold)
                                Text(label("Welcome. Choose your language.", "வரவேற்கிறோம். உங்கள் மொழியைத் தேர்ந்தெடுக்கவும்."), style = MaterialTheme.typography.h5)
                                Text(label("Assistive prototype. Keep using your cane, guide dog, or sighted support.", "இது ஒரு உதவி முன்மாதிரி. வழக்கமான நடமாட்ட உதவியைத் தொடர்ந்து பயன்படுத்தவும்."))
                                PrimaryAction("English", "Hear English") { language = "en"; settings.edit().putString("language", language).apply(); speak("English selected") }
                                PrimaryAction("தமிழ்", "தமிழில் கேளுங்கள்") { language = "ta"; settings.edit().putString("language", language).apply(); speak("தமிழ் தேர்ந்தெடுக்கப்பட்டது") }
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Text("Allow cloud camera descriptions", modifier = Modifier.weight(1f))
                                    Switch(checked = cloudConsent, onCheckedChange = { cloudConsent = it; settings.edit().putBoolean("cloud_vision_consent", it).apply() })
                                }
                                Text("When enabled, sampled camera images are sent to Gemini through your computer while Explore or Find is active.", color = AccessPathColors.muted)
                                PrimaryAction(label("Continue", "தொடரவும்"), label("Open home", "முகப்பைத் திறக்கவும்")) {
                                    welcomed = true; settings.edit().putBoolean("welcomed", true).apply(); screen = "home"
                                }
                            }
                            "home" -> {
                                Spacer(Modifier.height(48.dp))
                                Text(label("Ready to listen", "கேட்கத் தயார்"), style = MaterialTheme.typography.h5, color = ink)
                                Spacer(Modifier.height(24.dp))
                                Box(Modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                    Button(onClick = { listen(language) }, modifier = Modifier.size(220.dp), shape = CircleShape) {
                                        Text(if (listening) "Listening…" else "●\nSpeak", style = MaterialTheme.typography.h5)
                                    }
                                }
                                Spacer(Modifier.height(24.dp))
                                Text("Try “Explore my surroundings” or “Find my water bottle.”", color = AccessPathColors.muted)
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Button(onClick = { speech.stop(); speechStatus = "Stopped" }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text("Stop") }
                                    Button(onClick = { screen = "settings" }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text("Settings") }
                                }
                                Text("Camera observations cannot establish a clear path.", color = AccessPathColors.muted)
                                if (locationStatus != "Location not requested") Text(locationStatus, color = AccessPathColors.muted)
                            }
                            "facilities" -> {
                                Text(label("Facilities", "வசதிகள்"), style = MaterialTheme.typography.h5)
                                Text(SampleVenue.disclaimer)
                                SampleVenue.facilities.forEach { node ->
                                    FeatureCard(node.name, "${node.facility} • Sample floor") { destination = node.id; navigation = navigation.selectDestination(node.id); screen = "navigate" }
                                }
                            }
                            "navigate" -> {
                                Text("SAMPLE VENUE • POSITION UNVERIFIED", color = deepTeal)
                                val route = navigation.route ?: SampleVenue.route("entrance", destination, navigation.blockedEdges)
                                Text(navigation.spokenSummary())
                                if (route == null) Text("No route in this sample map. Guidance paused.", color = deepTeal)
                                else {
                                    Text("${route.nodes.last().name} • ${route.meters} sample map metres", style = MaterialTheme.typography.h5, fontWeight = FontWeight.Bold)
                                    SampleMap(route)
                                    Text("Via ${route.nodes.drop(1).dropLast(1).joinToString(" → ") { it.name }}", color = AccessPathColors.muted)
                                    Button(onClick = {
                                        speak(navigation.spokenSummary())
                                    }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Hear route") }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Button(onClick = { navigation = navigation.blockEdge("junction", "north") }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text("Blocked sample") }
                                    Button(onClick = { navigation = navigation.pause(); speech.stop() }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text("Pause") }
                                }
                                Button(onClick = { navigation = navigation.confirmNode("entrance") }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Confirm sample entrance") }
                                Button(onClick = { navigation = navigation.stop(); speech.stop(); screen = "home" }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Stop guidance") }
                                Button(onClick = { showDestinations = !showDestinations }) { Text("Change sample destination") }
                                if (showDestinations) SampleVenue.facilities.forEach { node ->
                                    Button(onClick = { destination = node.id; navigation = navigation.selectDestination(node.id); showDestinations = false }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(node.name) }
                                }
                                Text("Illustrative only. Confirm your position and venue data with a sighted person.", color = AccessPathColors.muted)
                            }
                            "assistant" -> {
                                Text(label("AI assistant", "AI உதவியாளர்"), style = MaterialTheme.typography.h5)
                                StatusCard(label("Optional text-only demo. Your typed question is sent to Gemini through the local computer proxy only when you tap Ask. The API key stays on the computer.", "உரை கேள்வி மட்டும் அனுப்பப்படும். கேமரா அல்லது குரல் அனுப்பப்படாது."))
                                OutlinedTextField(value = aiPrompt, onValueChange = { aiPrompt = it.take(500) }, label = { Text(label("Type a question", "கேள்வியை எழுதுங்கள்")) }, modifier = Modifier.fillMaxWidth(), maxLines = 4)
                                PrimaryAction(if (aiBusy) "Working…" else label("Ask AI", "AI யிடம் கேளுங்கள்"), "Send typed text") {
                                    if (!aiBusy && aiPrompt.isNotBlank()) {
                                        aiBusy = true
                                        aiResponse = "Connecting…"
                                        val question = aiPrompt
                                        Thread {
                                            val answer = try {
                                                val connection = (URL("http://127.0.0.1:8765/ask").openConnection() as HttpURLConnection).apply {
                                                    requestMethod = "POST"
                                                    connectTimeout = 5000
                                                    readTimeout = 20000
                                                    doOutput = true
                                                    setRequestProperty("Content-Type", "application/json")
                                                }
                                                try {
                                                    connection.outputStream.use { it.write(JSONObject().put("prompt", question).toString().toByteArray()) }
                                                    val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
                                                    val body = stream.bufferedReader().use { it.readText() }
                                                    JSONObject(body).optString("answer", JSONObject(body).optString("error", "AI unavailable"))
                                                } finally { connection.disconnect() }
                                            } catch (_: Exception) { "Local AI proxy unavailable. Check USB connection and proxy." }
                                            runOnUiThread { aiResponse = answer; aiBusy = false }
                                        }.start()
                                    }
                                }
                                Text(aiResponse)
                                Text(label("No camera, microphone, or location data is sent in this demo.", "இந்தச் சோதனையில் கேமரா, குரல், இருப்பிடம் அனுப்பப்படாது."))
                            }
                            "settings" -> {
                                Text(label("Settings", "அமைப்புகள்"), style = MaterialTheme.typography.h5)
                                PrimaryAction("English", "Select English") { language = "en"; settings.edit().putString("language", language).apply() }
                                PrimaryAction("தமிழ்", "தமிழைத் தேர்ந்தெடுக்கவும்") { language = "ta"; settings.edit().putString("language", language).apply() }
                                PrimaryAction(if (slowSpeech) "Speech speed: slow" else "Speech speed: normal", "Change speech speed") { slowSpeech = !slowSpeech; settings.edit().putBoolean("slow_speech", slowSpeech).apply() }
                                PrimaryAction(if (vibration) "Vibration preference: on" else "Vibration preference: off", "Change vibration preference") { vibration = !vibration; settings.edit().putBoolean("vibration", vibration).apply() }
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Text("Cloud camera descriptions", modifier = Modifier.weight(1f))
                                    Switch(checked = cloudConsent, onCheckedChange = { cloudConsent = it; settings.edit().putBoolean("cloud_vision_consent", it).apply() })
                                }
                                Text("Optional text AI uses the local proxy. Device speech recognition may use its own network service. Camera is processed on-device in this build.")
                                Text("This prototype cannot confirm a clear path, exact distance, or your indoor position. It does not replace a cane or guide dog.")
                                if (BuildConfig.DEBUG) Button(onClick = { screen = "lab" }) { Text("Developer test lab") }
                            }
                            "lab" -> {
                                Text("Developer test lab", style = MaterialTheme.typography.h5)
                                PrimaryAction("Show sample event", "Show simulated event") { speak(FakeEvent.sample) }
                                PrimaryAction("Open camera test", "Open M01 test") { openVision(consumer = false) }
                            }
                        }
                        if (speechStatus.isNotBlank()) Text(speechStatus, color = deepTeal)
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
        }
    }

    override fun onStop() { speech.stop(); super.onStop() }
    override fun onDestroy() { speech.stop(); speech.shutdown(); super.onDestroy() }
}

@Composable private fun PrimaryAction(title: String, description: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp), shape = RoundedCornerShape(18.dp)) { Text(title, style = MaterialTheme.typography.body1, fontWeight = FontWeight.Bold) }
}

@Composable private fun FeatureCard(title: String, subtitle: String, onClick: () -> Unit) {
    Card(shape = RoundedCornerShape(20.dp), elevation = 4.dp, backgroundColor = AccessPathColors.card, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.h6, color = ink, fontWeight = FontWeight.Bold)
            Text(subtitle, color = AccessPathColors.muted)
            Button(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Open $title") }
        }
    }
}

@Composable private fun StatusCard(message: String) {
    Card(shape = RoundedCornerShape(18.dp), backgroundColor = sky, elevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
        Text(message, modifier = Modifier.padding(16.dp), color = ink)
    }
}

@Composable private fun SampleMap(route: VenueRoute) {
    val selected = route.nodes.map { it.id }.toSet()
    Canvas(Modifier.fillMaxWidth().height(240.dp).background(AccessPathColors.card, RoundedCornerShape(18.dp)).padding(12.dp)) {
        SampleVenue.edges.forEach { edge ->
            val a = SampleVenue.nodes.first { it.id == edge.a }
            val b = SampleVenue.nodes.first { it.id == edge.b }
            drawLine(if (a.id in selected && b.id in selected) deepTeal else sky, Offset(a.x * size.width, a.y * size.height), Offset(b.x * size.width, b.y * size.height), strokeWidth = if (a.id in selected && b.id in selected) 8f else 4f)
        }
        SampleVenue.nodes.forEach { node ->
            drawCircle(if (node.id in selected) deepTeal else Color.Gray, radius = 8f, center = Offset(node.x * size.width, node.y * size.height), style = Stroke(4f))
        }
    }
}
