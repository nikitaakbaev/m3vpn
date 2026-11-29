package dev.m3vpn

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.util.Log
import io.nekohasekai.libbox.Libbox

class M3VpnApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Touch the Go class early so a broken/ABI-mismatched libbox is visible
        // in logcat instead of only when the user presses Connect.
        runCatching { Log.i(TAG, "libbox ${Libbox.goVersion()}") }
            .onFailure { Log.e(TAG, "libbox load failed", it) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.vpn_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
    }

    companion object {
        const val CHANNEL_ID = "m3vpn-vpn"
        private const val TAG = "M3VpnApp"
    }
}
