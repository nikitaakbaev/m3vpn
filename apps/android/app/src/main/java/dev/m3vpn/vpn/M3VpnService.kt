package dev.m3vpn.vpn

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.util.Log
import androidx.core.app.NotificationCompat
import dev.m3vpn.M3VpnApp
import dev.m3vpn.MainActivity
import dev.m3vpn.R
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.SetupOptions
import io.nekohasekai.libbox.TunOptions
import java.io.File

/**
 * Owns the tun device and the libbox (sing-box) service. libbox creates the
 * tun through [LibboxPlatform.openTun], so the file descriptor never leaves the
 * process and `VpnService` keeps the routing and split semantics.
 */
class M3VpnService : VpnService() {
    private var commandServer: CommandServer? = null

    override fun onCreate() {
        super.onCreate()
        val base = File(filesDir, "libbox").apply { mkdirs() }
        val work = File(base, "work").apply { mkdirs() }
        runCatching {
            Libbox.setup(
                SetupOptions().apply {
                    basePath = base.absolutePath
                    workingPath = work.absolutePath
                    tempPath = cacheDir.absolutePath
                    fixAndroidStack = true
                    appVersion = "1.0.0"
                    appMarketingVersion = "1.0.0"
                    logMaxLines = 300L
                },
            )
        }.onFailure { Log.e(TAG, "Libbox.setup failed", it) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                stopSelf()
                return START_NOT_STICKY
            }
            else -> startTunnel()
        }
        return START_STICKY
    }

    private fun startTunnel() {
        if (commandServer != null) return
        startForeground(NOTIFICATION_ID, buildNotification())

        val config = VpnController.currentConfig ?: run {
            Log.w(TAG, "no server config; stopping")
            stopSelf()
            return
        }
        val excluded = VpnController.excludedPackages.toList()
        try {
            val server = Libbox.newCommandServer(LibboxHandler { stopSelf() }, LibboxPlatform(this))
            server.start()
            server.startOrReloadService(
                config,
                OverrideOptions().apply {
                    excludePackage = StringListIterator(excluded)
                },
            )
            commandServer = server
            VpnController.setRunning(true)
            Log.i(TAG, "tunnel started")
        } catch (error: Throwable) {
            Log.e(TAG, "failed to start libbox", error)
            stopSelf()
        }
    }

    /** Called by libbox from its Go runtime; must return a detached fd. */
    fun buildTun(options: TunOptions): Builder {
        val builder = Builder()
            .setSession(getString(R.string.app_name))
            .setMtu(options.mtu)
            .setBlocking(false)

        options.inet4Address.toList().forEach { prefix ->
            builder.addAddress(prefix.address(), prefix.prefix())
        }
        options.inet6Address.toList().forEach { prefix ->
            builder.addAddress(prefix.address(), prefix.prefix())
        }
        options.inet4RouteAddress.toList().forEach { prefix ->
            builder.addRoute(prefix.address(), prefix.prefix())
        }
        options.inet6RouteAddress.toList().forEach { prefix ->
            builder.addRoute(prefix.address(), prefix.prefix())
        }
        val dns = options.dnsServerAddress.toList()
        if (dns.isEmpty()) {
            builder.addDnsServer(VpnController.dnsServer.ifBlank { "1.1.1.1" })
        } else {
            dns.forEach { server -> builder.addDnsServer(server) }
        }

        // Capture everything; the proxy core decides what to do with it.
        builder.addRoute("0.0.0.0", 0)

        val included = options.includePackage.toList()
        val excluded = (VpnController.excludedPackages + options.excludePackage.toList()).distinct()
        if (included.isNotEmpty()) {
            included.forEach { packageName ->
                runCatching { builder.addAllowedApplication(packageName) }
                    .onFailure { Log.w(TAG, "cannot include $packageName", it) }
            }
        } else {
            excluded.forEach { packageName ->
                runCatching { builder.addDisallowedApplication(packageName) }
                    .onFailure { Log.w(TAG, "cannot exclude $packageName", it) }
            }
        }

        builder.setConfigureIntent(
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        return builder
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val disconnect = PendingIntent.getService(
            this,
            1,
            Intent(this, M3VpnService::class.java).setAction(ACTION_DISCONNECT),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, M3VpnApp.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_vpn)
            .setContentTitle(getString(R.string.vpn_notification_title))
            .setContentText(getString(R.string.vpn_notification_text))
            .setContentIntent(open)
            .addAction(0, getString(R.string.disconnect), disconnect)
            .setOngoing(true)
            .build()
    }

    override fun onRevoke() {
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        commandServer?.let { server ->
            runCatching { server.closeService() }
                .onFailure { Log.w(TAG, "closeService failed", it) }
            runCatching { server.close() }
        }
        commandServer = null
        VpnController.setRunning(false)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "M3VpnService"
        private const val NOTIFICATION_ID = 1
        const val ACTION_CONNECT = "dev.m3vpn.action.CONNECT"
        const val ACTION_DISCONNECT = "dev.m3vpn.action.DISCONNECT"
    }
}
