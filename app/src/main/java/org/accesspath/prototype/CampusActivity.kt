package org.accesspath.prototype

import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.util.Locale

class CampusActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(AppLanguage.localized(newBase))
    private lateinit var speech: TextToSpeech
    private var speechReady by mutableStateOf(false)
    private var heard by mutableStateOf("")
    private var listening by mutableStateOf(false)
    private val voiceLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        listening = false
        heard = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
    }

    private fun speak(text: String) {
        if (!speechReady) return
        if (speech.setLanguage(Locale.forLanguageTag(AppLanguage.selected(this).speechTag)) < 0) return
        speech.speak(text, TextToSpeech.QUEUE_FLUSH, null, "campus-guidance")
    }

    private fun listen() {
        speech.stop()
        try {
            listening = true
            voiceLauncher.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, AppLanguage.selected(this@CampusActivity).speechTag)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a campus map command")
            })
        } catch (_: Exception) { listening = false; speak("Voice control is unavailable. Use the map controls.") }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(236, 254, 255)
        window.navigationBarColor = android.graphics.Color.rgb(236, 254, 255)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        speech = TextToSpeech(this) { speechReady = it == TextToSpeech.SUCCESS }
        val graph = try { CampusGraph(CampusPackReader.bundled(this)) } catch (_: Exception) { null }
        if (graph == null) {
            setContent { AccessPathTheme { Text("Campus map unavailable. Return to Home.", modifier = Modifier.padding(24.dp)) } }
            return
        }
        val initialDestination = intent.getStringExtra("destination")?.takeIf { id -> graph.facilities().any { it.id == id } }
        val initialProfile = runCatching { CampusProfile.valueOf(intent.getStringExtra("profile") ?: "ACCESSIBILITY_FIRST") }.getOrDefault(CampusProfile.ACCESSIBILITY_FIRST)
        setContent {
            var pin by remember { mutableStateOf(graph.snap(CampusPoint(5.0, 18.0))) }
            var destination by remember { mutableStateOf(initialDestination) }
            var profile by remember { mutableStateOf(initialProfile) }
            var blocked by remember { mutableStateOf(emptySet<String>()) }
            var currentIndex by remember { mutableIntStateOf(0) }
            var segmentProgress by remember { mutableFloatStateOf(0f) }
            var playing by remember { mutableStateOf(false) }
            var optionsExpanded by remember { mutableStateOf(false) }
            var hazardsConfirmed by remember { mutableStateOf(false) }
            var status by remember { mutableStateOf("Choose a destination.") }
            val accessibleRoute = remember(pin, destination, blocked) { destination?.let { graph.route(pin, it, CampusProfile.ACCESSIBILITY_FIRST, blocked) } }
            val shortestRoute = remember(pin, destination, blocked) { destination?.let { graph.route(pin, it, CampusProfile.SHORTEST, blocked) } }
            val selected = if (profile == CampusProfile.ACCESSIBILITY_FIRST) accessibleRoute else shortestRoute
            val currentPoint = selected?.points?.getOrNull(currentIndex.coerceAtMost((selected.points.lastIndex).coerceAtLeast(0)))?.point ?: pin.point

            fun describeRoute(route: CampusRoute?): String = if (route == null) "No mapped route."
                else "${route.meters.toInt()} sample map metres. About ${route.estimatedSeconds} seconds at an assumed 0.9 metres per second. ${if (route.hazards.isEmpty()) "No hazards are marked on this sample route." else "Mapped warnings: ${route.hazards.joinToString()}."}"
            LaunchedEffect(initialDestination, speechReady) {
                if (speechReady && initialDestination != null) {
                    val route = accessibleRoute
                    if (route != null) speak("${graph.facilities().first { it.id == initialDestination }.name}. ${CampusGuidance.instruction(route, 0)}")
                }
            }
            fun chooseDestination(id: String) {
                playing = false; segmentProgress = 0f; blocked = emptySet(); destination = id; currentIndex = 0; hazardsConfirmed = false
                val accessible = graph.route(pin, id, CampusProfile.ACCESSIBILITY_FIRST)
                status = CampusGuidance.instruction(accessible ?: return, 0)
                speak("${graph.facilities().first { it.id == id }.name}. $status")
            }
            fun chooseProfile(next: CampusProfile) {
                playing = false; profile = next; currentIndex = 0; hazardsConfirmed = false
                val route = if (next == CampusProfile.ACCESSIBILITY_FIRST) accessibleRoute else shortestRoute
                status = if (next == CampusProfile.SHORTEST && route?.hazards?.isNotEmpty() == true)
                    "Mapped ${route.hazards.joinToString()} ahead. Confirm before continuing."
                else CampusGuidance.instruction(route ?: return, currentIndex)
                speak(status)
            }
            fun advance() {
                val route = selected ?: return
                if (profile == CampusProfile.SHORTEST && route.hazards.isNotEmpty() && !hazardsConfirmed) {
                    status = "Confirm the mapped warning before continuing."; speak(status); playing = false; return
                }
                if (segmentProgress < 1f) segmentProgress = 1f
                else {
                    currentIndex = (currentIndex + 1).coerceAtMost(route.points.lastIndex)
                    segmentProgress = 0f
                    status = CampusGuidance.instruction(route, currentIndex)
                    if (currentIndex > 0) speak(status)
                    if (currentIndex == route.points.lastIndex) playing = false
                }
            }
            fun reroute() {
                val route = selected ?: return
                playing = false
                val candidate = route.segments.drop(currentIndex).firstNotNullOfOrNull { segment ->
                    val updated = blocked + segment.edgeId
                    val newPin = runCatching { graph.snap(currentPoint, updated) }.getOrNull() ?: return@firstNotNullOfOrNull null
                    if (kotlin.math.hypot(newPin.point.x - currentPoint.x, newPin.point.y - currentPoint.y) > 0.5) return@firstNotNullOfOrNull null
                    val alternative = destination?.let { graph.route(newPin, it, profile, updated) } ?: return@firstNotNullOfOrNull null
                    Triple(updated, newPin, alternative)
                }
                if (candidate == null) {
                    status = "No alternate route available. Paused."; speak(status); return
                }
                blocked = candidate.first; pin = candidate.second; currentIndex = 0; segmentProgress = 0f; hazardsConfirmed = false
                status = "Route changed. ${CampusGuidance.instruction(candidate.third, 0)}"
                speak("Blocked ahead. $status")
            }
            LaunchedEffect(playing, currentIndex, segmentProgress, selected) {
                if (playing && selected != null && currentIndex < selected.points.lastIndex) {
                    delay(1800)
                    segmentProgress = (segmentProgress + .025f).coerceAtMost(1f)
                    if (segmentProgress >= 1f) {
                        currentIndex = (currentIndex + 1).coerceAtMost(selected.points.lastIndex)
                        segmentProgress = 0f
                        status = CampusGuidance.instruction(selected, currentIndex)
                        if (currentIndex > 0) {
                            val turn = status.substringBefore(" toward").substringBefore(".")
                            if (turn != "Continue" && turn != "Continue straight") speak(status)
                        }
                        if (currentIndex == selected.points.lastIndex) playing = false
                    }
                }
            }
            LaunchedEffect(heard) {
                val phrase = heard
                if (phrase.isBlank()) return@LaunchedEffect
                heard = ""
                when (val command = VoiceCommandRouter.parse(phrase)) {
                    is VoiceCommand.CampusDestination -> chooseDestination(command.id)
                    is VoiceCommand.SritDestination -> if ("washroom" in command.name) chooseDestination("restroom") else speak("Choose a destination on this sample map.")
                    is VoiceCommand.CampusProfileChoice -> chooseProfile(command.profile)
                    VoiceCommand.CampusMap -> { status = "Sample campus map open. Position is simulated."; speak(status) }
                    VoiceCommand.CampusConfirmHazards -> { hazardsConfirmed = true; status = "Warning confirmed."; speak(status) }
                    VoiceCommand.CampusStartSimulation, VoiceCommand.Resume -> {
                        if (selected == null) { status = "Choose a destination first."; speak(status) }
                        else if (profile == CampusProfile.SHORTEST && selected.hazards.isNotEmpty() && !hazardsConfirmed) { status = "Confirm the mapped warning first."; speak(status) }
                        else { playing = true; status = CampusGuidance.instruction(selected, currentIndex); speak(status) }
                    }
                    VoiceCommand.CampusNextStep -> advance()
                    VoiceCommand.CampusReroute, VoiceCommand.Alternate -> reroute()
                    VoiceCommand.Pause -> { playing = false; speech.stop(); status = "Simulation paused." }
                    VoiceCommand.Repeat -> speak(status)
                    VoiceCommand.Stop, VoiceCommand.Home -> { playing = false; speech.stop(); finish() }
                    else -> speak("Say library, restroom, accessible route, shortest route, start, pause, repeat, reroute, or stop.")
                }
            }

            AccessPathTheme {
                Box(Modifier.fillMaxSize().background(AccessPathColors.soft)) {
                    CampusMapCanvas(graph, pin, accessibleRoute, shortestRoute, selected, currentIndex, segmentProgress, currentPoint, blocked, onPin = { point ->
                        playing = false; pin = graph.snap(point, blocked); currentIndex = 0; hazardsConfirmed = false
                        status = "Starting pin placed on the demo campus map. Position is not live."
                        speak(status)
                    }, modifier = Modifier.fillMaxSize())
                    Column(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(onClick = { playing = false; speech.stop(); finish() }, modifier = Modifier.heightIn(min = 52.dp)) { Text("Back") }
                            Card(Modifier.weight(1f), shape = RoundedCornerShape(18.dp), elevation = 4.dp, backgroundColor = AccessPathColors.card) {
                                Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                                    Text("Campus", style = MaterialTheme.typography.h6, color = AccessPathColors.text, fontWeight = FontWeight.Bold)
                    if (destination == null) Text("DEMO MAP · NO LIVE POSITION", color = AccessPathColors.primary, style = MaterialTheme.typography.caption)
                                }
                            }
                            Button(onClick = { listen() }, modifier = Modifier.widthIn(min = 76.dp).heightIn(min = 52.dp)) { Text(if (listening) "Listening" else "Speak", maxLines = 1) }
                        }
                        Card(shape = RoundedCornerShape(22.dp), elevation = 5.dp, backgroundColor = AccessPathColors.card) {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Text("NEXT DIRECTION", color = AccessPathColors.primary, style = MaterialTheme.typography.caption, fontWeight = FontWeight.Bold)
                                Text(if (selected == null) "Choose a destination" else CampusGuidance.instruction(selected, currentIndex),
                                    style = MaterialTheme.typography.h6, color = AccessPathColors.text, fontWeight = FontWeight.Bold,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(status, color = AccessPathColors.muted, style = MaterialTheme.typography.body2,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    Card(shape = RoundedCornerShape(22.dp), elevation = 5.dp, backgroundColor = AccessPathColors.card,
                        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp).heightIn(max = if (optionsExpanded) 305.dp else 185.dp)) {
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(destination?.let { graph.facilities().firstOrNull { node -> node.id == it }?.name } ?: "Destination", modifier = Modifier.weight(1f), color = AccessPathColors.text, fontWeight = FontWeight.Bold)
                                TextButton(onClick = { optionsExpanded = !optionsExpanded }) { Text(if (optionsExpanded) "Less" else "Route options") }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { chooseDestination("library") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Library") }
                                Button(onClick = { chooseDestination("restroom") }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Restroom") }
                            }
                            if (destination != null && !optionsExpanded) {
                                Text("${selected?.meters?.toInt() ?: "—"} m · ${if (profile == CampusProfile.ACCESSIBILITY_FIRST) "Accessible" else "Shortest"}", color = AccessPathColors.muted)
                            }
                            if (optionsExpanded) {
                            Text("Accessibility-first: ${accessibleRoute?.meters?.toInt() ?: "—"} m   •   Shortest: ${shortestRoute?.meters?.toInt() ?: "—"} m", color = AccessPathColors.muted)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { chooseProfile(CampusProfile.ACCESSIBILITY_FIRST) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(backgroundColor = if (profile == CampusProfile.ACCESSIBILITY_FIRST) AccessPathColors.primary else AccessPathColors.soft)) { Text("Accessible", color = if (profile == CampusProfile.ACCESSIBILITY_FIRST) Color.White else AccessPathColors.text) }
                                Button(onClick = { chooseProfile(CampusProfile.SHORTEST) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(backgroundColor = if (profile == CampusProfile.SHORTEST) AccessPathColors.warning else AccessPathColors.soft)) { Text("Shortest", color = if (profile == CampusProfile.SHORTEST) Color.White else AccessPathColors.text) }
                            }
                            if (profile == CampusProfile.SHORTEST && selected?.hazards?.isNotEmpty() == true && !hazardsConfirmed) {
                                Text("Caution: ${selected.hazards.joinToString()} ahead", color = AccessPathColors.warning, fontWeight = FontWeight.Bold)
                                Button(onClick = { hazardsConfirmed = true; speak("Warning confirmed.") }) { Text("Confirm warning") }
                            }
                            Text(text = "${selected?.meters?.toInt() ?: "—"} m · ${selected?.estimatedSeconds ?: "—"} s · ${selected?.hazards?.joinToString() ?: "Clear on map"}", color = AccessPathColors.muted, style = MaterialTheme.typography.body2)
                            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                Button(onClick = { playing = !playing }, enabled = selected != null && (profile != CampusProfile.SHORTEST || selected.hazards.isEmpty() || hazardsConfirmed), modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(if (playing) "Pause" else "Simulate") }
                                Button(onClick = { advance() }, enabled = selected != null, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Next") }
                                Button(onClick = { reroute() }, enabled = selected != null, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Reroute") }
                            }
                            Text(text = "Campus demo · indoor location unavailable", color = AccessPathColors.muted, style = MaterialTheme.typography.caption)
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStop() { speech.stop(); super.onStop() }
    override fun onDestroy() { speech.stop(); speech.shutdown(); super.onDestroy() }
}

@Composable private fun CampusMapCanvas(graph: CampusGraph, pin: CampusPin, accessible: CampusRoute?, shortest: CampusRoute?, selected: CampusRoute?, currentIndex: Int,
                                         segmentProgress: Float, current: CampusPoint, blocked: Set<String>, onPin: (CampusPoint) -> Unit, modifier: Modifier = Modifier) {
    val pack = graph.pack()
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val next = selected?.points?.getOrNull(currentIndex + 1)?.point
    val targetHeading = if (next == null) 0f else kotlin.math.atan2((current.x - next.x).toFloat(), (current.y - next.y).toFloat())
    val heading by animateFloatAsState(targetHeading, animationSpec = tween(650), label = "camera-heading")
    val segmentEnd = next ?: current
    val demoPosition = CampusPoint(current.x + (segmentEnd.x - current.x) * segmentProgress,
        current.y + (segmentEnd.y - current.y) * segmentProgress)
    val followX by animateFloatAsState(demoPosition.x.toFloat(), animationSpec = tween(1700, easing = LinearEasing), label = "camera-follow-x")
    val followY by animateFloatAsState(demoPosition.y.toFloat(), animationSpec = tween(1700, easing = LinearEasing), label = "camera-follow-y")
    val focus = CampusProjection(pack.width, pack.height, heading.toDouble()).project(CampusPoint(followX.toDouble(), followY.toDouble()))
    Canvas(modifier.background(AccessPathColors.soft, RoundedCornerShape(24.dp))
        .pointerInput(pack, zoom, pan) { detectTransformGestures { _, drag, scale, _ -> zoom = (zoom * scale).coerceIn(1f, 3f); pan += drag } }
        .pointerInput(pack, zoom, pan, followX, followY, heading) { detectTapGestures { tap ->
            val projection = CampusProjection(pack.width, pack.height, heading.toDouble())
            val used = size.width / pack.width.toFloat() * zoom
            val ox = size.width / 2f - focus.x.toFloat() * used + pan.x
            val oy = size.height * .58f - focus.y.toFloat() * used + pan.y
            val nodes = pack.nodes.associateBy { it.id }
            val nearest = pack.edges.flatMap { edge -> (0..20).map { step ->
                val a = nodes.getValue(edge.from).point; val b = nodes.getValue(edge.to).point
                val t = step / 20.0
                CampusPoint(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
            } }.minByOrNull { point ->
                val projected = projection.project(point)
                val dx = ox + projected.x * used - tap.x
                val dy = oy + projected.y * used - tap.y
                dx * dx + dy * dy
            }
            nearest?.let(onPin)
        } }) {
        val projection = CampusProjection(pack.width, pack.height, heading.toDouble())
        val used = size.width / pack.width.toFloat() * zoom
        val focus = projection.project(CampusPoint(followX.toDouble(), followY.toDouble()))
        val ox = size.width / 2f - focus.x.toFloat() * used + pan.x
        val oy = size.height * .58f - focus.y.toFloat() * used + pan.y
        fun p(point: CampusPoint, z: Double = 0.0): Offset {
            val projected = projection.project(point, z)
            return Offset(ox + projected.x.toFloat() * used, oy + projected.y.toFloat() * used)
        }
        fun polygon(points: List<Offset>): Path = Path().apply {
            moveTo(points.first().x, points.first().y)
            points.drop(1).forEach { lineTo(it.x, it.y) }
            close()
        }
        pack.rooms.forEach { room ->
            val corners = listOf(CampusPoint(room.x, room.y), CampusPoint(room.x + room.width, room.y),
                CampusPoint(room.x + room.width, room.y + room.height), CampusPoint(room.x, room.y + room.height))
            val floor = corners.map { p(it) }
            val roof = corners.map { p(it, 2.8) }
            drawPath(polygon(listOf(floor[2], floor[3], roof[3], roof[2])), AccessPathColors.secondary.copy(alpha = .55f))
            drawPath(polygon(listOf(floor[1], floor[2], roof[2], roof[1])), AccessPathColors.primary.copy(alpha = .36f))
            drawPath(polygon(roof), AccessPathColors.card)
            drawPath(polygon(roof), AccessPathColors.secondary, style = Stroke(2.dp.toPx()))
            val labelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.rgb(22, 78, 99)
                textSize = 7.dp.toPx()
                textAlign = android.graphics.Paint.Align.CENTER
                typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
            }
            val labelAt = p(CampusPoint(room.x + room.width / 2, room.y + room.height / 2), 2.8)
            drawContext.canvas.nativeCanvas.drawText(room.label, labelAt.x, labelAt.y, labelPaint)
        }
        val nodeById = pack.nodes.associateBy { it.id }
        pack.edges.forEach { edge ->
            val color = if (edge.id in blocked) AccessPathColors.warning else if (edge.hazards.isNotEmpty()) Color(0xFFDBA15C) else Color(0xFF9ADCEB)
            drawLine(color, p(nodeById.getValue(edge.from).point), p(nodeById.getValue(edge.to).point), strokeWidth = 9.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
        }
        fun routeLine(route: CampusRoute?, color: Color, width: Float, dashed: Boolean) {
            route ?: return
            route.points.zipWithNext().forEach { (a,b) -> drawLine(color, p(a.point), p(b.point), strokeWidth = width, cap = androidx.compose.ui.graphics.StrokeCap.Round,
                pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(16f, 11f)) else null) }
        }
        if (selected === shortest) {
            routeLine(accessible, AccessPathColors.primary.copy(alpha = .45f), 4.dp.toPx(), false)
            routeLine(shortest, AccessPathColors.warning, 7.dp.toPx(), true)
        } else {
            routeLine(shortest, AccessPathColors.warning.copy(alpha = .55f), 4.dp.toPx(), true)
            routeLine(accessible, AccessPathColors.primary, 7.dp.toPx(), false)
        }
        drawCircle(AccessPathColors.card, 11.dp.toPx(), p(pin.point))
        drawCircle(AccessPathColors.primary, 8.dp.toPx(), p(pin.point))
        val marker = CampusPoint(current.x + (next?.x?.minus(current.x) ?: 0.0) * segmentProgress,
            current.y + (next?.y?.minus(current.y) ?: 0.0) * segmentProgress)
        drawCircle(AccessPathColors.text, 16.dp.toPx(), p(marker))
        drawCircle(AccessPathColors.highlight, 11.dp.toPx(), p(marker))
        pack.nodes.filter { it.facility != null }.forEach { node -> drawCircle(AccessPathColors.card, 7.dp.toPx(), p(node.point)); drawCircle(AccessPathColors.secondary, 4.dp.toPx(), p(node.point)) }
    }
}
