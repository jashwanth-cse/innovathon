package org.accesspath.prototype

import android.Manifest
import android.animation.ValueAnimator
import android.content.Intent
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import android.os.SystemClock
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.util.Log
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.IntentSenderRequest
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationAvailability
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import com.google.android.gms.common.api.ResolvableApiException
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.expressions.Expression
import org.maplibre.geojson.FeatureCollection
import org.maplibre.android.style.sources.GeoJsonSource
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.max

/** GPS-only outdoor SRIT navigation. The legacy fictional campus remains a separate activity. */
class SritNavigationActivity : ComponentActivity(), SensorEventListener {
    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(AppLanguage.localized(newBase))
    private lateinit var campus: SritCampus
    private lateinit var mapView: MapView
    private var map: MapLibreMap? = null
    private var routeSource: GeoJsonSource? = null
    private var markerSource: GeoJsonSource? = null
    private var destinationSource: GeoJsonSource? = null
    private var markerPoint: CampusPoint? = null
    private var markerAnimation: ValueAnimator? = null
    private val fused by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private val locationManager by lazy { getSystemService(LOCATION_SERVICE) as LocationManager }
    private var gnssStatusCallback: GnssStatus.Callback? = null
    private var locationSettingsReady = false
    private var locationSettingsPrompted = false
    private var callback: LocationCallback? = null
    private val sensors by lazy { getSystemService(SENSOR_SERVICE) as SensorManager }
    private var heading by mutableFloatStateOf(0f)
    private var lastHeadingCameraAt = 0L
    private var fix by mutableStateOf<Location?>(null)
    private var gpsMessage by mutableStateOf("Finding GPS position…")
    private var gpsHealthy = false
    private var destination by mutableStateOf<SritPlace?>(null)
    private var route by mutableStateOf<CampusRoute?>(null)
    private var progress by mutableStateOf<SritProgress?>(null)
    private var paused by mutableStateOf(false)
    private var spokenInstruction by mutableStateOf("Choose a destination")
    private var lastTurnIndex = -1
    private var arrivalSamples = 0
    private var offRouteSamples = 0
    private var lastStopCueAt = 0L
    private fun stopCue() {
        val now = SystemClock.uptimeMillis()
        if (now - lastStopCueAt >= 10_000L) { GuidanceHaptics.play(this, GuidanceCue.STOP); lastStopCueAt = now }
    }
    private var lastAccepted: Location? = null
    private var lastFresh: Location? = null
    private lateinit var speech: TextToSpeech
    private var speechReady = false
    private var listening by mutableStateOf(false)
    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true) checkLocationSettings()
        else gpsMessage = "Enable precise location for campus guidance."
    }
    private val settingsResolution = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            locationSettingsReady = true
            startGps()
        } else gpsMessage = "Enable device location and Location Accuracy to use nearby signals."
    }
    private val voice = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        listening = false
        val phrase = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
        if (phrase.isNotBlank()) onCommand(phrase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        campus = SritCampus.load(this)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        speech = TextToSpeech(this) { speechReady = it == TextToSpeech.SUCCESS }
        MapLibre.getInstance(this)
        mapView = MapView(this)
        mapView.onCreate(savedInstanceState)
        mapView.getMapAsync { ready ->
            map = ready
            ready.setStyle("https://tiles.openfreemap.org/styles/positron") { style ->
                if (style.getSource("openmaptiles") != null) {
                    style.addLayer(FillExtrusionLayer("srit-known-buildings", "openmaptiles")
                        .withSourceLayer("building")
                        .withFilter(Expression.has("render_height"))
                        .withProperties(fillExtrusionColor("#CFFAFE"), fillExtrusionOpacity(.85f),
                                        fillExtrusionHeight(Expression.get("render_height"))))
                }
                val kml = JSONObject(assets.open("srit-campus.geojson").bufferedReader().use { it.readText() })
                val features = kml.getJSONArray("features")
                val paths = JSONArray(); val places = JSONArray()
                for (index in 0 until features.length()) {
                    val feature = features.getJSONObject(index)
                    if (feature.getJSONObject("geometry").getString("type") == "LineString") paths.put(feature)
                    else places.put(feature)
                }
                style.addSource(GeoJsonSource("srit-path-data", FeatureCollection.fromJson(
                    JSONObject().put("type", "FeatureCollection").put("features", paths).toString())))
                style.addLayer(LineLayer("srit-paths", "srit-path-data").withProperties(
                    lineColor("#0E7490"), lineWidth(4f), lineOpacity(.75f)))
                for (index in 0 until places.length()) {
                    val feature = places.getJSONObject(index)
                    val label = GuidanceLanguage.place(feature.getJSONObject("properties").getString("name"), AppLanguage.selected(this@SritNavigationActivity))
                    val sourceId = "srit-place-$index"
                    val imageId = "srit-label-$index"
                    style.addSource(GeoJsonSource(sourceId, FeatureCollection.fromJson(
                        JSONObject().put("type", "FeatureCollection").put("features", JSONArray().put(feature)).toString())))
                    style.addImage(imageId, placeLabelBitmap(label))
                    style.addLayer(SymbolLayer("srit-place-label-$index", sourceId).withProperties(
                        iconImage(imageId), iconAllowOverlap(true), iconIgnorePlacement(true), iconAnchor("bottom")))
                }
                destinationSource = GeoJsonSource("srit-destination", FeatureCollection.fromJson(emptyCollection()))
                style.addSource(destinationSource!!)
                style.addLayer(CircleLayer("srit-destination-pin", "srit-destination").withProperties(
                    circleColor("#0E7490"), circleRadius(13f), circleStrokeColor("#FFFFFF"), circleStrokeWidth(4f)))
                updateDestinationLayer()
                routeSource = GeoJsonSource("srit-route", FeatureCollection.fromJson(emptyCollection()))
                style.addSource(routeSource!!)
                style.addLayer(LineLayer("srit-route-glow", "srit-route").withProperties(
                    lineColor("#CFFAFE"), lineWidth(15f), lineOpacity(.9f)))
                style.addLayer(LineLayer("srit-route-line", "srit-route").withProperties(
                    lineColor("#0E7490"), lineWidth(8f)))
                markerSource = GeoJsonSource("srit-position", FeatureCollection.fromJson(emptyCollection()))
                style.addSource(markerSource!!)
                style.addImage("srit-nav-arrow", arrowBitmap())
                style.addLayer(SymbolLayer("srit-position-arrow", "srit-position").withProperties(
                    iconImage("srit-nav-arrow"), iconAllowOverlap(true), iconRotationAlignment("viewport")))
                updateRouteLayer()
                markerPoint?.let(::renderMarker)
                ready.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder()
                    .target(LatLng(10.94095, 76.9009)).zoom(16.4).tilt(50.0).build()))
            }
        }
        intent.getStringExtra("destination")?.let { phrase ->
            destination = campus.matchDestination(phrase)
            if (destination != null) spokenInstruction = "Finding GPS position…"
        }
        setContent {
            LaunchedEffect(Unit) {
                while (true) {
                    delay(3000)
                    val latest = lastFresh
                    if (latest != null && SritFixPolicy.guidanceStale((SystemClock.elapsedRealtimeNanos() - latest.elapsedRealtimeNanos) / 1_000_000)) {
                        markUncertain("GPS position is stale. Stop and assess.")
                    }
                }
            }
            AccessPathTheme {
                Box(Modifier.fillMaxSize().background(AccessPathColors.soft)) {
                    AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
                    Column(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(14.dp),
                           verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Card(shape = RoundedCornerShape(24.dp), elevation = 7.dp, backgroundColor = AccessPathColors.card) {
                            Column(Modifier.fillMaxWidth().padding(18.dp)) {
                                Button(onClick = { speech.stop(); finish() }, modifier = Modifier.heightIn(min = 56.dp)) { Text("‹") }
                                Text(destination?.let { GuidanceLanguage.place(it.name, AppLanguage.selected(this@SritNavigationActivity)) } ?: "SRIT Campus", color = AccessPathColors.primary,
                                     style = MaterialTheme.typography.subtitle1, fontWeight = FontWeight.Bold)
                                Text(if (paused) when(AppLanguage.selected(this@SritNavigationActivity)) { AppLanguage.TAMIL -> "வழிகாட்டல் இடைநிறுத்தப்பட்டது"; AppLanguage.HINDI -> "मार्गदर्शन रुका है"; else -> "Guidance paused" } else spokenInstruction,
                                     color = AccessPathColors.text, style = MaterialTheme.typography.h6,
                                     fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                val remaining = progress?.remainingMeters
                                if (remaining != null && !paused) Text(when(AppLanguage.selected(this@SritNavigationActivity)) { AppLanguage.TAMIL -> "சுமார் ${remaining.toInt()} மீட்டர் மீதம்"; AppLanguage.HINDI -> "लगभग ${remaining.toInt()} मीटर शेष"; else -> "About ${remaining.toInt()} m remaining" },
                                    color = AccessPathColors.muted, style = MaterialTheme.typography.body1)
                                Text(gpsMessage, color = AccessPathColors.muted, style = MaterialTheme.typography.caption,
                                     maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = ::listen, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                            Text(when(AppLanguage.selected(this@SritNavigationActivity)) { AppLanguage.TAMIL -> if(listening) "கேட்கிறது" else "பேசுங்கள்"; AppLanguage.HINDI -> if(listening) "सुन रहा है" else "बोलें"; else -> if(listening) "Listening" else "Speak" })
                        }
                        Button(onClick = { if (paused) resume() else pause() }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                            Text(if (paused) "Resume" else "Pause")
                        }
                        Button(onClick = { speech.stop(); finish() }, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                            Text("Stop")
                        }
                    }
                    if (destination == null) {
                        Card(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 18.dp, end = 18.dp, bottom = 110.dp), shape = RoundedCornerShape(20.dp),
                             elevation = 5.dp, backgroundColor = AccessPathColors.card) {
                            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Where to?", style = MaterialTheme.typography.h6, color = AccessPathColors.text)
                                Text("Say a place, such as Canteen or Auditorium.", color = AccessPathColors.muted,
                                     maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { choose("Canteen") }) { Text("Canteen") }
                                    Button(onClick = { choose("Washroom") }) { Text("Washroom") }
                                }
                            }
                        }
                    }
                    Text("© OpenFreeMap · © OpenStreetMap contributors", color = AccessPathColors.muted,
                         style = MaterialTheme.typography.caption,
                         modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 83.dp))
                }
            }
        }
        ensureGps()
    }

    private fun emptyCollection() = """{"type":"FeatureCollection","features":[]}"""
    private fun arrowBitmap(): android.graphics.Bitmap {
        val bitmap = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        val path = android.graphics.Path().apply {
            moveTo(48f, 8f); lineTo(83f, 82f); lineTo(48f, 66f); lineTo(13f, 82f); close()
        }
        val outline = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE; style = android.graphics.Paint.Style.STROKE; strokeWidth = 7f
        }
        val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(14, 116, 144); style = android.graphics.Paint.Style.FILL
        }
        canvas.drawPath(path, outline); canvas.drawPath(path, fill)
        return bitmap
    }
    private fun placeLabelBitmap(label: String): android.graphics.Bitmap {
        val font = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(22, 78, 99); textSize = 28f; isFakeBoldText = true
        }
        val width = (font.measureText(label) + 36).toInt().coerceAtLeast(70)
        val bitmap = android.graphics.Bitmap.createBitmap(width, 64, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        val background = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
        }
        val border = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(14, 116, 144)
            style = android.graphics.Paint.Style.STROKE; strokeWidth = 3f
        }
        val rect = android.graphics.RectF(2f, 2f, width - 2f, 50f)
        canvas.drawRoundRect(rect, 16f, 16f, background)
        canvas.drawRoundRect(rect, 16f, 16f, border)
        canvas.drawText(label, 18f, 35f, font)
        return bitmap
    }
    private fun speak(message: String) {
        spokenInstruction = message
        if (speechReady && speech.setLanguage(Locale.forLanguageTag(AppLanguage.selected(this).speechTag)) >= 0) speech.speak(message, TextToSpeech.QUEUE_FLUSH, null, "srit-guidance")
        else if (speechReady) gpsMessage = getString(R.string.speech_unavailable)
    }
    private fun listen() {
        speech.stop()
        try {
            listening = true
            voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, AppLanguage.selected(this@SritNavigationActivity).speechTag)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a campus destination or navigation command")
            })
        } catch (_: Exception) { listening = false; gpsMessage = "Voice input unavailable. Use the map controls." }
    }
    private fun onCommand(phrase: String) {
        when {
            phrase.contains("stop", true) || phrase.contains("home", true) -> { speech.stop(); finish() }
            phrase.contains("pause", true) -> pause()
            phrase.contains("resume", true) || phrase.contains("continue", true) -> resume()
            phrase.contains("repeat", true) -> speak(spokenInstruction)
            phrase.contains("reroute", true) || phrase.contains("blocked", true) -> reroute()
            phrase.contains("accessible", true) -> speak("Accessibility details are not verified for these paths.")
            else -> choose(phrase)
        }
    }
    private fun choose(phrase: String) {
        val place = campus.matchDestination(phrase)
        if (place == null) { speak(when(AppLanguage.selected(this)) { AppLanguage.TAMIL -> "அந்த இடம் வளாக வரைபடத்தில் இல்லை."; AppLanguage.HINDI -> "वह स्थान परिसर के मानचित्र में नहीं है।"; else -> "That destination is not on the campus map." }); return }
        destination = place
        updateDestinationLayer()
        paused = false
        reroute()
    }
    private fun pause() { paused = true; speech.stop(); gpsMessage = "Guidance paused" }
    private fun resume() { paused = false; gpsMessage = "Checking GPS position…"; lastAccepted = null; lastFresh = null }
    private fun markUncertain(message: String) {
        val wasHealthy = gpsHealthy
        gpsHealthy = false
        progress = null
        gpsMessage = message
        spokenInstruction = "Stop and assess your surroundings"
        if (wasHealthy) { stopCue(); speak(message) }
    }

    private fun reroute() {
        val place = destination ?: return
        val current = lastFresh ?: fix
        val age = current?.let { (SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos) / 1_000_000 }
        if (current == null || !current.hasAccuracy() || age == null || !SritFixPolicy.usableForRoute(age, current.accuracy)) {
            route = null; progress = null; gpsMessage = when(AppLanguage.selected(this)) { AppLanguage.TAMIL -> "துல்லியமான இருப்பிடத் தகவலுக்காகக் காத்திருக்கிறது. வழிகாட்டல் நிறுத்தப்பட்டுள்ளது."; AppLanguage.HINDI -> "सटीक स्थान की प्रतीक्षा है। मार्गदर्शन रुका हुआ है।"; else -> "Waiting for an accurate GPS position before routing." }
            return
        }
        val point = campus.local(current.longitude, current.latitude)
        val pin = campus.graph.snap(point, requireVerifiedAccessible = false)
        if (hypot(point.x - pin.point.x, point.y - pin.point.y) > max(8.0, current.accuracy.toDouble())) {
            route = null; progress = null; gpsMessage = "Position is away from the mapped paths. Stop and assess."
            return
        }
        route = campus.graph.route(pin, place.approachNode, CampusProfile.SHORTEST)
        progress = null; arrivalSamples = 0; offRouteSamples = 0; lastTurnIndex = -1
        updateRouteLayer()
        if (route == null) speak("No mapped walking route to ${place.name}.")
        else {
            speak(when(AppLanguage.selected(this)) { AppLanguage.TAMIL -> "${GuidanceLanguage.place(place.name, AppLanguage.TAMIL)} செல்ல வரைபடப் பாதை கிடைத்தது. நுழைவிடம் சரிபார்க்கப்படவில்லை."; AppLanguage.HINDI -> "${GuidanceLanguage.place(place.name, AppLanguage.HINDI)} तक मानचित्र मार्ग मिला। प्रवेश द्वार सत्यापित नहीं है।"; else -> "Route to ${place.name}. Follow the mapped path; its entrance is not verified." })
            progress = SritRouteTracker.project(route!!, point)
            updateMarker(progress!!.matched)
        }
    }

    private fun ensureGps() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) checkLocationSettings()
        else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }
    private fun checkLocationSettings() {
        if (locationSettingsReady) { startGps(); return }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L).build()
        val balanced = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 3000L).build()
        val settings = LocationSettingsRequest.Builder().addLocationRequest(request).addLocationRequest(balanced).build()
        LocationServices.getSettingsClient(this).checkLocationSettings(settings)
            .addOnSuccessListener {
                locationSettingsReady = true
                startGps()
                LocationServices.getSettingsClient(this).isGoogleLocationAccuracyEnabled
                    .addOnSuccessListener { enabled ->
                        if (!enabled) gpsMessage = "Enable Location Accuracy for Wi-Fi and mobile positioning."
                    }
            }
            .addOnFailureListener { error ->
                if (error is ResolvableApiException && !locationSettingsPrompted) {
                    locationSettingsPrompted = true
                    settingsResolution.launch(IntentSenderRequest.Builder(error.resolution).build())
                } else gpsMessage = "Enable device location and Location Accuracy to use nearby signals."
            }
    }
    @Suppress("MissingPermission")
    private fun startGps() {
        if (callback != null) return
        val listener = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.locations.forEach(::acceptFix)
            }
            override fun onLocationAvailability(availability: LocationAvailability) {
                if (!availability.isLocationAvailable && lastFresh == null)
                    gpsMessage = "Waiting for location signals. Try an open outdoor area."
            }
        }
        callback = listener
        fused.requestLocationUpdates(LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
            .setMinUpdateIntervalMillis(500L).setMaxUpdateAgeMillis(0L).setWaitForAccurateLocation(true).build(), listener, mainLooper)
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val gnss = object : GnssStatus.Callback() {
                override fun onSatelliteStatusChanged(status: GnssStatus) {
                    if (BuildConfig.DEBUG) {
                        var used = 0
                        for (index in 0 until status.satelliteCount) if (status.usedInFix(index)) used++
                        Log.i("AccessPathLocation", "satellitesVisible=${status.satelliteCount} satellitesUsed=$used")
                    }
                }
            }
            gnssStatusCallback = gnss
            runCatching { locationManager.registerGnssStatusCallback(mainExecutor, gnss) }
        }
    }
    private fun acceptFix(location: Location) {
        val age = (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000
        if (BuildConfig.DEBUG) Log.i("AccessPathLocation", "provider=${location.provider} ageMs=$age accuracyM=${if (location.hasAccuracy()) location.accuracy else -1f}")
        if (!location.hasAccuracy() || !SritFixPolicy.usableForRoute(age, location.accuracy)) {
            val freshAge = lastFresh?.let { (SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos) / 1_000_000 }
            if (SritFixPolicy.guidanceStale(freshAge)) {
                markUncertain(if (location.hasAccuracy() && age in 0..5_000)
                    "Position accuracy about ${location.accuracy.toInt()} m. Waiting for a more precise fix."
                    else "Waiting for a fresh location fix. Stop and assess.")
            }
            return
        }
        lastFresh = location
        val campusPoint = campus.local(location.longitude, location.latitude)
        val nearby = campus.graph.snap(campusPoint, requireVerifiedAccessible = false)
        if (hypot(campusPoint.x - nearby.point.x, campusPoint.y - nearby.point.y) > 25.0) {
            markUncertain("Outside the mapped campus paths. Stop and assess.")
            return
        }
        gpsHealthy = true
        gpsMessage = "Position accuracy about ${location.accuracy.toInt()} m · mapped paths only"
        val previous = lastAccepted
        if (previous != null && !OutdoorFixFilter.accept(age, location.accuracy, location.distanceTo(previous))) {
            if (route == null && destination != null) reroute()
            return
        }
        lastAccepted = location
        fix = location
        if (location.hasBearing() && location.speed > .7f) heading = location.bearing
        val active = route
        if (active == null || paused) {
            updateMarker(nearby.point)
            if (active == null && destination != null) reroute()
            return
        }
        val candidate = SritRouteTracker.project(active, campusPoint)
        if (candidate.offRouteMeters > max(8.0, location.accuracy.toDouble())) {
            offRouteSamples++
            if (offRouteSamples >= 2) {
                gpsMessage = "Off mapped route. Stop and assess; recalculating."
                stopCue()
                reroute()
            }
            return
        }
        offRouteSamples = 0
        val old = progress
        if (old != null && candidate.alongMeters + 5 < old.alongMeters) return
        progress = candidate
        if (!paused) spokenInstruction = GuidanceLanguage.direction(candidate.direction, AppLanguage.selected(this))
        updateMarker(candidate.matched)
        if (candidate.arrived && location.accuracy <= 6f) {
            arrivalSamples++
            if (arrivalSamples >= 2) { GuidanceHaptics.play(this, GuidanceCue.ARRIVAL); speak("Near ${destination?.name}. Confirm the entrance before proceeding."); paused = true }
        } else arrivalSamples = 0
        if (!paused && candidate.nextIndex != lastTurnIndex) {
            val distanceToTurn = active.points.take(candidate.nextIndex + 1).zipWithNext().sumOf { (a, b) ->
                hypot(a.point.x - b.point.x, a.point.y - b.point.y)
            } - candidate.alongMeters
            if (distanceToTurn in 0.0..20.0 && location.accuracy <= 8f) {
                val turn = SritRouteTracker.turnAt(active, candidate.nextIndex)
                if (turn != "Continue straight" && turn != "Continue") {
                    GuidanceHaptics.play(this, if (turn == "Turn left") GuidanceCue.LEFT else GuidanceCue.RIGHT)
                    speak(GuidanceLanguage.approachingTurn(distanceToTurn.toInt(), turn, AppLanguage.selected(this)))
                    lastTurnIndex = candidate.nextIndex
                }
            }
        }
    }
    private fun updateMarker(point: CampusPoint) {
        val from = markerPoint ?: point
        markerAnimation?.cancel()
        markerPoint = point
        markerAnimation = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
            addUpdateListener { animation ->
                val fraction = animation.animatedValue as Float
                renderMarker(CampusPoint(from.x + (point.x - from.x) * fraction,
                                         from.y + (point.y - from.y) * fraction))
            }
            start()
        }
        val (lon, lat) = campus.geographic(point)
        map?.setPadding(0, resources.displayMetrics.heightPixels / 3, 0, 0)
        map?.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder()
            .target(LatLng(lat, lon)).zoom(18.4).tilt(55.0).bearing(heading.toDouble()).build()), 900)
    }
    private fun renderMarker(point: CampusPoint) {
        val (lon, lat) = campus.geographic(point)
        val geojson = JSONObject().put("type", "FeatureCollection").put("features", JSONArray().put(
            JSONObject().put("type", "Feature").put("properties", JSONObject()).put("geometry",
                JSONObject().put("type", "Point").put("coordinates", JSONArray().put(lon).put(lat))))).toString()
        markerSource?.setGeoJson(geojson)
    }
    private fun updateRouteLayer() {
        val current = route
        val features = JSONArray()
        if (current != null) {
            val coordinates = JSONArray()
            current.points.forEach { point ->
                val (lon, lat) = campus.geographic(point.point)
                coordinates.put(JSONArray().put(lon).put(lat))
            }
            features.put(JSONObject().put("type", "Feature").put("properties", JSONObject()).put("geometry",
                JSONObject().put("type", "LineString").put("coordinates", coordinates)))
        }
        routeSource?.setGeoJson(JSONObject().put("type", "FeatureCollection").put("features", features).toString())
    }
    private fun updateDestinationLayer() {
        val place = destination
        val features = JSONArray()
        if (place != null) features.put(JSONObject().put("type", "Feature").put("properties", JSONObject()).put("geometry",
            JSONObject().put("type", "Point").put("coordinates", JSONArray().put(place.longitude).put(place.latitude))))
        destinationSource?.setGeoJson(JSONObject().put("type", "FeatureCollection").put("features", features).toString())
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR || fix?.hasBearing() == true && (fix?.speed ?: 0f) > .7f) return
        val matrix = FloatArray(9); val orientation = FloatArray(3)
        SensorManager.getRotationMatrixFromVector(matrix, event.values)
        SensorManager.getOrientation(matrix, orientation)
        val degrees = ((Math.toDegrees(orientation[0].toDouble()) + 360) % 360).toFloat()
        val delta = kotlin.math.abs(((degrees - heading + 540f) % 360f) - 180f)
        if (delta > 3f) heading = degrees
        val now = SystemClock.uptimeMillis()
        if (delta > 8f && now - lastHeadingCameraAt > 600L && markerPoint != null) {
            lastHeadingCameraAt = now
            map?.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder()
                .target(map?.cameraPosition?.target ?: return).zoom(map?.cameraPosition?.zoom ?: 18.4)
                .tilt(55.0).bearing(heading.toDouble()).build()), 500)
        }
    }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    override fun onStart() {
        super.onStart(); mapView.onStart()
        sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        if (locationSettingsReady && ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) startGps()
    }
    override fun onResume() { super.onResume(); mapView.onResume() }
    override fun onPause() { mapView.onPause(); speech.stop(); super.onPause() }
    override fun onStop() {
        callback?.let { fused.removeLocationUpdates(it) }; callback = null
        gnssStatusCallback?.let { locationManager.unregisterGnssStatusCallback(it) }; gnssStatusCallback = null
        sensors.unregisterListener(this); mapView.onStop(); super.onStop()
    }
    override fun onSaveInstanceState(outState: Bundle) { mapView.onSaveInstanceState(outState); super.onSaveInstanceState(outState) }
    override fun onLowMemory() { super.onLowMemory(); mapView.onLowMemory() }
    override fun onDestroy() { markerAnimation?.cancel(); mapView.onDestroy(); speech.shutdown(); super.onDestroy() }
}
