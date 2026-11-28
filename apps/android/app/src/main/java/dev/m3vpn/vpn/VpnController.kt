package dev.m3vpn.vpn

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Holds the server chosen for the tunnel between the UI and the service. */
object VpnController {
    private val _state = MutableStateFlow(VpnState())
    val state: StateFlow<VpnState> = _state

    @Volatile
    var currentConfig: String? = null

    fun setRunning(running: Boolean) {
        _state.value = _state.value.copy(running = running)
    }
}

data class VpnState(
    val running: Boolean = false,
)
