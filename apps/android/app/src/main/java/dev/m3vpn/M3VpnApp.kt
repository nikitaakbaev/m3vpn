package dev.m3vpn

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.util.Log
import dev.m3vpn.core.NativeCore
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.SetupOptions
import java.io.File

class M3VpnApp : Application() {
    override fun onCreate() {
        super.onCreate()
        createChannel()
        setupLibbox()
        if (BuildConfig.DEBUG) selfCheck()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.vpn_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
    }

    private fun setupLibbox() {
        val base = File(filesDir, "libbox").apply { mkdirs() }
        val work = File(base, "work").apply { mkdirs() }
        runCatching {
            Libbox.setup(
                SetupOptions().apply {
                    basePath = base.absolutePath
                    workingPath = work.absolutePath
                    tempPath = cacheDir.absolutePath
                    fixAndroidStack = true
                    appVersion = BuildConfig.VERSION_NAME
                    appMarketingVersion = BuildConfig.VERSION_NAME
                    logMaxLines = 300L
                },
            )
            Log.i(TAG, "libbox ${Libbox.goVersion()}")
        }.onFailure { Log.e(TAG, "libbox setup failed", it) }
    }

    /**
     * Debug-only smoke of the Rust → sing-box pipeline. The emulator CI asserts
     * these log lines, so a config format drift is caught without a device
     * subscription.
     */
    private fun selfCheck() {
        val links = listOf(
            "vless://00000000-0000-0000-0000-000000000000@example.com:443" +
                "?security=reality&sni=example.com&pbk=envNMocdiF5eVyzpwK_Cx2CbAUK51h5r4RHKmKglMr8&sid=12&fp=chrome" +
                "&type=ws&host=example.com&path=%2Fws#SelfCheck",
            "hysteria2://secret@example.com:8443?sni=example.com#SelfCheckHY",
        )
        for (link in links) {
            runCatching {
                val server = NativeCore.parseServers(link).first()
                val config = NativeCore.buildConfig(server.config.toString())
                Libbox.checkConfig(config)
                if (!Libbox.hasTunInbound(config)) {
                    error("config has no tun inbound")
                }
                Log.i(TAG, "config-check ok ${server.protocol}")
            }.onFailure {
                Log.e(TAG, "config-check failed", it)
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "m3vpn-vpn"
        private const val TAG = "M3VpnApp"
    }
}
