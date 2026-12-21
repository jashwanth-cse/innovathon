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
        speech.language = Locale.US
        speech.speak(text, TextToSpeech.QUEUE_FLUSH, null, "campus-guidance")
    }

    private fun listen() {
        speech.stop()
        try {
            listening = true
            voiceLauncher.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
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
            var playing by remember { mutableStateOf(false) }
            var optionsExpanded by remember { mutableStateOf(false) }
            var hazardsConfirmed by remember { mutableStateOf(false) }
            var status by remember { mutableStateOf("Position is simulated. Tap a corridor to move the starting pin.") }
            val accessibleRoute = remember(pin, destination, blocked) { destination?.let { graph.route(pin, it, CampusProfile.ACCESSIBILITY_FIRST, blocked) } }
            val shortestRoute = remember(pin, destination, blocked) { destination?.let { graph.route(pin, it, CampusProfile.SHORTEST, blocked) } }
            val selected = if (profile == CampusProfile.ACCESSIBILITY_FIRST) accessibleRoute else shortestRoute
            val currentPoint = selected?.points?.getOrNull(currentIndex.coerceAtMost((selected.points.lastIndex).coerceAtLeast(0)))?.point ?: pin.point

            fun describeRoute(route: CampusRoute?): String = if (route == null) "No mapped route."
                else "${route.meters.toInt()} sample map metres. About ${route.estimatedSeconds} seconds at an assumed 0.9 metres per second. ${if (route.hazards.isEmpty()) "No hazards are marked on this sample route." else "Mapped warnings: ${route.hazards.joinToString()}."}"
            LaunchedEffect(initialDestination, speechReady) {
                if (speechReady && initialDestination != null) {
                    speak("${graph.facilities().first { it.id == initialDestination }.name} selected on the fictional campus map. Position is simulated. Accessibility first: ${describeRoute(accessibleRoute)} Shortest: ${describeRoute(shortestRoute)}")
                }
            }
            fun chooseDestination(id: String) {
                playing = false; blocked = emptySet(); destination = id; currentIndex = 0; hazardsConfirmed = false
                val accessible = graph.route(pin, id, CampusProfile.ACCESSIBILITY_FIRST)
                val shortest = graph.route(pin, id, CampusProfile.SHORTEST)
                status = "${graph.facilities().first { it.id == id }.name} selected. Simulated starting pin."
                speak("${status} Accessibility first: ${describeRoute(accessible)} Shortest: ${describeRoute(shortest)}")
            }
            fun chooseProfile(next: CampusProfile) {
                playing = false; profile = next; currentIndex = 0; hazardsConfirmed = false
                val route = if (next == CampusProfile.ACCESSIBILITY_FIRST) accessibleRoute else shortestRoute
                status = if (next == CampusProfile.SHORTEST && route?.hazards?.isNotEmpty() == true)
                    "Shortest route has mapped ${route.hazards.joinToString()}. Confirm these warnings before simulation."
                else "${if (next == CampusProfile.ACCESSIBILITY_FIRST) "Accessibility-first" else "Shortest"} sample route selected."
                speak(status + " " + describeRoute(route))
            }
            fun advance() {
                val route = selected ?: return
                if (profile == CampusProfile.SHORTEST && route.hazards.isNotEmpty() && !hazardsConfirmed) {
                    status = "Confirm mapped hazards before simulating the shortest route."; speak(status); playing = false; return
                }
                currentIndex = (currentIndex + 1).coerceAtMost(route.points.lastIndex)
                status = CampusGuidance.instruction(route, currentIndex)
                speak(status)
                if (currentIndex == route.points.lastIndex) playing = false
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
                    status = "No alternative in this sample map. Simulation paused."; speak(status); return
                }
                blocked = candidate.first; pin = candidate.second; currentIndex = 0; hazardsConfirmed = false
                status = "Simulated corridor blockage. Route recalculated from the simulated pin. ${describeRoute(candidate.third)}"
                speak(status)
            }
            LaunchedEffect(playing, currentIndex, selected) {
                if (playing && selected != null && currentIndex < selected.points.lastIndex) {
                    delay(2200)
                    advance()
                }
            }
            LaunchedEffect(heard) {
                val phrase = heard
                if (phrase.isBlank()) return@LaunchedEffect
                heard = ""
                when (val command = VoiceCommandRouter.parse(phrase)) {
                    is VoiceCommand.CampusDestination -> chooseDestination(command.id)
                    is VoiceCommand.CampusProfileChoice -> chooseProfile(command.profile)
                    VoiceCommand.CampusMap -> { status = "Sample campus map open. Position is simulated."; speak(status) }
                    VoiceCommand.CampusConfirmHazards -> { hazardsConfirmed = true; status = "Mapped warnings confirmed for simulation only."; speak(status) }
                    VoiceCommand.CampusStartSimulation, VoiceCommand.Resume -> {
                        if (selected == null) { status = "Choose a destination first."; speak(status) }
                        else if (profile == CampusProfile.SHORTEST && selected.hazards.isNotEmpty() && !hazardsConfirmed) { status = "Confirm mapped hazards first."; speak(status) }
                        else { playing = true; status = CampusGuidance.instruction(selected, currentIndex); speak(status) }
                    }
                    VoiceCommand.CampusNextStep -> advance()
                    VoiceCommand.CampusReroute, VoiceCommand.Alternate -> reroute()
                    VoiceCommand.Pause -> { playing = false; speech.stop(); status = "Simulation paused." }
                    VoiceCommand.Repeat -> speak(status)
                    VoiceCommand.Stop, VoiceCommand.Home -> { playing = false; speech.stop(); finish() }
                    else -> speak("Try library, restroom, accessible route, shortest route, start simulation, next step, reroute, or stop.")
                }
            }

            AccessPathTheme {
                Box(Modifier.fillMaxSize().background(AccessPathColors.soft)) {
                    CampusMapCanvas(graph, pin, accessibleRoute, shortestRoute, selected, currentIndex, currentPoint, blocked, onPin = { point ->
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
                                    Text("DEMO MAP · NO LIVE POSITION", color = AccessPathColors.primary, style = MaterialTheme.typography.caption)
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
                                Text("${selected?.meters?.toInt() ?: "—"} m on demo map · ${if (profile == CampusProfile.ACCESSIBILITY_FIRST) "Accessibility-first" else "Shortest"}", color = AccessPathColors.muted)
                            }
                            if (optionsExpanded) {
                            Text("Accessibility-first: ${accessibleRoute?.meters?.toInt() ?: "—"} m   •   Shortest: ${shortestRoute?.meters?.toInt() ?: "—"} m", color = AccessPathColors.muted)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { chooseProfile(CampusProfile.ACCESSIBILITY_FIRST) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(backgroundColor = if (profile == CampusProfile.ACCESSIBILITY_FIRST) AccessPathColors.primary else AccessPathColors.soft)) { Text("Accessible", color = if (profile == CampusProfile.ACCESSIBILITY_FIRST) Color.White else AccessPathColors.text) }
                                Button(onClick = { chooseProfile(CampusProfile.SHORTEST) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(backgroundColor = if (profile == CampusProfile.SHORTEST) AccessPathColors.warning else AccessPathColors.soft)) { Text("Shortest", color = if (profile == CampusProfile.SHORTEST) Color.White else AccessPathColors.text) }
                            }
                            if (profile == CampusProfile.SHORTEST && selected?.hazards?.isNotEmpty() == true && !hazardsConfirmed) {
                                Text("Mapped sample warnings: ${selected.hazards.joinToString()}", color = AccessPathColors.warning, fontWeight = FontWeight.Bold)
                                Button(onClick = { hazardsConfirmed = true; speak("Mapped warnings confirmed for simulation only.") }) { Text("Confirm mapped warnings") }
                            }
                            Text("${selected?.meters?.toInt() ?: "—"} sample m · ${selected?.estimatedSeconds ?: "—"} s at assumed 0.9 m/s · ${selected?.hazards?.joinToString() ?: "No mapped warnings"}", color = AccessPathColors.muted, style = MaterialTheme.typography.body2)
                            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                Button(onClick = { playing = !playing }, enabled = selected != null && (profile != CampusProfile.SHORTEST || selected.hazards.isEmpty() || hazardsConfirmed), modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(if (playing) "Pause" else "Simulate") }
                                Button(onClick = { advance() }, enabled = selected != null, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Next") }
                                Button(onClick = { reroute() }, enabled = selected != null, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Reroute") }
                            }
                            Text("Demo route preview. No live indoor position or verified walking guidance.", color = AccessPathColors.muted, style = MaterialTheme.typography.caption)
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
                                         current: CampusPoint, blocked: Set<String>, onPin: (CampusPoint) -> Unit, modifier: Modifier = Modifier) {
    val pack = graph.pack()
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val animatedX by animateFloatAsState(current.x.toFloat(), animationSpec = tween(2000, easing = LinearEasing), label = "simulated-x")
    val animatedY by animateFloatAsState(current.y.toFloat(), animationSpec = tween(2000, easing = LinearEasing), label = "simulated-y")
    val next = selected?.points?.getOrNull(currentIndex + 1)?.point
    val targetHeading = if (next == null) 0f else kotlin.math.atan2((current.x - next.x).toFloat(), (current.y - next.y).toFloat())
    val heading by animateFloatAsState(targetHeading, animationSpec = tween(650), label = "camera-heading")
    Canvas(modifier.background(AccessPathColors.soft, RoundedCornerShape(24.dp))
        .pointerInput(pack, zoom, pan) { detectTransformGestures { _, drag, scale, _ -> zoom = (zoom * scale).coerceIn(1f, 3f); pan += drag } }
        .pointerInput(pack, zoom, pan, animatedX, animatedY, heading) { detectTapGestures { tap ->
            val projection = CampusProjection(pack.width, pack.height, heading.toDouble())
            val used = size.width / pack.width.toFloat() * zoom
            val focus = projection.project(CampusPoint(animatedX.toDouble(), animatedY.toDouble()))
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
        val focus = projection.project(CampusPoint(animatedX.toDouble(), animatedY.toDouble()))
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
        drawCircle(AccessPathColors.text, 13.dp.toPx(), p(CampusPoint(animatedX.toDouble(), animatedY.toDouble())))
        drawCircle(AccessPathColors.highlight, 9.dp.toPx(), p(CampusPoint(animatedX.toDouble(), animatedY.toDouble())))
        pack.nodes.filter { it.facility != null }.forEach { node -> drawCircle(AccessPathColors.card, 7.dp.toPx(), p(node.point)); drawCircle(AccessPathColors.secondary, 4.dp.toPx(), p(node.point)) }
    }
}
