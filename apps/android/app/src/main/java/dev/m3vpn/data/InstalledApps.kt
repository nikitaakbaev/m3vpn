package dev.m3vpn.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

data class AppEntry(val packageName: String, val label: String)

/** Launchable apps the user can exclude from the tunnel. */
fun loadLaunchableApps(context: Context): List<AppEntry> {
    val manager = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        manager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        manager.queryIntentActivities(intent, 0)
    }
    return resolved
        .mapNotNull { info ->
            val packageName = info.activityInfo?.packageName ?: return@mapNotNull null
            if (packageName == context.packageName) return@mapNotNull null
            AppEntry(packageName, info.loadLabel(manager).toString())
        }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
}
