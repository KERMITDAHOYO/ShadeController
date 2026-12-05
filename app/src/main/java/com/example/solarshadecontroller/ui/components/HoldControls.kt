package com.example.solarshadecontroller.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.solarshadecontroller.ui.control.LocalHoldCancellation

/** The synchronous start result gives one pointer exclusive ownership of the jog. */
@Composable
fun JogButton(label: String, tag: String, enabled: Boolean, onStart: () -> Boolean, onStop: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector, outputLabel: String? = null) {
    var held by remember { mutableStateOf(false) }
    val start by rememberUpdatedState(onStart)
    val stop by rememberUpdatedState(onStop)
    val owner = LocalLifecycleOwner.current
    var foreground by remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    val cancellationEpoch = LocalHoldCancellation.current?.epoch ?: 0
    fun release() { if (held) { held = false; stop() } }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, _ ->
            foreground = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (!foreground) release()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); release() }
    }
    Surface(
        modifier = modifier.heightIn(min = 104.dp).testTag(tag)
            .semantics { role = Role.Button; contentDescription = "$label. Moves only while held."; if (!enabled) disabled() }
            .pointerInput(enabled && foreground, cancellationEpoch) {
                if (!enabled || !foreground) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    if (start()) {
                        held = true
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                                // Stop at the visible bounds without the tap detector's extra touch slop.
                                val position = pointer.position
                                if (!pointer.pressed || pointer.isConsumed || position.x < 0f || position.y < 0f ||
                                    position.x >= size.width || position.y >= size.height) break
                                pointer.consume()
                            }
                        } finally { release() }
                    }
                }
            },
        shape = RoundedCornerShape(16.dp),
        color = if (held) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = .38f),
        border = BorderStroke(1.dp, if (held) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
    ) {
        // Text and geometry stay identical throughout the press. Only color changes.
        Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, null, Modifier.size(24.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text("Press and hold", style = MaterialTheme.typography.bodySmall)
            outputLabel?.let {
                Text("Output command · $it", minLines = 1, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
