# P6 — Android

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

## Что готово

### `crates/mobile`

- `parse` — разбор подписок через `m3vpn-parser` в записи
  `id/name/protocol/host/port/engine/config`;
- `convert` — перевод Xray-аутбаундов (vless/vmess/trojan/shadowsocks/socks/
  http) в sing-box: TLS/Reality, transport ws/grpc/http/tcp-http;
- `config` — сборка полного sing-box-конфига с `tun` inbound (без
  `auto_route`: маршрутами управляет `VpnService`);
- `jni` — тонкий JNI-слой (`NativeCore.parseSubscription`, `.buildConfig`,
  `.version`), все методы общаются JSON-строками;
- 9 unit-тестов, clippy чистый; CI собирает `.so` под `arm64-v8a` и `x86_64`.

### `apps/android`

- Gradle Kotlin DSL + Compose + Material 3, `minSdk 26`;
- импорт подписки по URL (HTTP(S) с лимитом 2 МБ) или из share-ссылки;
- share/VIEW intent-filter для `vless://`, `vmess://`, `trojan://`, `ss://`,
  `hysteria2://`, `tuic://`, `awg://`;
- список серверов, сохранение в SharedPreferences;
- QR-код подписки;
- per-app split tunneling: выбор приложений, `addDisallowedApplication`;
- foreground notification с кнопкой «Отключить», `START_STICKY`, `onRevoke`;
- DNS настраивается в UI;
- APK собирается в CI (`m3vpn-android-debug`).

## Почему TUN пока не включается

`TunnelRuntime.available = false`. В этой сборке нет sing-box `libbox` AAR,
поэтому `VpnService` намеренно не поднимает tun: иначе весь трафик ушёл бы в
туннель без прокси и устройство осталось бы без сети. Кнопка подключения
показывает это сообщение.

## Осталось до полноценного P6

1. **libbox Android** — `scripts/build-libbox-android.sh` собирает AAR из
   закреплённого hiddify-sing-box (gomobile) и кладёт в `app/libs`; Gradle
   подхватывает его автоматически, когда файл есть.
2. **Platform bridge** — реализовать `PlatformInterface` (openTun поверх
   `VpnService.Builder`, `protect`, `findConnectionOwner`, per-app UID).
3. **Tunnel lifecycle** — start/stop libbox, передача tun-fd, обработка
   ошибок и автоперезапуск.
4. **Проверка на устройстве/эмуляторе** — реальный трафик, DNS, split,
   переключение сетей.
5. **Публикация** — подпись release-APK, Google Play и F-Droid, политика
   конфиденциальности.
6. **QR-сканер** — сейчас есть только генерация QR; для импорта нужен
   CameraX/ML Kit.

Эти пункты требуют Android-устройства/эмулятора и внешних аккаунтов, поэтому
P6 нельзя честно закрыть только сборкой APK.
