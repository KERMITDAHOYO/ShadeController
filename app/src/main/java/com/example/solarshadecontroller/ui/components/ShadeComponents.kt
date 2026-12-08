package com.example.solarshadecontroller.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.solarshadecontroller.model.*
import com.example.solarshadecontroller.ui.control.hasTelemetry
import java.util.Locale

fun Double.display(decimals: Int = 1): String = String.format(Locale.getDefault(), "%.${decimals}f", this)
fun Enum<*>.readable(): String = name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
fun Double.windDisplay(unit: WindUnit): Double = if (unit == WindUnit.KPH) this * 1.609344 else this
fun WindUnit.label(): String = if (this == WindUnit.KPH) "km/h" else "mph"

@Composable
fun ScreenList(scrollEnabled: Boolean = true, content: LazyListScope.() -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize().testTag("screen_list"),
        userScrollEnabled = scrollEnabled,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content,
    )
}

@Composable
fun ScreenTitle(title: String, onBack: (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
fun SectionLabel(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
fun Notice(text: String, critical: Boolean = false, modifier: Modifier = Modifier) {
    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = if (critical) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (critical) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(text, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun LinkBadge(state: ShadeState) {
    val label = when {
        hasTelemetry(state) -> "Connected"
        state.bench.phase == BenchPhase.CONNECTED -> "Signal stale"
        state.bench.phase == BenchPhase.INCOMPATIBLE -> "Update needed"
        state.bench.phase in setOf(BenchPhase.REQUESTING_WIFI, BenchPhase.VERIFYING) -> "Connecting"
        else -> "Offline"
    }
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.testTag("link_status"),
        color = if (hasTelemetry(state)) colors.primaryContainer else colors.surfaceVariant,
        contentColor = if (hasTelemetry(state)) colors.onPrimaryContainer else colors.onSurfaceVariant,
        shape = RoundedCornerShape(99.dp),
    ) {
        Text(label, Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
fun StopButton(onStop: () -> Unit, enabled: Boolean, modifier: Modifier = Modifier) {
    Button(
        onClick = onStop, enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("stop"),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
    ) {
        Icon(Icons.Outlined.StopCircle, null, Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text("Stop", fontWeight = FontWeight.Bold)
    }
}

@Composable
fun DiagnosticRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun PositionReadout(state: ShadeState, compact: Boolean = false) {
    val position = state.positionPercent?.takeIf { hasTelemetry(state) && it in 0.0..100.0 }
    val label = when {
        position == null -> "—"
        position > 0 && position < 1 -> "<1%"
        position > 99 && position < 100 -> ">99%"
        else -> position.display(0) + "%"
    }
    Text(label, Modifier.testTag("position"), style = if (compact) MaterialTheme.typography.headlineMedium
        else MaterialTheme.typography.displayLarge, fontWeight = FontWeight.SemiBold)
    Text(when {
        !hasTelemetry(state) -> "Position unavailable"
        position == null -> "Re-home needed"
        state.confidence == PositionConfidence.ESTIMATED -> "Estimated position"
        position == 0.0 -> "Fully retracted"
        position == 100.0 -> "Fully deployed"
        else -> "Position referenced"
    }, minLines = if (compact) 2 else 1, maxLines = 2, style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun PositionTrack(position: Double?) {
    val fill = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(Modifier.fillMaxWidth().height(14.dp)) {
        val radius = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = radius)
        position?.let {
            val end = (size.width * (it / 100.0).toFloat()).coerceIn(0f, size.width)
            if (end > 0f) drawRoundRect(fill, size = Size(end, size.height), cornerRadius = radius)
            drawCircle(fill, radius = size.height / 2, center = Offset(end.coerceIn(size.height / 2, size.width - size.height / 2), size.height / 2))
        }
    }
}

@Composable
fun CommandStatus(state: ShadeState, fixedLines: Int? = null, tag: String = "command_status") {
    val outcome = state.bench.commandOutcome
    val text = when {
        state.bench.motionOutcomeUnknown -> "Motion outcome unknown. Check the shade."
        outcome == null -> ""
        outcome.status == BenchCommandStatus.PENDING -> "Awaiting Nano confirmation…"
        outcome.status == BenchCommandStatus.ACCEPTED -> outcome.reason
        outcome.status == BenchCommandStatus.REJECTED -> "Rejected · " + outcome.reason
        else -> "Unconfirmed · " + outcome.reason
    }
    if (fixedLines != null || text.isNotEmpty()) Text(
        text,
        Modifier.fillMaxWidth().testTag(tag),
        minLines = fixedLines ?: 1,
        maxLines = fixedLines ?: 4,
        overflow = TextOverflow.Ellipsis,
        color = if (outcome?.status == BenchCommandStatus.REJECTED || state.bench.motionOutcomeUnknown)
            MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
}

