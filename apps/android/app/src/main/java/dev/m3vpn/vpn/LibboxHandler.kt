package dev.m3vpn.vpn

import android.util.Log
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.SystemProxyStatus

/** Minimal command-server handler: Android has no system-proxy or SSH agent. */
class LibboxHandler(private val onStop: () -> Unit) : CommandServerHandler {
    override fun connectSSHAgent(): Int = -1

    override fun getSystemProxyStatus(): SystemProxyStatus = SystemProxyStatus().apply {
        available = false
        enabled = false
    }

    override fun serviceReload() = Unit

    override fun serviceStop() = onStop()

    override fun setSystemProxyEnabled(enabled: Boolean) = Unit

    override fun triggerNativeCrash() = Unit

    override fun writeDebugMessage(message: String) {
        Log.d("libbox", message)
    }
}
