package org.accesspath.prototype

import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale

private val deepTeal = Color(0xFF064F56)
private val ink = Color(0xFF123339)
private val pale = Color(0xFFEAF5F8)
private val sky = Color(0xFFD9EDF3)

class MainActivity : ComponentActivity() {
    private lateinit var speech: TextToSpeech
    private var speechReady by mutableStateOf(false)
    private var speechStatus by mutableStateOf("")
    private val settings by lazy { getSharedPreferences("accesspath_preferences", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        speech = TextToSpeech(this) { speechReady = it == TextToSpeech.SUCCESS }
        setContent {
            var language by remember { mutableStateOf(settings.getString("language", "en") ?: "en") }
            var welcomed by remember { mutableStateOf(settings.getBoolean("welcomed", false)) }
            var screen by remember { mutableStateOf(if (welcomed) "home" else "welcome") }
            var destination by remember { mutableStateOf("restroom") }
            var simulatedBlock by remember { mutableStateOf(false) }
            var slowSpeech by remember { mutableStateOf(settings.getBoolean("slow_speech", false)) }
            var vibration by remember { mutableStateOf(settings.getBoolean("vibration", true)) }
            val isTamil = language == "ta"
            fun label(en: String, ta: String) = if (isTamil) ta else en
            fun speak(text: String) {
                if (!speechReady) { speechStatus = label("Speech is unavailable on this phone", "இந்த சாதனத்தில் பேச்சு கிடைக்கவில்லை"); return }
                val result = speech.setLanguage(if (isTamil) Locale("ta", "IN") else Locale.US)
                if (result < 0) { speechStatus = label("Selected offline voice is unavailable", "தேர்ந்தெடுத்த குரல் கிடைக்கவில்லை"); return }
                speech.setSpeechRate(if (slowSpeech) 0.75f else 1f)
                speech.speak(text, TextToSpeech.QUEUE_FLUSH, null, "accesspath")
                speechStatus = ""
            }
            fun openVision() {
                if (BuildConfig.DEBUG) startActivity(Intent().setClassName(this@MainActivity, "org.accesspath.prototype.VisionHarnessActivity"))
            }
            MaterialTheme(colors = lightColors(primary = deepTeal, secondary = deepTeal, background = pale, surface = Color.White, onPrimary = Color.White, onSurface = ink)) {
                Surface(color = pale, modifier = Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (screen != "welcome") {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (screen != "home") Button(onClick = { screen = "home" }) { Text(label("Back", "பின்செல்")) }
                                Text("AccessPath", style = MaterialTheme.typography.h4, color = deepTeal, fontWeight = FontWeight.Bold)
                            }
                        }
                        when (screen) {
                            "welcome" -> {
                                Spacer(Modifier.height(28.dp))
                                Text("AccessPath", style = MaterialTheme.typography.h3, color = deepTeal, fontWeight = FontWeight.Bold)
                                Text(label("Welcome. Choose your language.", "வரவேற்கிறோம். உங்கள் மொழியைத் தேர்ந்தெடுக்கவும்."), style = MaterialTheme.typography.h5)
                                Text(label("Assistive prototype. Keep using your cane, guide dog, or sighted support.", "இது ஒரு உதவி முன்மாதிரி. வழக்கமான நடமாட்ட உதவியைத் தொடர்ந்து பயன்படுத்தவும்."))
                                PrimaryAction("English", "Hear English") { language = "en"; settings.edit().putString("language", language).apply(); speak("English selected") }
                                PrimaryAction("தமிழ்", "தமிழில் கேளுங்கள்") { language = "ta"; settings.edit().putString("language", language).apply(); speak("தமிழ் தேர்ந்தெடுக்கப்பட்டது") }
                                PrimaryAction(label("Continue", "தொடரவும்"), label("Open home", "முகப்பைத் திறக்கவும்")) {
                                    welcomed = true; settings.edit().putBoolean("welcomed", true).apply(); screen = "home"
                                }
                            }
                            "home" -> {
                                Text(label("Your space, described clearly", "உங்கள் இடம், தெளிவாக விவரிக்கப்படுகிறது"), style = MaterialTheme.typography.h5, fontWeight = FontWeight.Bold)
                                StatusCard(label("AI assistant unavailable until connected", "இணைப்பு வரை AI உதவியாளர் கிடைக்காது"))
                                Text(label("Quick access", "விரைவு அணுகல்"), style = MaterialTheme.typography.h6)
                                FeatureCard(label("Explore surroundings", "சுற்றுப்புறத்தை ஆராயுங்கள்"), label("Live camera observations; no clear-path claim", "நேரடி கேமரா கவனிப்புகள்")) { openVision() }
                                FeatureCard(label("Find an object", "பொருளைக் கண்டறியுங்கள்"), label("Choose a supported object in the camera", "கேமராவில் ஒரு பொருளைத் தேர்ந்தெடுக்கவும்")) { openVision() }
                                FeatureCard(label("Navigate sample venue", "மாதிரி இடத்தில் வழிசெல்"), label("Illustrative route from a simulated entrance", "மாதிரி நுழைவாயிலிலிருந்து வழி")) { screen = "navigate" }
                                FeatureCard(label("Find facilities", "வசதிகளைக் கண்டறியுங்கள்"), label("Restroom, water, reception and more", "கழிப்பறை, குடிநீர் மற்றும் பல")) { screen = "facilities" }
                                FeatureCard(label("AI assistant", "AI உதவியாளர்"), label("Connection and privacy status", "இணைப்பு மற்றும் தனியுரிமை")) { screen = "assistant" }
                                FeatureCard(label("Settings", "அமைப்புகள்"), label("Language, speech and limitations", "மொழி, பேச்சு மற்றும் வரம்புகள்")) { screen = "settings" }
                            }
                            "facilities" -> {
                                Text(label("Facilities", "வசதிகள்"), style = MaterialTheme.typography.h5)
                                Text(SampleVenue.disclaimer)
                                SampleVenue.facilities.forEach { node ->
                                    FeatureCard(node.name, "${node.facility} • Sample floor") { destination = node.id; screen = "navigate" }
                                }
                            }
                            "navigate" -> {
                                Text(label("Sample venue route", "மாதிரி இட வழி"), style = MaterialTheme.typography.h5)
                                StatusCard(SampleVenue.disclaimer)
                                Text(label("Start: Main entrance (simulated)", "தொடக்கம்: முதன்மை நுழைவாயில் (உருவகம்)"))
                                Text(label("Destination", "செல்லுமிடம்"), style = MaterialTheme.typography.h6)
                                SampleVenue.facilities.forEach { node ->
                                    Button(onClick = { destination = node.id }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(node.name) }
                                }
                                val blocked = if (simulatedBlock) setOf(VenueEdge("junction", "north", 0).key) else emptySet()
                                val route = SampleVenue.route("entrance", destination, blocked)
                                if (route == null) Text("No route in this sample map. Guidance paused.", color = deepTeal)
                                else {
                                    Text("Illustrative route: ${route.meters} map metres", fontWeight = FontWeight.Bold)
                                    route.nodes.forEachIndexed { index, node -> Text("${index + 1}. ${node.name}") }
                                    SampleMap(route)
                                    PrimaryAction(label("Speak route", "வழியைக் கேளுங்கள்"), "Speak illustrative route") {
                                        speak("Illustrative sample route from main entrance to ${route.nodes.last().name}. ${route.nodes.drop(1).joinToString(". Then ") { it.name }}. Confirm your position with a sighted person.")
                                    }
                                }
                                Button(onClick = { simulatedBlock = !simulatedBlock }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                                    Text(if (simulatedBlock) "Remove simulated corridor block" else "Simulate confirmed north corridor block")
                                }
                                PrimaryAction(label("Stop guidance", "வழிகாட்டலை நிறுத்து"), "Stop speech") { speech.stop() }
                            }
                            "assistant" -> {
                                Text(label("AI assistant", "AI உதவியாளர்"), style = MaterialTheme.typography.h5)
                                StatusCard(label("Cloud AI is not connected on this device yet.", "இந்த சாதனத்தில் மேக AI இன்னும் இணைக்கப்படவில்லை."))
                                Text(label("Camera or voice is never sent to an AI service without a visible connection state and your action.", "உங்கள் அனுமதி இல்லாமல் கேமரா அல்லது குரல் AI சேவைக்கு அனுப்பப்படாது."))
                                Text(label("Local sample routes and facilities remain available.", "மாதிரி வழிகளும் வசதிகளும் கிடைக்கும்."))
                            }
                            "settings" -> {
                                Text(label("Settings", "அமைப்புகள்"), style = MaterialTheme.typography.h5)
                                PrimaryAction("English", "Select English") { language = "en"; settings.edit().putString("language", language).apply() }
                                PrimaryAction("தமிழ்", "தமிழைத் தேர்ந்தெடுக்கவும்") { language = "ta"; settings.edit().putString("language", language).apply() }
                                PrimaryAction(if (slowSpeech) "Speech speed: slow" else "Speech speed: normal", "Change speech speed") { slowSpeech = !slowSpeech; settings.edit().putBoolean("slow_speech", slowSpeech).apply() }
                                PrimaryAction(if (vibration) "Vibration preference: on" else "Vibration preference: off", "Change vibration preference") { vibration = !vibration; settings.edit().putBoolean("vibration", vibration).apply() }
                                Text("AI connection: unavailable. No camera or microphone data is uploaded by this build.")
                                Text("This prototype cannot confirm a clear path, exact distance, or your indoor position. It does not replace a cane or guide dog.")
                                if (BuildConfig.DEBUG) Button(onClick = { screen = "lab" }) { Text("Developer test lab") }
                            }
                            "lab" -> {
                                Text("Developer test lab", style = MaterialTheme.typography.h5)
                                PrimaryAction("Show sample event", "Show simulated event") { speak(FakeEvent.sample) }
                                PrimaryAction("Open camera test", "Open M01 test") { openVision() }
                            }
                        }
                        if (speechStatus.isNotBlank()) Text(speechStatus, color = deepTeal)
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
        }
    }

    override fun onDestroy() { speech.stop(); speech.shutdown(); super.onDestroy() }
}

@Composable private fun PrimaryAction(title: String, description: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp), shape = RoundedCornerShape(18.dp)) { Text(title, style = MaterialTheme.typography.body1, fontWeight = FontWeight.Bold) }
}

@Composable private fun FeatureCard(title: String, subtitle: String, onClick: () -> Unit) {
    Card(shape = RoundedCornerShape(20.dp), elevation = 4.dp, backgroundColor = Color.White, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.h6, color = ink, fontWeight = FontWeight.Bold)
            Text(subtitle, color = ink)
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
    Canvas(Modifier.fillMaxWidth().height(180.dp).background(Color.White, RoundedCornerShape(18.dp)).padding(12.dp)) {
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
