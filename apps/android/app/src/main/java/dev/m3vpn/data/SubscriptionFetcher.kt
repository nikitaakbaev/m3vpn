package dev.m3vpn.data

import java.net.HttpURLConnection
import java.net.URL

/** Fetches a subscription body from an http(s) URL with a small size cap. */
object SubscriptionFetcher {
    private const val MAX_BYTES = 2 * 1024 * 1024

    fun fetch(url: String): String {
        require(url.startsWith("http://") || url.startsWith("https://")) {
            "Поддерживаются только http(s)-ссылки"
        }
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "m3vpn-android/1.0")
        return try {
            val code = connection.responseCode
            if (code !in 200..299) error("HTTP $code")
            connection.inputStream.use { input ->
                val buffer = ByteArray(16 * 1024)
                val output = java.io.ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_BYTES) error("Подписка слишком большая")
                    output.write(buffer, 0, read)
                }
                output.toString(Charsets.UTF_8.name())
            }
        } finally {
            connection.disconnect()
        }
    }
}
