package com.example.solarshadecontroller.ui.control

import androidx.compose.runtime.*

/** Explicit input ordering: every Stop cancels older confirmations before dispatching Stop. */
@Stable
class HoldCancellation {
    var epoch by mutableIntStateOf(0)
        private set
    fun cancelPending() { epoch++ }
}

val LocalHoldCancellation = staticCompositionLocalOf<HoldCancellation?> { null }
