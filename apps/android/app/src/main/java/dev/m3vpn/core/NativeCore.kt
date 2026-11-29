package dev.m3vpn.core

import org.json.JSONArray
import org.json.JSONObject

/** A parsed server plus its raw runtime config. */
data class Server(
    val id: String,
    val name: String,
    val protocol: String,
    val host: String?,
    val port: Int?,
    val engine: String,
    val config: JSONObject,
)

/**
 * JNI bridge to the Rust core (`crates/mobile`). Methods return JSON strings
 * so the binding stays tiny and never needs a code generator.
 */
object NativeCore {
    init {
        System.loadLibrary("m3vpn_mobile")
    }

    external fun version(): String

    external fun hasNative(): Boolean

    external fun parseSubscription(body: String): String

    external fun buildConfig(serverConfig: String): String

    fun parseServers(body: String): List<Server> =
        parseServersJson(parseSubscription(body))

    fun parseServersJson(json: String): List<Server> {
        val array = JSONArray(json)
        return buildList {
            for (index in 0 until array.length()) {
                add(serverFromJson(array.getJSONObject(index)))
            }
        }
    }
}

private fun serverFromJson(json: JSONObject): Server = Server(
    id = json.getString("id"),
    name = json.getString("name"),
    protocol = json.getString("protocol"),
    host = if (json.isNull("host")) null else json.getString("host"),
    port = if (json.isNull("port")) null else json.getInt("port"),
    engine = json.getString("engine"),
    config = json.getJSONObject("config"),
)
