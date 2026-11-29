package dev.m3vpn.vpn

/**
 * Whether this build carries the native tunnel payload. The libbox AAR is
 * bundled in `app/libs` (arm64 + x86_64), so TUN mode is available.
 */
object TunnelRuntime {
    const val available: Boolean = true

    const val missingMessage: String =
        "TUN-ядро не загрузилось. Пересоберите APK с libbox AAR (docs/p6-report.md)."
}
