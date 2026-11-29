package dev.m3vpn.vpn

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Holds the tunnel parameters chosen in the UI for the service to consume. */
object VpnController {
    private val _state = MutableStateFlow(VpnState())
    val state: StateFlow<VpnState> = _state

    @Volatile
    var currentConfig: String? = null

    @Volatile
    var excludedPackages: Set<String> = emptySet()

    @Volatile
    var dnsServer: String = "1.1.1.1"

    fun setRunning(running: Boolean) {
        _state.value = _state.value.copy(running = running)
    }
}

data class VpnState(
    val running: Boolean = false,
)
