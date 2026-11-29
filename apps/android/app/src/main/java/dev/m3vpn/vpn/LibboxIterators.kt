package dev.m3vpn.vpn

import io.nekohasekai.libbox.NetworkInterface
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.RoutePrefix
import io.nekohasekai.libbox.RoutePrefixIterator
import io.nekohasekai.libbox.StringIterator

/** Adapter for the gomobile-generated iterator interfaces. */
class StringListIterator(private val values: List<String>) : StringIterator {
    private var index = 0

    override fun hasNext(): Boolean = index < values.size

    override fun len(): Int = values.size - index

    override fun next(): String = values[index++]
}

class NetworkInterfaceListIterator(
    private val values: List<NetworkInterface>,
) : NetworkInterfaceIterator {
    private var index = 0

    override fun hasNext(): Boolean = index < values.size

    override fun next(): NetworkInterface = values[index++]
}

fun StringIterator?.toList(): List<String> =
    if (this == null) emptyList() else buildList {
        while (hasNext()) add(next())
    }

fun RoutePrefixIterator?.toList(): List<RoutePrefix> =
    if (this == null) emptyList() else buildList {
        while (hasNext()) add(next())
    }
