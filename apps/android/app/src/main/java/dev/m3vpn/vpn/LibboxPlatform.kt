package dev.m3vpn.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import io.nekohasekai.libbox.AutoRedirectHandler
import io.nekohasekai.libbox.AutoRedirectSession
import io.nekohasekai.libbox.BridgeOptions
import io.nekohasekai.libbox.BridgeSession
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.NeighborUpdateListener
import io.nekohasekai.libbox.NetworkInterface
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.Notification
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.PlatformUser
import io.nekohasekai.libbox.ShellSession
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState

/** Bridges libbox's Go platform callbacks to Android VpnService/ConnectivityManager. */
class LibboxPlatform(private val service: M3VpnService) : PlatformInterface {
    private var monitor: ConnectivityManager.NetworkCallback? = null

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

    override fun autoDetectInterfaceControl(fd: Int) {
        if (!service.protect(fd)) {
            throw IllegalStateException("VpnService.protect($fd) failed")
        }
    }

    override fun openTun(options: TunOptions): Int {
        val descriptor = service.buildTun(options).establish()
            ?: throw IllegalStateException("VpnService.Builder.establish returned null")
        // libbox takes ownership of the fd; the ParcelFileDescriptor must not
        // be closed here or the tunnel disappears.
        return descriptor.detachFd()
    }

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String,
        sourcePort: Int,
        destinationAddress: String,
        destinationPort: Int,
    ): ConnectionOwner = ConnectionOwner().apply {
        userId = 0
        userName = ""
        processPath = ""
    }

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        val manager = service.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = report(manager, network, listener)

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) =
                report(manager, network, listener)
        }
        monitor = callback
        runCatching { manager.registerDefaultNetworkCallback(callback) }
            .onFailure { Log.w(TAG, "registerDefaultNetworkCallback failed", it) }
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        monitor?.let { callback ->
            val manager = service.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            runCatching { manager.unregisterNetworkCallback(callback) }
        }
        monitor = null
    }

    override fun getInterfaces(): NetworkInterfaceIterator {
        val interfaces = buildList {
            java.net.NetworkInterface.getNetworkInterfaces()?.toList()?.forEach { network ->
                val entry = NetworkInterface()
                entry.setIndex(network.index)
                entry.setMTU(runCatching { network.mtu }.getOrDefault(1500))
                entry.setName(network.name)
                entry.setFlags(if (network.isUp) 1 else 0)
                entry.setType(io.nekohasekai.libbox.Libbox.InterfaceTypeOther)
                entry.setAddresses(
                    StringListIterator(
                        network.interfaceAddresses.mapNotNull { address ->
                            val host = address.address.hostAddress?.substringBefore('%') ?: return@mapNotNull null
                            "$host/${address.networkPrefixLength}"
                        },
                    ),
                )
                entry.setDNSServer(StringListIterator(emptyList()))
                entry.setDNSSearchDomain(StringListIterator(emptyList()))
                entry.setGateway(StringListIterator(emptyList()))
                entry.setMetered(false)
                add(entry)
            }
        }
        return NetworkInterfaceListIterator(interfaces)
    }

    override fun underNetworkExtension(): Boolean = false

    override fun includeAllNetworks(): Boolean = false

    override fun readWIFIState(): WIFIState = WIFIState("", "")

    override fun systemCertificates(): StringIterator = StringListIterator(emptyList())

    override fun clearDNSCache() = Unit

    override fun sendNotification(notification: Notification) = Unit

    override fun cancelNotification(identifier: String, typeID: Int) = Unit

    override fun startNeighborMonitor(listener: NeighborUpdateListener) = Unit

    override fun closeNeighborMonitor(listener: NeighborUpdateListener) = Unit

    override fun registerMyInterface(name: String) = Unit

    override fun usePlatformShell(): Boolean = false

    override fun checkPlatformShell() = Unit

    override fun openShellSession(
        user: PlatformUser,
        command: String,
        environ: StringIterator,
        term: String,
        rows: Int,
        cols: Int,
    ): ShellSession? = null

    override fun lookupUser(username: String): PlatformUser? = null

    override fun lookupSFTPServer(): String = ""

    override fun readSystemSSHHostKey(): String = ""

    override fun tailscaleHostname(): String = ""

    override fun usePlatformBridge(): Boolean = false

    override fun createBridge(options: BridgeOptions): BridgeSession? = null

    override fun usePlatformAutoRedirect(): Boolean = false

    override fun createAutoRedirect(
        options: ByteArray,
        handler: AutoRedirectHandler,
    ): AutoRedirectSession? = null

    override fun localDNSTransport(): LocalDNSTransport? = null

    private fun report(
        manager: ConnectivityManager,
        network: Network,
        listener: InterfaceUpdateListener,
    ) {
        val link = manager.getLinkProperties(network) ?: return
        val name = link.interfaceName ?: return
        val index = runCatching { java.net.NetworkInterface.getByName(name)?.index ?: -1 }
            .getOrDefault(-1)
        val capabilities = manager.getNetworkCapabilities(network)
        val metered = capabilities?.hasCapability(
            NetworkCapabilities.NET_CAPABILITY_NOT_METERED,
        ) == false
        listener.updateDefaultInterface(name, index, metered, false)
    }

    companion object {
        private const val TAG = "LibboxPlatform"
    }
}
