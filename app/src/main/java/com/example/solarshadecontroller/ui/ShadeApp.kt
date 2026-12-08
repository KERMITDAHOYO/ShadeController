package com.example.solarshadecontroller.ui

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.*
import com.example.solarshadecontroller.model.*
import com.example.solarshadecontroller.ui.components.*
import com.example.solarshadecontroller.ui.control.*
import com.example.solarshadecontroller.ui.screens.*
import org.json.JSONObject

data class ShadeActions(
    val onCommand: (String, JSONObject) -> Unit = { _, _ -> },
    val onStop: () -> Unit = {},
    val onHoldStart: (String) -> Boolean = { false },
    val onHoldStop: () -> Unit = {},
    val onConnect: (String, String, String) -> Unit = { _, _, _ -> },
    val onFind: (String, String, String) -> Unit = { _, _, _ -> },
    val onDisconnect: () -> Unit = {},
    val onOpenWifiSettings: () -> Unit = {},
    val onSavePreferences: (AppSettings) -> Unit = {},
    val onSaveController: (BenchSettings) -> Unit = {},
)

private data class Destination(val route: String, val label: String, val icon: ImageVector)
private val destinations = listOf(
    Destination("dashboard", "Dashboard", Icons.Outlined.Dashboard),
    Destination("controls", "Control", Icons.Outlined.Tune),
    Destination("device", "Device", Icons.Outlined.Memory),
    Destination("cat_cam", "Cat Cam", Icons.Outlined.Pets),
)

data class CommandProposal(
    val type: String,
    val title: String,
    val message: String? = null,
    val confirmLabel: String = "Confirm",
    val fields: JSONObject = JSONObject(),
)

@Composable
fun ShadeApp(state: ShadeState, settings: AppSettings, actions: ShadeActions = ShadeActions()) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route ?: "dashboard"
    val cancellation = remember { HoldCancellation() }
    var proposal by remember { mutableStateOf<CommandProposal?>(null) }
    val owner = LocalLifecycleOwner.current
    val currentActions by rememberUpdatedState(actions)

    fun clearInputs() {
        proposal = null
        cancellation.cancelPending()
        actions.onHoldStop()
    }

    fun stop() {
        proposal = null
        actions.onStop()
        cancellation.cancelPending()
    }

    fun show(request: CommandProposal) {
        if (proposal == null && commandAvailable(state, request.type, request.fields)) proposal = request
    }

    fun selectTab(destination: String) {
        clearInputs()
        nav.navigate(destination) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun open(destination: String) {
        clearInputs()
        nav.navigate(destination) { launchSingleTop = true }
    }

    fun back() {
        clearInputs()
        nav.popBackStack()
    }

    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                proposal = null
                cancellation.cancelPending()
                currentActions.onHoldStop()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(route, state.bench.phase, state.bench.info?.bootId) {
        proposal = null
    }
    val pending = proposal
    val canConfirm = pending != null && commandAvailable(state, pending.type, pending.fields)
    LaunchedEffect(pending, canConfirm) {
        if (pending != null && !canConfirm) proposal = null
    }

    val stopRoute = route in setOf("controls", "advanced", "winch", "wind", "diagnostics")
    val canStop = state.bench.phase == BenchPhase.CONNECTED
    val selectedTab = when (route) {
        "advanced" -> "controls"
        "model" -> "dashboard"
        "winch", "wind", "diagnostics" -> "device"
        else -> route
    }
    CompositionLocalProvider(LocalHoldCancellation provides cancellation) {
        Scaffold(
            topBar = {
                if (route == "cat_cam") {
                    Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                } else Surface {
                    Row(
                        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Solar Shade", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        LinkBadge(state)
                    }
                }
            },
            bottomBar = {
                Surface {
                    Column {
                        if (stopRoute || state.movement != Movement.STOPPED) {
                            StopButton(::stop, canStop, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
                        }
                        NavigationBar(tonalElevation = 0.dp, containerColor = MaterialTheme.colorScheme.surface) {
                            destinations.forEach { destination ->
                                NavigationBarItem(
                                    selected = selectedTab == destination.route,
                                    onClick = { selectTab(destination.route) },
                                    icon = { Icon(destination.icon, null) },
                                    label = { Text(destination.label, maxLines = 1) },
                                    modifier = Modifier.testTag("nav_" + destination.route),
                                )
                            }
                        }
                    }
                }
            },
        ) { padding ->
            NavHost(nav, "dashboard", Modifier.fillMaxSize().padding(padding),
                enterTransition = { fadeIn(tween(160)) },
                exitTransition = { fadeOut(tween(110)) },
                popEnterTransition = { fadeIn(tween(160)) },
                popExitTransition = { fadeOut(tween(110)) },
            ) {
                composable("dashboard") { DashboardScreen(state, settings, { selectTab("device") }) { open("model") } }
                composable("model") {
                    ScreenList {
                        item { ScreenTitle("Shade model", ::back) }
                        item { ShadeModelView(state, large = true) }
                    }
                }
                composable("controls") {
                    ControlsScreen(state, settings, ::show, actions.onSaveController) { open("advanced") }
                }
                composable("advanced") { AdvancedControlsScreen(state, ::show, actions, ::back) }
                composable("device") { DeviceScreen(state, settings, actions, ::open) }
                composable("cat_cam") { CatCamScreen(open = route == "cat_cam") }
                composable("winch") { WinchCalibrationScreen(state, actions, ::show, ::back) }
                composable("wind") { WindCalibrationScreen(state, actions.onSaveController, ::back) }
                composable("diagnostics") {
                    DiagnosticsScreen(state, { actions.onCommand("ACK_FAULTS", JSONObject()) }, ::back)
                }
            }
        }

        if (pending != null) {
            AlertDialog(
                modifier = Modifier.testTag("command_confirmation"),
                onDismissRequest = { proposal = null },
                title = { Text(pending.title) },
                text = if (pending.message != null || state.movement != Movement.STOPPED) ({
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        pending.message?.let { Text(it) }
                        if (state.movement != Movement.STOPPED) StopButton(::stop, canStop)
                    }
                }) else null,
                dismissButton = {
                    TextButton({ proposal = null }, Modifier.testTag("cancel_command")) { Text("Cancel") }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            if (proposal === pending && commandAvailable(state, pending.type, pending.fields)) {
                                proposal = null
                                actions.onCommand(pending.type, pending.fields)
                            }
                        },
                        enabled = canConfirm,
                        modifier = Modifier.testTag("confirm_command"),
                    ) { Text(pending.confirmLabel) }
                },
            )
        }
    }
}

