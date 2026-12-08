package com.example.solarshadecontroller.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.solarshadecontroller.model.BenchSettings
import com.example.solarshadecontroller.model.ShadeState
import com.example.solarshadecontroller.ui.control.hasTelemetry
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private enum class Part(val label: String, val detail: String) {
    COLLECTOR("Solar collector", "The shaded surface. Its color represents the D7 temperature probe reading."),
    SHADE("Shade and roller", "The fabric travels down the side guides. The lower bar follows the Nano’s reported deployment."),
    WINCH("Winch and cable", "The winch moves the shade. D5 commands retract and D6 commands deploy."),
    LIMITS("Limit switches", "D3 detects the retracted end and D4 detects the deployed end."),
    WIND("Cup anemometer", "The Nano reads wind voltage at A0 and converts it using your saved calibration."),
    NANO("Nano ESP32", "The Nano owns position, calibration, motion, and Auto settings."),
}

@Composable
fun ShadeModelView(state: ShadeState, modifier: Modifier = Modifier, large: Boolean = false) {
    val live = hasTelemetry(state)
    val position = state.positionPercent?.takeIf { live && it in 0.0..100.0 }
    val temperature = state.temperatureC?.takeIf { live && it.isFinite() }
    val wind = state.windMph?.takeIf { live && it.isFinite() && it > 0.0 } ?: 0.0
    val expansion = animateFloatAsState(((position ?: 24.0) / 100.0).toFloat(), tween(210), label = "Shade travel")
    val settings = state.bench.settings.takeIf { live }
    val thermal = thermalColor(temperature, settings)
    var yaw by rememberSaveable { mutableFloatStateOf(-0.45f) }
    var pitch by rememberSaveable { mutableFloatStateOf(0.39f) }
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var selected by rememberSaveable { mutableStateOf<Part?>(null) }
    var expandedParts by rememberSaveable { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val phase = if (wind > 0.0 && resumed) rememberInfiniteTransition(label = "Wind flow").animateFloat(
        initialValue = 0f, targetValue = 1f, label = "Wind particles",
        animationSpec = infiniteRepeatable(tween(
            durationMillis = (1000 / (0.12 + wind.coerceAtMost(70.0) / 37)).toInt(),
            easing = LinearEasing,
        )),
    ) else null
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier.fillMaxWidth().let { if (large) it.height(340.dp) else it.aspectRatio(1.58f) }
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.radialGradient(listOf(Color(0xFF203343), Color(0xFF0B101B)))),
        ) {
            Canvas(
                Modifier.fillMaxSize().testTag("shade_model").semantics {
                    contentDescription = "Interactive 3D shade"
                    stateDescription = position?.let { "${it.display(0)} percent deployed" } ?: "Preview, live position unavailable"
                }.pointerInput(Unit) {
                    detectTransformGestures { _, pan, scale, _ ->
                        yaw = (yaw + pan.x * 0.009f) % (2f * PI.toFloat())
                        pitch = (pitch + pan.y * 0.006f).coerceIn(0.12f, 1.08f)
                        zoom = (zoom * scale).coerceIn(0.72f, 1.7f)
                    }
                }.pointerInput(Unit) {
                    detectTapGestures { at ->
                        val view = View3D(Size(size.width.toFloat(), size.height.toFloat()), yaw, pitch, zoom)
                        val marker = markers(expansion.value).minByOrNull { (view.project(it.at) - at).getDistanceSquared() }
                        if (marker != null && (view.project(marker.at) - at).getDistance() < 25.dp.toPx()) selected = marker.part
                    }
                },
            ) {
                val view = View3D(size, yaw, pitch, zoom)
                drawModel(view, expansion.value, thermal, phase != null, phase?.value ?: 0f)
                for (marker in markers(expansion.value).sortedBy { view.depth(it.at) }) {
                    val at = view.project(marker.at)
                    val color = if (marker.part == selected) Color(0xFFF7C894) else Color(0xFFAAF7DC)
                    drawCircle(Color(0xFF0A1520), 8.dp.toPx(), at)
                    drawCircle(color.copy(alpha = 0.35f), 7.dp.toPx(), at)
                    drawCircle(color, 3.2.dp.toPx(), at)
                }
            }
            Surface(color = Color(0xCC101927), contentColor = Color(0xFFC8DFEC),
                shape = RoundedCornerShape(12.dp), modifier = Modifier.align(Alignment.TopStart).padding(10.dp)) {
                Text(if (position == null) "Model preview" else "Live position",
                    Modifier.padding(horizontal = 9.dp, vertical = 5.dp), style = MaterialTheme.typography.labelMedium)
            }
            IconButton(onClick = { yaw = -0.45f; pitch = 0.39f; zoom = 1f },
                modifier = Modifier.align(Alignment.TopEnd).testTag("reset_model_view")) {
                Icon(Icons.Outlined.RestartAlt, "Reset model view", tint = Color(0xFFE4EFF4))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text("Drag to rotate · Pinch to zoom", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { expandedParts = !expandedParts }, modifier = Modifier.testTag("model_parts")) {
                Text(if (expandedParts) "Hide parts" else "Parts")
            }
        }
        if (expandedParts) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Part.entries.forEach { part ->
                    TextButton(onClick = { selected = part }) { Text(part.label) }
                }
            }
        }
    }
    selected?.let { part ->
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(part.label) },
            text = { Text(part.detail) },
            confirmButton = { TextButton(onClick = { selected = null }) { Text("Done") } })
    }
}

private fun thermalColor(temperature: Double?, settings: BenchSettings?): Color {
    val neutral = Color(0xFF254661)
    if (temperature == null) return neutral
    val cold = settings?.retractThresholdC ?: 45.0
    val hot = settings?.deployThresholdC ?: 55.0
    val middle = (cold + hot) / 2
    val distance = ((temperature - middle) / ((hot - cold) / 2).coerceAtLeast(0.25)).coerceIn(-1.0, 1.0)
    return if (distance < 0) lerp(neutral, Color(0xFF2675E7), -distance.toFloat())
    else lerp(neutral, Color(0xFFED593E), distance.toFloat())
}

private data class V(val x: Float, val y: Float, val z: Float)
private data class Face(val points: List<V>, val fill: Color, val overlays: List<Face> = emptyList())
private data class Marker(val part: Part, val at: V)
private fun slope(x: Float, t: Float, raise: Float = 0f) = V(x, 1.63f - t * 1.33f + raise, -0.86f + t * 1.17f)

private fun markers(progress: Float) = listOf(
    Marker(Part.COLLECTOR, slope(-0.58f, if (progress > 0.65f) 0.84f else 0.73f, 0.07f)),
    Marker(Part.SHADE, slope(0.38f, progress.coerceIn(0.04f, 0.95f), 0.20f)),
    Marker(Part.WINCH, V(1.30f, 1.56f, -0.84f)),
    Marker(Part.LIMITS, slope(1.18f, 0.92f, 0.10f)),
    Marker(Part.WIND, V(-1.41f, 1.94f, -0.98f)),
    Marker(Part.NANO, V(1.30f, 0.37f, 0.45f)),
)

private class View3D(private val size: Size, yaw: Float, pitch: Float, private val zoom: Float) {
    private val cy = cos(yaw)
    private val sy = sin(yaw)
    private val cp = cos(pitch)
    private val sp = sin(pitch)
    fun depth(p: V): Float = (p.x * sy + p.z * cy) * cp + (p.y - 0.91f) * sp
    fun project(p: V): Offset {
        val scale = min(size.width / 3.65f, size.height / 2.66f) * zoom * 7f / (7f - depth(p))
        val x = p.x * cy - p.z * sy
        val y = (p.y - 0.91f) * cp - (p.x * sy + p.z * cy) * sp
        return Offset(size.width * 0.5f + x * scale, size.height * 0.51f - y * scale)
    }
}

private fun DrawScope.drawModel(view: View3D, deployment: Float, thermal: Color, wind: Boolean, phase: Float) {
    val faces = mutableListOf<Face>()
    val wood = Color(0xFFBD8D67)
    val metal = Color(0xFF8BA6B9)
    val charcoal = Color(0xFF223843)
    val cloth = Color(0xFFE6B582)
    fun plate(x1: Float, x2: Float, t1: Float, t2: Float, h: Float, color: Color) =
        Face(listOf(slope(x1, t1, h), slope(x2, t1, h), slope(x2, t2, h), slope(x1, t2, h)), color)
    fun bar(x1: Float, x2: Float, y: Float, z: Float, r: Float, color: Color) {
        for (side in 0 until 10) {
            val a = side * 2 * PI.toFloat() / 10
            val b = (side + 1) * 2 * PI.toFloat() / 10
            val shade = lerp(color, Color(0xFF162130), (0.5f - cos(a) * 0.46f).coerceIn(0f, 1f))
            fun v(x: Float, angle: Float) = V(x, y + cos(angle) * r, z + sin(angle) * r)
            faces += Face(listOf(v(x1, a), v(x2, a), v(x2, b), v(x1, b)), shade)
        }
    }
    fun box(x: Float, y: Float, z: Float, width: Float, height: Float, length: Float, color: Color) {
        val points = listOf(
            V(x, y, z), V(x + width, y, z), V(x + width, y, z + length), V(x, y, z + length),
            V(x, y + height, z), V(x + width, y + height, z),
            V(x + width, y + height, z + length), V(x, y + height, z + length),
        )
        val sides = listOf(
            listOf(0, 1, 2, 3), listOf(0, 1, 5, 4), listOf(1, 2, 6, 5),
            listOf(2, 3, 7, 6), listOf(3, 0, 4, 7), listOf(4, 5, 6, 7),
        )
        sides.forEachIndexed { index, side ->
            val light = if (index == 5) lerp(color, Color.White, 0.18f) else lerp(color, Color.Black, 0.16f + index * 0.07f)
            faces += Face(side.map(points::get), light)
        }
    }

    for (index in -4..4) {
        val step = index / 2f
        drawLine(Color(0xFF405466).copy(alpha = 0.42f), view.project(V(-2f, 0f, step)), view.project(V(2f, 0f, step)))
        drawLine(Color(0xFF405466).copy(alpha = 0.42f), view.project(V(step, 0f, -2f)), view.project(V(step, 0f, 2f)))
    }
    for (x in listOf(-1.20f, 1.13f)) {
        box(x, 0f, -0.98f, 0.095f, 1.67f, 0.12f, wood)
        box(x, 0f, 0.26f, 0.095f, 0.39f, 0.12f, wood)
        box(x, 0f, -1.08f, 0.10f, 0.10f, 1.64f, wood)
        faces += plate(x, x + 0.10f, -0.04f, 1.04f, -0.035f, wood)
    }
    box(-1.17f, 0.06f, 0.27f, 2.37f, 0.09f, 0.10f, wood)
    // Paint the nearly coplanar layers together. Sorting individual tiles by
    // depth would let the backing cover neighboring cells or pieces of cloth.
    val collector = mutableListOf(plate(-1.08f, 1.08f, 0.04f, 0.96f, 0.036f, thermal))
    for (column in 0 until 8) for (row in 0 until 4) {
        val x = -1.04f + column * 0.262f
        val t = 0.061f + row * 0.223f
        collector += plate(x, x + 0.247f, t, t + 0.204f, 0.041f,
            lerp(thermal, Color(0xFFBBC9DB), if ((row + column) % 2 == 0) 0.14f else 0.08f))
    }
    collector += plate(-1.16f, -1.105f, 0f, 1f, 0.082f, metal)
    collector += plate(1.105f, 1.16f, 0f, 1f, 0.082f, metal)
    val front = slope(0f, deployment, 0.13f)
    val roll = slope(0f, 0f, 0.18f)
    bar(-1.20f, 1.20f, roll.y, roll.z, 0.088f, metal)
    if (deployment > 0.005f) {
        for (strip in 0 until 12) {
            val x = -1.07f + strip * (2.14f / 12)
            collector += plate(x, x + 2.14f / 12, 0f, deployment, 0.132f,
                lerp(cloth, Color(0xFFAD815B), if (strip % 2 == 0) 0.13f else 0.03f))
        }
    }
    faces += plate(-1.14f, 1.14f, 0f, 1f, 0f, metal).copy(overlays = collector)
    bar(-1.13f, 1.13f, front.y, front.z, 0.044f, Color(0xFFC6D8E1))
    box(1.17f, 1.48f, -0.97f, 0.30f, 0.18f, 0.23f, charcoal)
    box(1.20f, 0.14f, 0.30f, 0.24f, 0.20f, 0.25f, Color(0xFF437C6B))
    box(1.14f, 0.38f, 0.20f, 0.11f, 0.075f, 0.10f, Color(0xFFCE9C5E))
    box(1.14f, 1.66f, -0.79f, 0.11f, 0.075f, 0.10f, Color(0xFFCE9C5E))
    box(-1.43f, 1.55f, -1.01f, 0.04f, 0.39f, 0.04f, metal)
    for (arm in 0 until 3) {
        val turn = arm * 2 * PI.toFloat() / 3 + if (wind) phase * 2 * PI.toFloat() else 0f
        val x = -1.41f + cos(turn) * 0.16f
        val z = -0.99f + sin(turn) * 0.16f
        box(x - 0.031f, 1.92f, z - 0.031f, 0.062f, 0.045f, 0.062f, metal)
    }
    fun drawFace(face: Face) {
        val polygon = Path()
        face.points.map(view::project).forEachIndexed { index, p ->
            if (index == 0) polygon.moveTo(p.x, p.y) else polygon.lineTo(p.x, p.y)
        }
        polygon.close()
        drawPath(polygon, face.fill)
        face.overlays.forEach(::drawFace)
    }
    faces.sortedBy { face -> face.points.map(view::depth).average() }.forEach(::drawFace)
    drawLine(Color(0xFFE4CC9C), view.project(V(1.30f, 1.57f, -0.84f)), view.project(V(1.08f, front.y, front.z)), 0.8.dp.toPx())
    if (wind) for (i in 0 until 28) {
        val x = ((phase + i * 0.618f) % 1f) * 3.8f - 1.9f
        val z = (i * 0.37f) % 1.7f - 0.95f
        val y = 0.45f + (i * 0.29f) % 1.55f
        drawLine(Color(0xFF8CEBD9).copy(alpha = 0.24f + (i % 4) * 0.08f),
            view.project(V(x, y, z)), view.project(V(x + 0.15f, y, z)), 1.5.dp.toPx())
    }
}
