package com.example.solarshadecontroller.ui.screens

import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.solarshadecontroller.R
import kotlin.math.min

private const val VideoAspect = 16f / 9f
private const val ScreenWidthFraction = 0.956f
private const val TopBezelFraction = 0.026f
private const val VentBarFraction = 0.075f
private const val StandFraction = 0.080f
private const val ScreenHeightFraction = 1f - TopBezelFraction - VentBarFraction - StandFraction
private const val TvAspect = VideoAspect * ScreenHeightFraction / ScreenWidthFraction

@Composable
fun CatCamScreen(open: Boolean) {
    var position by rememberSaveable { mutableIntStateOf(0) }
    var error by remember { mutableStateOf(false) }
    BoxWithConstraints(
        Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        val width = minOf(maxWidth, maxHeight * TvAspect)
        val height = width / TvAspect
        Box(Modifier.size(width, height).testTag("cat_tv_frame")) {
            TvFrame(Modifier.matchParentSize())
            Box(
                Modifier.align(Alignment.TopCenter).offset(y = height * TopBezelFraction)
                    .size(width * ScreenWidthFraction, height * ScreenHeightFraction)
                    .clip(RoundedCornerShape(9.dp)).background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                if (open) {
                    CatPlayer(position, { position = it }, { error = true })
                }
                if (error) Text("Video unavailable", color = Color.White, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun TvFrame(modifier: Modifier) {
    Canvas(modifier) {
        val bodyHeight = size.height * (1f - StandFraction)
        val radius = CornerRadius(min(15.dp.toPx(), bodyHeight * 0.08f))
        val body = Size(size.width, bodyHeight)
        val trim = Color(0xFFB9976E)
        val footWidth = size.width * 0.40f

        drawRoundRect(
            color = Color(0xFF2F3D4C),
            topLeft = Offset(size.width * 0.44f, bodyHeight * 0.96f),
            size = Size(size.width * 0.12f, size.height * 0.080f),
            cornerRadius = CornerRadius(3.dp.toPx()),
        )
        drawRoundRect(
            brush = Brush.verticalGradient(listOf(Color(0xFF415267), Color(0xFF171F29)),
                startY = size.height * 0.962f, endY = size.height),
            topLeft = Offset((size.width - footWidth) / 2, size.height * 0.962f),
            size = Size(footWidth, size.height * 0.038f), cornerRadius = CornerRadius(4.dp.toPx()),
        )
        drawRoundRect(
            brush = Brush.linearGradient(listOf(Color(0xFF4E6073), Color(0xFF202B38), Color(0xFF141A23))),
            size = body, cornerRadius = radius,
        )
        val rim = 1.dp.toPx()
        drawRoundRect(trim.copy(alpha = 0.72f), topLeft = Offset(rim, rim),
            size = Size(size.width - 2 * rim, bodyHeight - 2 * rim), cornerRadius = radius, style = Stroke(rim))
        val panelY = bodyHeight - size.height * VentBarFraction * 0.48f
        val vent = min(5.dp.toPx(), size.width * 0.012f)
        for (hole in 0 until 16) {
            val x = size.width * 0.05f + hole * vent * 1.35f
            drawLine(Color(0xFF8595A8), Offset(x, panelY), Offset(x + vent * 0.65f, panelY), 1.dp.toPx())
        }
        val led = Offset(size.width * 0.943f, panelY)
        drawCircle(Color(0xFF64E4AE).copy(alpha = 0.19f), 4.dp.toPx(), led)
        drawCircle(Color(0xFF8BFACC), 1.6.dp.toPx(), led)
    }
}

@Composable
private fun CatPlayer(initialPosition: Int, onPosition: (Int) -> Unit, onError: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val view = remember(context) { VideoView(context) }
    val source = remember(context) { Uri.parse("android.resource://${context.packageName}/${R.raw.cat_cam}") }
    val rememberPosition by rememberUpdatedState(onPosition)
    val reportError by rememberUpdatedState(onError)
    DisposableEffect(owner, view, source) {
        var prepared = false
        var released = false
        var resumeAt = initialPosition
        view.setOnPreparedListener { player ->
            if (!released) {
                prepared = true
                player.isLooping = true
                if (resumeAt > 0) view.seekTo(resumeAt)
                if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.start()
            }
        }
        view.setOnErrorListener { _, _, _ ->
            prepared = false
            if (!released) reportError()
            true
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && prepared) view.start()
            if (event == Lifecycle.Event.ON_PAUSE && prepared) {
                resumeAt = view.currentPosition
                rememberPosition(resumeAt)
                view.pause()
            }
        }
        owner.lifecycle.addObserver(observer)
        view.setVideoURI(source)
        onDispose {
            released = true
            owner.lifecycle.removeObserver(observer)
            if (prepared && view.isPlaying) rememberPosition(view.currentPosition)
            view.setOnPreparedListener(null)
            view.setOnErrorListener(null)
            view.stopPlayback()
        }
    }
    AndroidView(factory = { view }, modifier = Modifier.fillMaxSize().testTag("cat_video_player")
        .semantics { contentDescription = "Cat Cam video" })
}
