# P6 — Android (в работе)

## Архитектура

Android-клиент использует **Kotlin + Jetpack Compose** для UI и общий
**Rust-core** (`crates/mobile`), который компилируется в нативный `.so` через
JNI (`cargo-ndk`). Это отдельный клиент, а не порт Linux-TUN-helper'а:

- `VpnService` создаёт tun-устройство без root;
- sing-box/Xray выполняют проксирование;
- UI на Compose переиспользует `m3vpn-parser` и конфиг-генерацию.

Почему не Tauri 2: `VpnService`, foreground service, уведомления и split
tunneling всё равно требуют нативного Kotlin, а десктопный Rust-бэкенд завязан
на systemd/pkexec/nft и не переносится.

## Milestone 1 — фундамент (готово)

### `crates/mobile`

Чистый Rust-крэйт, собирается на хосте и на Android:

- `parse` — разбор подписок через `m3vpn-parser` в плоские записи
  (`id/name/protocol/host/port/engine/config`);
- `convert` — перевод Xray-аутбаундов (vless/vmess/trojan/shadowsocks/socks/
  http) в sing-box: TLS/Reality, transport ws/grpc/http/tcp-http;
- `config` — сборка полного sing-box-конфига с `tun` inbound (без
  `auto_route`: маршрутами управляет `VpnService`);
- `jni` — тонкий JNI-слой (`NativeCore.parseSubscription`, `.buildConfig`,
  `.version`), все методы общаются JSON-строками;
- 9 unit-тестов на разбор и генерацию конфигов.

### `apps/android`

- Gradle Kotlin DSL + Compose + Material 3, `minSdk 26`;
- `NativeCore` — загрузка `libm3vpn_mobile.so` и парсинг серверов;
- `M3VpnService` — `VpnService` + foreground notification + канал;
- `MainActivity` — импорт подписки, список серверов, кнопка подключения
  с запросом разрешения на VPN и уведомления;
- адаптивная иконка и иконка уведомления без бинарных ресурсов.

### CI

- `crates/mobile` проверяется в обычном CI (fmt/clippy/test);
- `.github/workflows/android.yml` ставит NDK + Rust-таргеты + `cargo-ndk`,
  собирает `.so` для `arm64-v8a` и `x86_64`, затем `assembleDebug`.

## Что дальше (milestone 2+)

1. Запуск sing-box с tun-fd из `VpnService` и реальный трафик.
2. Проброс хоста прокси через реальный интерфейс (защита от петли).
3. Foreground service, автозапуск, тайлы/быстрое подключение.
4. Per-app split tunneling через `VpnService.Builder.addDisallowedApplication`.
5. Экспорт QR, импорт share-ссылок, управление профилями.
6. Google Play / F-Droid, подпись и упаковка.

## Ограничения milestone 1

- VPN-интерфейс поднимается, но туннельная передача ещё не подключена
  (следующий milestone); APK пока не публикуется в сторы.
- Не протестировано локально: на машине нет Android SDK/NDK/Gradle, сборку
  проверяет CI.
