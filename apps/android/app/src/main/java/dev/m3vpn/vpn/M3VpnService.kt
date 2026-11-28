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
 * interface and keeps a foreground notification; the sing-box tunnel payload
 * is wired in the next milestone and will consume the file descriptor.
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
        val config = VpnController.currentConfig ?: run {
            Log.w(TAG, "no server config; stopping")
            stopSelf()
            return
        }

        val builder = Builder()
            .setSession(getString(R.string.app_name))
            .setMtu(MTU)
            .addAddress(ADDRESS, 32)
            .addDnsServer(DNS_SERVER)
            .addRoute("0.0.0.0", 0)
            .setConfigureIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE,
                ),
            )

        // TODO(milestone-2): route the proxy host through the real interface
        // and hand the fd to sing-box's tun inbound.
        val descriptor = builder.establish() ?: run {
            Log.e(TAG, "VpnService.establish returned null")
            stopSelf()
            return
        }
        tun = descriptor

        startForeground(NOTIFICATION_ID, buildNotification())
        VpnController.setRunning(true)
        Log.i(TAG, "tun established for server ${config.take(16)}…")
    }

    private fun buildNotification(): Notification {
        val pending = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, M3VpnApp.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_vpn)
            .setContentTitle(getString(R.string.vpn_notification_title))
            .setContentText(getString(R.string.vpn_notification_text))
            .setContentIntent(pending)
            .setOngoing(true)
            .build()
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
