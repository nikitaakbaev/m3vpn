package dev.m3vpn.vpn

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import dev.m3vpn.M3VpnApp
import dev.m3vpn.MainActivity
import dev.m3vpn.R

/**
 * Owns the tun device through [VpnService]. This milestone establishes the VPN
 * interface, applies the per-app split and keeps a foreground notification;
 * the sing-box tunnel payload is wired in the next milestone and will consume
 * the file descriptor.
 */
class M3VpnService : VpnService() {
    private var tun: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                stopSelf()
                return START_NOT_STICKY
            }
            else -> establish()
        }
        return START_STICKY
    }

    private fun establish() {
        if (!TunnelRuntime.available) {
            Log.e(TAG, TunnelRuntime.missingMessage)
            stopSelf()
            return
        }
        val config = VpnController.currentConfig ?: run {
            Log.w(TAG, "no server config; stopping")
            stopSelf()
            return
        }

        val builder = Builder()
            .setSession(getString(R.string.app_name))
            .setMtu(MTU)
            .addAddress(ADDRESS, 32)
            .addDnsServer(VpnController.dnsServer.ifBlank { DNS_SERVER })
            .addRoute("0.0.0.0", 0)
            .setConfigureIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE,
                ),
            )

        // Apps in this set bypass the tunnel (split tunneling): Android keeps
        // their traffic on the underlying network.
        for (packageName in VpnController.excludedPackages) {
            runCatching { builder.addDisallowedApplication(packageName) }
                .onFailure { Log.w(TAG, "cannot exclude $packageName", it) }
        }

        // TODO(milestone-2): hand the fd to sing-box's tun inbound and protect
        // the proxy socket from the tunnel.
        val descriptor = builder.establish() ?: run {
            Log.e(TAG, "VpnService.establish returned null")
            stopSelf()
            return
        }
        tun = descriptor

        startForeground(NOTIFICATION_ID, buildNotification())
        VpnController.setRunning(true)
        Log.i(TAG, "tun established for ${config.length} bytes of config")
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
        tun?.close()
        tun = null
        VpnController.setRunning(false)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "M3VpnService"
        private const val NOTIFICATION_ID = 1
        private const val MTU = 1500
        private const val ADDRESS = "10.0.0.2"
        private const val DNS_SERVER = "1.1.1.1"
        const val ACTION_CONNECT = "dev.m3vpn.action.CONNECT"
        const val ACTION_DISCONNECT = "dev.m3vpn.action.DISCONNECT"
    }
}
