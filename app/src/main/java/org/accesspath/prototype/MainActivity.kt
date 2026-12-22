package org.accesspath.prototype

import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import android.location.LocationManager
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import android.location.Location
import android.os.SystemClock
import android.os.Bundle
import android.view.View
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors
import org.json.JSONObject

private val deepTeal = AccessPathColors.primary
private val ink = AccessPathColors.text
private val pale = AccessPathColors.background
private val sky = AccessPathColors.soft

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(AppLanguage.localized(newBase))
    private lateinit var speech: TextToSpeech
    private var speechReady by mutableStateOf(false)
    private var speechStatus by mutableStateOf("")
    private var heardCommand by mutableStateOf("")
    private var listening by mutableStateOf(false)
    private var locationStatus by mutableStateOf("Location not requested")
    private var outdoorStatus by mutableStateOf("Outdoor routing has not started")
    private var outdoorPlaces by mutableStateOf<List<OutdoorPlace>>(emptyList())
    private var outdoorRoute by mutableStateOf<OutdoorRoute?>(null)
    private var outdoorFix by mutableStateOf<Location?>(null)
    private val fusedLocation by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private var outdoorLocationCallback: LocationCallback? = null
    private var outdoorDestination by mutableStateOf<OutdoorPlace?>(null)
    private val outdoorExecutor = Executors.newSingleThreadExecutor()
    private var outdoorRequestId = 0
    private var pendingLocationAction: ((Location) -> Unit)? = null
    private val settings by lazy { getSharedPreferences("accesspath_preferences", MODE_PRIVATE) }
    private val deviceApi by lazy { DeviceApi(this) }
    private val voiceLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        listening = false
        heardCommand = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
        if (heardCommand.isBlank()) speechStatus = "No voice command heard. Try again or use touch controls."
    }
    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) readCurrentLocation(pendingLocationAction)
        else { locationStatus = "Location permission denied. Route guidance paused."; outdoorStatus = locationStatus }
        pendingLocationAction = null
    }

    private fun requestCurrentLocation(onUsable: ((Location) -> Unit)? = null) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) readCurrentLocation(onUsable)
        else { pendingLocationAction = onUsable; locationPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION) }
    }

    @Suppress("MissingPermission")
    private fun readCurrentLocation(onUsable: ((Location) -> Unit)? = null) {
        locationStatus = "Finding current position…"
        LocationServices.getFusedLocationProviderClient(this)
            .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
            .addOnSuccessListener { fix ->
                val age = fix?.let { (SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos) / 1_000_000 }
                locationStatus = if (fix == null || !fix.hasAccuracy() || age == null) "No current location fix. Route guidance paused."
                    else LocationQuality.message(age, fix.accuracy)
                if (speechReady) speech.speak(locationStatus, TextToSpeech.QUEUE_FLUSH, null, "location-status")
                if (fix != null && fix.hasAccuracy() && age != null && LocationQuality.usable(age, fix.accuracy)) onUsable?.invoke(fix)
                else if (onUsable != null) outdoorStatus = locationStatus
            }
            .addOnFailureListener { locationStatus = "No current location fix. Route guidance paused."; if (onUsable != null) outdoorStatus = locationStatus }
    }

    @Suppress("unused", "MissingPermission")
    private fun readCurrentLocationLegacy(onUsable: ((Location) -> Unit)? = null) {
        val manager = getSystemService(LOCATION_SERVICE) as LocationManager
        val gps = manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
        val network = manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        if (!gps && !network) { locationStatus = "Location service is off. Route guidance paused."; if (onUsable != null) outdoorStatus = locationStatus; return }
        locationStatus = "Finding current position…"
        fun report(fix: android.location.Location?) {
            locationStatus = if (fix == null || !fix.hasAccuracy()) "No current location fix. Route guidance paused."
            else {
                val age = (SystemClock.elapsedRealtimeNanos() - fix.elapsedRealtimeNanos) / 1_000_000
                LocationQuality.message(age, fix.accuracy)
            }
            if (speechReady) speech.speak(locationStatus, TextToSpeech.QUEUE_FLUSH, null, "location-status")
            if (fix != null && fix.hasAccuracy() && LocationQuality.usable((SystemClock.elapsedRealtimeNanos() - fix.elapsedRealtimeNanos) / 1_000_000, fix.accuracy)) onUsable?.invoke(fix)
            else if (onUsable != null) outdoorStatus = locationStatus
        }
        fun fetch(provider: String, callback: (android.location.Location?) -> Unit) {
            if (android.os.Build.VERSION.SDK_INT >= 30) manager.getCurrentLocation(provider, null, mainExecutor, callback)
            else callback(manager.getLastKnownLocation(provider))
        }
        if (gps) fetch(LocationManager.GPS_PROVIDER) { first ->
            val firstUsable = first?.hasAccuracy() == true && LocationQuality.usable((SystemClock.elapsedRealtimeNanos() - first.elapsedRealtimeNanos) / 1_000_000, first.accuracy)
            if (!firstUsable && network) fetch(LocationManager.NETWORK_PROVIDER) { second -> report(second ?: first) }
            else report(first)
        } else fetch(LocationManager.NETWORK_PROVIDER, ::report)
    }

    private fun discoverOutdoorPlaces() {
        val requestId = ++outdoorRequestId
        if (!settings.getBoolean("outdoor_location_consent", false)) {
            outdoorStatus = "Enable outdoor location sharing in Settings before searching."; return
        }
        outdoorStatus = "Checking location quality…"
        requestCurrentLocation { fix ->
            if (requestId != outdoorRequestId) return@requestCurrentLocation
            outdoorStatus = "Looking for mapped facilities nearby…"
            val origin = org.json.JSONArray().put(fix.longitude).put(fix.latitude)
            outdoorExecutor.execute {
                val places = try { OutdoorRouteParser.places(deviceApi.discover(origin)) } catch (_: Exception) { null }
                runOnUiThread {
                    if (requestId == outdoorRequestId) {
                        outdoorPlaces = places ?: emptyList()
                        outdoorStatus = when {
                            places == null -> "Facility service unavailable. Guidance paused."
                            places.isEmpty() -> "No mapped facilities found nearby. Guidance paused."
                            else -> "${places.size} mapped facilities found. Their accessibility is unverified. Select one to plan a route."
                        }
                    }
                }
            }
        }
    }

    private fun planOutdoorRoute(place: OutdoorPlace) {
        val requestId = ++outdoorRequestId
        if (!settings.getBoolean("outdoor_location_consent", false)) {
            outdoorStatus = "Enable outdoor location sharing in Settings before routing."; return
        }
        outdoorDestination = place
        stopOutdoorTracking(); outdoorRoute = null
        outdoorStatus = "Checking location quality…"
        requestCurrentLocation { fix ->
            if (requestId != outdoorRequestId) return@requestCurrentLocation
            outdoorStatus = "Planning mapped walking route…"
            val origin = org.json.JSONArray().put(fix.longitude).put(fix.latitude)
            val destination = org.json.JSONArray().put(place.point.longitude).put(place.point.latitude)
            outdoorExecutor.execute {
                val route = try { OutdoorRouteParser.route(deviceApi.route(origin, destination)) } catch (_: Exception) { null }
                runOnUiThread {
                    if (requestId == outdoorRequestId) {
                        outdoorRoute = route
                        if (route != null) startOutdoorTracking()
                        outdoorStatus = if (route == null) "Mapped route unavailable. Guidance paused."
                        else "Route plan to ${place.name}. Position and accessibility are unverified; stop and assess before moving."
                    }
                }
            }
        }
    }

    @Suppress("MissingPermission")
    private fun startOutdoorTracking() {
        stopOutdoorTracking()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.locations.forEach { fix ->
                    val ageMs = (SystemClock.elapsedRealtimeNanos() - fix.elapsedRealtimeNanos) / 1_000_000
                    if (!fix.hasAccuracy()) return@forEach
                    val previous = outdoorFix
                    if (!OutdoorFixFilter.accept(ageMs, fix.accuracy, previous?.let { fix.distanceTo(it) })) return@forEach
                    outdoorFix = fix
                }
            }
        }
        outdoorLocationCallback = callback
        fusedLocation.requestLocationUpdates(LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000L)
            .setMinUpdateIntervalMillis(1000L).build(), callback, mainLooper)
    }

    private fun stopOutdoorTracking() {
        outdoorLocationCallback?.let { fusedLocation.removeLocationUpdates(it) }
        outdoorLocationCallback = null
        outdoorFix = null
    }

    private fun listen(language: String) {
        speech.stop()
        try {
            listening = true
            voiceLauncher.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, AppLanguage.entries.firstOrNull { it.code == language }?.speechTag ?: "en-IN")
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
            BackHandler(screen != "home" && screen != "welcome") {
                speech.stop()
                screen = when (screen) { "privacy" -> "features"; "features" -> "welcome"; else -> "home" }
            }
            var destination by remember { mutableStateOf("restroom") }
            var navigation by remember { mutableStateOf(NavigationSession()) }
            var showDestinations by remember { mutableStateOf(false) }
            var slowSpeech by remember { mutableStateOf(settings.getBoolean("slow_speech", false)) }
            var vibration by remember { mutableStateOf(settings.getBoolean("vibration", true)) }
            var cloudConsent by remember { mutableStateOf(settings.getBoolean("cloud_vision_consent", false)) }
            var outdoorConsent by remember { mutableStateOf(settings.getBoolean("outdoor_location_consent", false)) }
            var aiPrompt by remember { mutableStateOf("") }
            var aiResponse by remember { mutableStateOf("Enter a Gemini key in Settings to use AI.") }
            var geminiKeyInput by remember { mutableStateOf("") }
            var orsKeyInput by remember { mutableStateOf("") }
            var currencyUrlInput by remember { mutableStateOf(settings.getString("currency_base_url", CurrencyApi.DEFAULT_BASE_URL) ?: CurrencyApi.DEFAULT_BASE_URL) }
            var keyStatus by remember { mutableStateOf("") }
            var aiBusy by remember { mutableStateOf(false) }
            var lastSpoken by remember { mutableStateOf("") }
            val isTamil = language == "ta"
            fun label(en: String, ta: String) = when (language) {
                "ta" -> ta
                "hi" -> mapOf(
                    "Back" to "वापस", "Welcome. Choose your language." to "स्वागत है। अपनी भाषा चुनें।",
                    "Ready to listen" to "सुनने के लिए तैयार", "●  Speak a command" to "●  आदेश बोलें",
                    "Continue" to "आगे बढ़ें", "Settings" to "सेटिंग्स", "Facilities" to "सुविधाएँ"
                )[en] ?: en
                else -> en
            }
            fun speak(text: String) {
                if (!speechReady) { speechStatus = getString(R.string.speech_unavailable); return }
                val result = speech.setLanguage(Locale.forLanguageTag(AppLanguage.entries.firstOrNull { it.code == language }?.speechTag ?: "en-IN"))
                if (result < 0) { speechStatus = getString(R.string.speech_unavailable); return }
                speech.setSpeechRate(if (slowSpeech) 0.75f else 1f)
                speech.speak(text, TextToSpeech.QUEUE_FLUSH, null, "accesspath")
                lastSpoken = text
                speechStatus = ""
            }
            fun openVision(target: String = "All", consumer: Boolean = true) {
                startActivity(Intent(this@MainActivity, VisionHarnessActivity::class.java).putExtra("target", target).putExtra("autoStart", true).putExtra("consumer", consumer))
            }
            fun openCampus(destinationId: String? = null, profile: CampusProfile? = null) {
                speech.stop()
                startActivity(Intent(this@MainActivity, CampusActivity::class.java).apply {
                    destinationId?.let { putExtra("destination", it) }
                    profile?.let { putExtra("profile", it.name) }
                })
            }
            fun openSrit(destinationName: String? = null) {
                speech.stop()
                startActivity(Intent(this@MainActivity, SritNavigationActivity::class.java).apply {
                    destinationName?.let { putExtra("destination", it) }
                })
            }
            LaunchedEffect(heardCommand) {
                if (heardCommand.isNotBlank()) {
                    val command = VoiceCommandRouter.parse(heardCommand)
                    heardCommand = ""
                    when (command) {
                        VoiceCommand.CountCurrency -> { speech.stop(); startActivity(Intent(this@MainActivity, CurrencyScanActivity::class.java)) }
                        VoiceCommand.Explore -> { speech.stop(); openVision() }
                        is VoiceCommand.Find -> { speech.stop(); openVision(command.target) }
                        VoiceCommand.CampusMap -> openCampus()
                        VoiceCommand.SritMap -> openSrit()
                        is VoiceCommand.SritDestination -> openSrit(command.name)
                        is VoiceCommand.CampusDestination -> openCampus(command.id)
                        is VoiceCommand.CampusProfileChoice -> openCampus(profile = command.profile)
                        VoiceCommand.CampusConfirmHazards, VoiceCommand.CampusStartSimulation,
                        VoiceCommand.CampusNextStep, VoiceCommand.CampusReroute -> openCampus()
                        is VoiceCommand.Route -> { destination = command.destination; navigation = navigation.selectDestination(command.destination); screen = "navigate"; speak(navigation.spokenSummary()) }
                        VoiceCommand.Facilities -> { screen = "facilities"; speak("Opening sample facilities.") }
                        VoiceCommand.Alternate -> if (screen == "outdoor") {
                            ++outdoorRequestId; outdoorStatus = "Obstruction reported. Guidance paused. A safe detour cannot be verified from camera images or this map."; speak(outdoorStatus)
                        } else { navigation = navigation.blockEdge("junction", "north"); screen = "navigate"; speak(navigation.spokenSummary()) }
                        VoiceCommand.Pause -> if (screen == "outdoor") {
                            ++outdoorRequestId; outdoorStatus = "Outdoor guidance paused."; speak(outdoorStatus)
                        } else { navigation = navigation.pause(); speak(navigation.spokenSummary()) }
                        VoiceCommand.Resume -> if (screen == "outdoor") {
                            outdoorStatus = "Outdoor route is a plan only. Confirm your position before moving."; speak(outdoorStatus)
                        } else { navigation = navigation.resume(); speak(navigation.spokenSummary()) }
                        VoiceCommand.WhereAmI -> requestCurrentLocation()
                        VoiceCommand.NearbyFacilities -> { screen = "outdoor"; discoverOutdoorPlaces() }
                        is VoiceCommand.OutdoorFacility -> {
                            screen = "outdoor"
                            val place = outdoorPlaces.getOrNull(command.number)
                            if (place == null) outdoorStatus = "That facility is not in the current list. Search nearby facilities first."
                            else planOutdoorRoute(place)
                        }
                        is VoiceCommand.ConfirmCheckpoint -> { navigation = navigation.confirmNode(command.node); screen = "navigate"; speak(navigation.spokenSummary()) }
                        VoiceCommand.Repeat -> if (screen == "navigate") speak(navigation.spokenSummary()) else if (screen == "outdoor") speak(outdoorStatus) else if (lastSpoken.isNotBlank()) speak(lastSpoken)
                        VoiceCommand.Stop -> { speech.stop(); ++outdoorRequestId; stopOutdoorTracking(); outdoorRoute = null; navigation = navigation.stop(); screen = "home"; speechStatus = "Guidance stopped" }
                        VoiceCommand.Home -> screen = "home"
                        VoiceCommand.Next -> if (screen == "welcome") screen = "features" else if (screen == "features") screen = "privacy"
                        VoiceCommand.Back -> screen = when (screen) { "privacy" -> "features"; "features" -> "welcome"; else -> "home" }
                        VoiceCommand.Tamil -> { language = "ta"; AppLanguage.set(this@MainActivity, AppLanguage.TAMIL); recreate() }
                        VoiceCommand.Hindi -> { language = "hi"; AppLanguage.set(this@MainActivity, AppLanguage.HINDI); recreate() }
                        VoiceCommand.English -> { language = "en"; AppLanguage.set(this@MainActivity, AppLanguage.ENGLISH); recreate() }
                        VoiceCommand.Unknown -> speak("Try explore, find bottle, open campus map, library, restroom, nearby facilities, or stop.")
                    }
                }
            }
            LaunchedEffect(screen, speechReady, language) {
                if (speechReady && screen in listOf("welcome", "features", "privacy")) {
                    speak(when(screen) {
                        "welcome" -> when(language) { "ta" -> "வழித்துணைக்கு வரவேற்கிறோம். மொழியைத் தேர்ந்தெடுத்து அடுத்து என்பதை அழுத்துங்கள்."; "hi" -> "वली तुनै में स्वागत है। भाषा चुनें और आगे बढ़ें।"; else -> "Welcome to Vali Thunai. Choose a language, then continue." }
                        "features" -> when(language) { "ta" -> "குரல் வழி உதவி. சுற்றுப்புறம், வழிகள், பண நோட்டுகளை அறியலாம்."; "hi" -> "आवाज़ से आसपास, रास्तों और नोटों की जानकारी पाएँ।"; else -> "Use voice to explore, follow mapped routes and count notes." }
                        else -> when(language) { "ta" -> "தனியுரிமை. ஒப்புதல் அளித்தால் மட்டுமே கேமரா படங்கள் Gemini-க்கு அனுப்பப்படும். அடுத்ததாகத் தொடங்கலாம்."; "hi" -> "गोपनीयता। आपकी सहमति पर ही कैमरे की तस्वीरें Gemini को भेजी जाएँगी।"; else -> "Privacy. Camera images go to Gemini only with your consent. You can begin without cloud consent." }
                    })
                }
            }
            AccessPathTheme {
                Surface(color = pale, modifier = Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (screen != "welcome") {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (screen != "home") Button(onClick = { speech.stop(); screen = when(screen) { "privacy" -> "features"; "features" -> "welcome"; else -> "home" } }, modifier = Modifier.heightIn(min = 56.dp)) { Text("‹") }
                                Text("Vali Thunai", style = MaterialTheme.typography.h4, color = deepTeal, fontWeight = FontWeight.Bold)
                            }
                        }
                        if (screen !in listOf("welcome", "features", "privacy", "home")) {
                            PrimaryAction(if (listening) "Listening…" else label("●  Speak a command", "●  கட்டளை பேசுங்கள்"), "Open device speech recognition") { listen(language) }
                        }
                        if (screen in listOf("welcome", "features", "privacy")) {
                            PrimaryAction(getString(R.string.speak_command), "Speak next, back, or a language") { listen(language) }
                        }
                        when (screen) {
                            "welcome" -> {
                                Spacer(Modifier.height(28.dp))
                                Text("Vali Thunai", style = MaterialTheme.typography.h3, color = deepTeal, fontWeight = FontWeight.Bold)
                                Text(label("Welcome. Choose your language.", "வரவேற்கிறோம். உங்கள் மொழியைத் தேர்ந்தெடுக்கவும்."), style = MaterialTheme.typography.h5)
                                Text(label("Assistive prototype. Keep using your cane, guide dog, or sighted support.", "இது ஒரு உதவி முன்மாதிரி. வழக்கமான நடமாட்ட உதவியைத் தொடர்ந்து பயன்படுத்தவும்."))
                                PrimaryAction("English", "Hear English") { language = "en"; AppLanguage.set(this@MainActivity, AppLanguage.ENGLISH); recreate() }
                                PrimaryAction("தமிழ்", "தமிழில் கேளுங்கள்") { language = "ta"; AppLanguage.set(this@MainActivity, AppLanguage.TAMIL); recreate() }
                                PrimaryAction("हिन्दी", "हिन्दी सुनें") { language = "hi"; AppLanguage.set(this@MainActivity, AppLanguage.HINDI); recreate() }
                                PrimaryAction(label("Continue", "தொடரவும்"), label("Open home", "முகப்பைத் திறக்கவும்")) {
                                    screen = "features"
                                }
                            }
                            "features" -> {
                                Text(when(language) { "ta" -> "குரல் வழி உதவி"; "hi" -> "आवाज़ से सहायता"; else -> "Explore with your voice" }, style = MaterialTheme.typography.h5)
                                Text(when(language) { "ta" -> "சுற்றுப்புறத்தைக் கேளுங்கள், பொருளைத் தேடுங்கள், வரைபடத்தைப் பாருங்கள், பணத்தை எண்ணுங்கள்."; "hi" -> "आसपास देखें, चीज़ें खोजें, मानचित्र देखें और पैसे गिनें।"; else -> "Explore surroundings, find objects, view mapped routes and count notes. Tap the large home button to open the camera. Use Ask on the camera screen to speak a question." })
                                PrimaryAction(when(language) { "ta" -> "அடுத்து"; "hi" -> "आगे"; else -> "Next" }, "Privacy and permissions") { screen = "privacy" }
                            }
                            "privacy" -> {
                                Text(when(language) { "ta" -> "தனியுரிமை மற்றும் அனுமதிகள்"; "hi" -> "गोपनीयता और अनुमतियाँ"; else -> "Privacy and permissions" }, style = MaterialTheme.typography.h5)
                                Text(when(language) { "ta" -> "கேமரா அனுமதி காட்சிக்கு தேவை. ஒப்புதல் அளித்தால் தேர்ந்தெடுக்கப்பட்ட படங்கள் Gemini-க்கு அனுப்பப்படும். பண நோட்டுப் படம் தனி சேவைக்கு அனுப்பப்படும். இடத் தகவல் வெளிப்புற வழிக்கான சேவைக்கு அனுப்பப்படும். குரல் அறிதல் சாதனச் சேவையைப் பயன்படுத்தலாம்."; "hi" -> "कैमरे की अनुमति दृश्य के लिए चाहिए। सहमति देने पर चुनी हुई तस्वीरें Gemini को भेजी जाती हैं। नोट की तस्वीर अलग सेवा को भेजी जाती है। बाहरी मार्ग के लिए स्थान सेवा को भेजा जाता है। आवाज़ पहचान फ़ोन की सेवा इस्तेमाल कर सकती है।"; else -> "Camera access enables live preview. With your consent, selected camera frames go to Gemini. Currency images go to a separate recognition service. Outdoor route requests share your location with the route service. Voice recognition may use your device's speech service." })
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Text(when(language) { "ta" -> "Gemini காட்சி ஒப்புதல்"; "hi" -> "Gemini दृश्य सहमति"; else -> "Allow Gemini camera processing" }, modifier = Modifier.weight(1f))
                                    Switch(checked = cloudConsent, onCheckedChange = { cloudConsent = it; settings.edit().putBoolean("cloud_vision_consent", it).apply() })
                                }
                                PrimaryAction(when(language) { "ta" -> "தொடங்கு"; "hi" -> "शुरू करें"; else -> "Get started" }, "Open home") {
                                    welcomed = true; settings.edit().putBoolean("welcomed", true).apply(); screen = "home"
                                }
                            }
                            "home" -> {
                                Spacer(Modifier.height(48.dp))
                                Text(label("Ready to listen", "கேட்கத் தயார்"), style = MaterialTheme.typography.h5, color = ink)
                                Spacer(Modifier.height(24.dp))
                                Box(Modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                    Button(onClick = { speech.stop(); openVision() }, modifier = Modifier.size(220.dp), shape = CircleShape) {
                                        Text(when (language) { "ta" -> "●\nசுற்றுப்புறம்"; "hi" -> "●\nआसपास देखें"; else -> "●\nExplore" }, style = MaterialTheme.typography.h5)
                                    }
                                }
                                Spacer(Modifier.height(24.dp))
                                Text(when (language) { "ta" -> "‘சுற்றுப்புறத்தைப் பார்’, ‘பணத்தை எண்ணு’, அல்லது ‘உணவகத்திற்குப் போ’ என்று சொல்லுங்கள்."; "hi" -> "‘आसपास देखो’, ‘पैसे गिनो’ या ‘कैंटीन ले चलो’ बोलें।"; else -> "Try “Explore my surroundings”, “Count my money”, or “Take me to the canteen”." }, color = AccessPathColors.muted)
                                PrimaryAction(when (language) { "ta" -> "SRIT வளாக வரைபடம்"; "hi" -> "SRIT परिसर मानचित्र"; else -> "SRIT campus map" }, "Open live GPS campus navigation") { openSrit() }
                                PrimaryAction(getString(R.string.count_money), "Open currency scanner") { speech.stop(); startActivity(Intent(this@MainActivity, CurrencyScanActivity::class.java)) }
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Button(onClick = { speech.stop(); speechStatus = "Stopped" }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(when (language) { "ta" -> "நிறுத்து"; "hi" -> "रोकें"; else -> "Stop" }) }
                                    Button(onClick = { screen = "settings" }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(label("Settings", "அமைப்புகள்")) }
                                }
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
                            "outdoor" -> {
                                Text("OUTDOOR MAP • POSITION MUST BE VERIFIED", color = deepTeal)
                                Text("Nearby facilities", style = MaterialTheme.typography.h5, color = ink, fontWeight = FontWeight.Bold)
                                Text(outdoorStatus, color = ink)
                                Text("OpenStreetMap attributes and accessibility are unverified. This route is a plan, not live mobility guidance.", color = AccessPathColors.muted)
                                PrimaryAction("Search mapped facilities", "Send current location to ORS after consent") { discoverOutdoorPlaces() }
                                outdoorPlaces.forEachIndexed { index, place ->
                                    FeatureCard("${index + 1}. ${place.name}", "Mapped facility • ${place.category}") { planOutdoorRoute(place) }
                                }
                                outdoorRoute?.let { route ->
                                    Text("${outdoorDestination?.name ?: "Destination"} • ${route.distanceMeters.toInt()} mapped metres", style = MaterialTheme.typography.h6)
                                    OutdoorMap(route, outdoorFix)
                                    Text("Planned turns. Live turn guidance is paused until positioning is validated.", color = AccessPathColors.muted)
                                    route.steps.take(5).forEach { step -> Text(step, color = ink) }
                                    Text("© openrouteservice by HeiGIT • OpenStreetMap contributors", color = AccessPathColors.muted)
                                }
                                Button(onClick = { speech.stop(); ++outdoorRequestId; stopOutdoorTracking(); outdoorRoute = null; outdoorStatus = "Guidance stopped" }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Stop") }
                            }
                            "assistant" -> {
                                Text(label("AI assistant", "AI உதவியாளர்"), style = MaterialTheme.typography.h5)
                                StatusCard(label("Ask a general question. Your text is sent to a cloud AI service only when you tap Ask.", "நீங்கள் கேட்கும்போது உரை மட்டும் மேக AI சேவைக்கு அனுப்பப்படும்."))
                                OutlinedTextField(value = aiPrompt, onValueChange = { aiPrompt = it.take(500) }, label = { Text(label("Type a question", "கேள்வியை எழுதுங்கள்")) }, modifier = Modifier.fillMaxWidth(), maxLines = 4)
                                PrimaryAction(if (aiBusy) "Working…" else label("Ask AI", "AI யிடம் கேளுங்கள்"), "Send typed text") {
                                    if (!aiBusy && aiPrompt.isNotBlank()) {
                                        aiBusy = true
                                        aiResponse = "Connecting…"
                                        val question = aiPrompt
                                        Thread {
                                            val answer = try { deviceApi.ask(question) }
                                                catch (_: Exception) { "No current answer. Check your key or connection and try again." }
                                            runOnUiThread { aiResponse = answer; aiBusy = false }
                                        }.start()
                                    }
                                }
                                Text(aiResponse)
                                Text(label("No camera, microphone, or location data is sent in this demo.", "இந்தச் சோதனையில் கேமரா, குரல், இருப்பிடம் அனுப்பப்படாது."))
                            }
                            "settings" -> {
                                Text(label("Settings", "அமைப்புகள்"), style = MaterialTheme.typography.h5)
                                Text("API keys stay encrypted on this phone. Camera frames go directly to Gemini only after camera consent; location goes to openrouteservice only after location consent.")
                                OutlinedTextField(value = currencyUrlInput, onValueChange = { currencyUrlInput = it.take(240) }, label = { Text("Currency service URL") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                Button(onClick = {
                                    keyStatus = try { val url = CurrencyApi.validBaseUrl(currencyUrlInput); settings.edit().putString("currency_base_url", url).apply(); "Currency service URL saved." }
                                        catch (_: Exception) { "Enter a valid HTTPS currency service URL." }
                                }) { Text("Save currency URL") }
                                OutlinedTextField(value = geminiKeyInput, onValueChange = { geminiKeyInput = it.take(256) },
                                    label = { Text(if (deviceApi.hasKey("gemini")) "Replace Gemini key" else "Gemini API key") },
                                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                                Button(onClick = {
                                    keyStatus = try { deviceApi.saveKey("gemini", geminiKeyInput); geminiKeyInput = ""; "Gemini key saved on device." }
                                        catch (_: Exception) { "Key could not be saved." }
                                }, enabled = geminiKeyInput.isNotBlank()) { Text("Save Gemini key") }
                                OutlinedTextField(value = orsKeyInput, onValueChange = { orsKeyInput = it.take(256) },
                                    label = { Text(if (deviceApi.hasKey("ors")) "Replace outdoor route key" else "Outdoor route API key") },
                                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                                Button(onClick = {
                                    keyStatus = try { deviceApi.saveKey("ors", orsKeyInput); orsKeyInput = ""; "Outdoor route key saved on device." }
                                        catch (_: Exception) { "Key could not be saved." }
                                }, enabled = orsKeyInput.isNotBlank()) { Text("Save outdoor route key") }
                                if (keyStatus.isNotBlank()) Text(keyStatus)
                                PrimaryAction("English", "Select English") { language = "en"; AppLanguage.set(this@MainActivity, AppLanguage.ENGLISH); recreate() }
                                PrimaryAction("தமிழ்", "தமிழைத் தேர்ந்தெடுக்கவும்") { language = "ta"; AppLanguage.set(this@MainActivity, AppLanguage.TAMIL); recreate() }
                                PrimaryAction("हिन्दी", "हिन्दी चुनें") { language = "hi"; AppLanguage.set(this@MainActivity, AppLanguage.HINDI); recreate() }
                                PrimaryAction(when(language) { "ta" -> "அறிமுகத்தை மீண்டும் காண்க"; "hi" -> "परिचय फिर देखें"; else -> "Replay introduction" }, "Open onboarding") { screen = "welcome" }
                                PrimaryAction(if (slowSpeech) "Speech speed: slow" else "Speech speed: normal", "Change speech speed") { slowSpeech = !slowSpeech; settings.edit().putBoolean("slow_speech", slowSpeech).apply() }
                                PrimaryAction(if (vibration) "Vibration preference: on" else "Vibration preference: off", "Change vibration preference") { vibration = !vibration; settings.edit().putBoolean("vibration", vibration).apply() }
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Text("Cloud camera descriptions", modifier = Modifier.weight(1f))
                                    Switch(checked = cloudConsent, onCheckedChange = { cloudConsent = it; settings.edit().putBoolean("cloud_vision_consent", it).apply() })
                                }
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Text("Outdoor facility search and routes", modifier = Modifier.weight(1f))
                                    Switch(checked = outdoorConsent, onCheckedChange = { outdoorConsent = it; settings.edit().putBoolean("outdoor_location_consent", it).apply() })
                                }
                                Text("Outdoor requests go directly to openrouteservice after consent and a usable location fix.", color = AccessPathColors.muted)
                                Text("Consented camera descriptions and text questions go directly to Gemini. Device speech recognition may use its own network service.")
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

    override fun onStart() { super.onStart(); if (outdoorRoute != null) startOutdoorTracking() }
    override fun onStop() { stopOutdoorTracking(); speech.stop(); super.onStop() }
    override fun onDestroy() { outdoorExecutor.shutdownNow(); speech.stop(); speech.shutdown(); super.onDestroy() }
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

@Composable private fun OutdoorMap(route: OutdoorRoute, fix: Location?) {
    Canvas(Modifier.fillMaxWidth().height(250.dp).background(AccessPathColors.soft, RoundedCornerShape(18.dp)).padding(20.dp)) {
        val minLon = route.points.minOf { it.longitude }
        val maxLon = route.points.maxOf { it.longitude }
        val minLat = route.points.minOf { it.latitude }
        val maxLat = route.points.maxOf { it.latitude }
        val dx = (maxLon - minLon).coerceAtLeast(0.000001)
        val dy = (maxLat - minLat).coerceAtLeast(0.000001)
        val path = androidx.compose.ui.graphics.Path()
        route.points.forEachIndexed { index, point ->
            val x = (((point.longitude - minLon) / dx) * size.width).toFloat()
            val y = (((maxLat - point.latitude) / dy) * size.height).toFloat()
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, AccessPathColors.primary, style = Stroke(width = 8.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
        if (fix != null) {
            val x = (((fix.longitude - minLon) / dx) * size.width).toFloat()
            val y = (((maxLat - fix.latitude) / dy) * size.height).toFloat()
            if (x in 0f..size.width && y in 0f..size.height) {
                drawCircle(AccessPathColors.card, 13.dp.toPx(), Offset(x, y))
                drawCircle(AccessPathColors.highlight, 9.dp.toPx(), Offset(x, y))
            }
        }
    }
}
