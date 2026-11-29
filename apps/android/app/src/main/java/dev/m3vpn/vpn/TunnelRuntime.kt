package dev.m3vpn.vpn

/**
 * Single place that decides whether the native tunnel payload is bundled.
 *
 * The VpnService shell is complete, but a usable tunnel needs the sing-box
 * `libbox` AAR (built from the pinned hiddify fork with gomobile) plus the
 * Android platform bridge. Until that library is included, the service must
 * not establish a tun device: doing so would route all traffic into a tunnel
 * with no proxy and cut the device off.
 */
object TunnelRuntime {
    const val available: Boolean = false

    const val missingMessage: String =
        "TUN-ядро ещё не подключено в этой сборке. Нужен libbox AAR (см. docs/p6-report.md)."
}
