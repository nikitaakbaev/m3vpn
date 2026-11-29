package dev.m3vpn.data

import android.content.Context

/** Small preferences store: subscription text, parsed servers, split list. */
class AppStore(context: Context) {
    private val prefs = context.getSharedPreferences("m3vpn", Context.MODE_PRIVATE)

    var subscriptionText: String
        get() = prefs.getString(KEY_SUBSCRIPTION, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_SUBSCRIPTION, value).apply()

    var serversJson: String
        get() = prefs.getString(KEY_SERVERS, "[]").orEmpty()
        set(value) = prefs.edit().putString(KEY_SERVERS, value).apply()

    var excludedPackages: Set<String>
        get() = prefs.getStringSet(KEY_EXCLUDED, emptySet()).orEmpty()
        set(value) = prefs.edit().putStringSet(KEY_EXCLUDED, value).apply()

    var dnsServer: String
        get() = prefs.getString(KEY_DNS, DEFAULT_DNS).orEmpty()
        set(value) = prefs.edit().putString(KEY_DNS, value).apply()

    companion object {
        private const val KEY_SUBSCRIPTION = "subscription"
        private const val KEY_SERVERS = "servers"
        private const val KEY_EXCLUDED = "split_excluded"
        private const val KEY_DNS = "dns"
        const val DEFAULT_DNS = "1.1.1.1"
    }
}
