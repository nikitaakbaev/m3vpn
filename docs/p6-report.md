# P6 — Android

## Архитектура

Android-клиент — отдельное приложение на **Kotlin + Jetpack Compose** с общим
Rust-core (`crates/mobile`) через JNI и **sing-box `libbox`** для туннеля.
Это не порт Linux-TUN-helper'а: `VpnService` владеет tun-устройством, а libbox
создаёт его через `PlatformInterface.openTun` и сразу получает fd.

Почему не Tauri 2: `VpnService`, foreground service, уведомления и split
tunneling всё равно требуют нативного Kotlin, а десктопный Rust-бэкенд завязан
на systemd/pkexec/nft.

## Что готово

### Rust-core `crates/mobile`

- разбор подписок через `m3vpn-parser`;
- конвертация Xray → sing-box: vless/vmess/trojan/shadowsocks/socks/http,
  TLS/Reality, transport ws/grpc/http/tcp-http;
- sing-box 1.14-совместимый TUN-конфиг (`address`, типизированный DNS);
- JNI: `parseSubscription`, `buildConfig`, `version`;
- 9 unit-тестов, clippy чистый.

### `libbox`

- `apps/android/app/libs/libbox.aar` собран из закреплённого hiddify-sing-box
  (gomobile, теги `with_awg`, `with_gvisor`, `with_quic`, `with_utls`,
  `with_clash_api`) для `arm64-v8a` и `x86_64`;
- `scripts/build-libbox-android.sh` и workflow `libbox.yml` пересобирают AAR
  из исходников.

### Android app

- импорт подписки по URL (HTTP(S), лимит 2 МБ) и из share/VIEW-ссылок;
- сохранение серверов и настроек;
- QR-код подписки;
- per-app split tunneling (выбор приложений + `addDisallowedApplication`);
- DNS в UI;
- foreground notification с кнопкой «Отключить», `START_STICKY`, `onRevoke`;
- `LibboxPlatform` реализует `PlatformInterface`: `openTun`, `protect`,
  интерфейсы, default-interface monitor, connection owner;
- `LibboxHandler` реализует `CommandServerHandler`;
- запуск: `Libbox.setup` → `newCommandServer` → `start` →
  `startOrReloadService`.

### Проверки

- обычный CI: mobile core, desktop, parser, helper, Playwright — зелёный;
- Android CI: `.so` для arm64/x86_64, `assembleDebug`, artifact APK;
- **emulator smoke** (API 35, x86_64): APK ставится, приложение запускается,
  libbox загружается, `Libbox.checkConfig` принимает сгенерированные конфиги
  vless/Reality+ws и hysteria2, `hasTunInbound` = true;
- **tunnel start** в эмуляторе: после `appops ACTIVATE_VPN` приложение
  запускает debug-конфиг с `direct` outbound, libbox вызывает
  `openTun`/`VpnService.Builder.establish`, сервис логирует `tunnel started`,
  падений нет. Это проверяет весь путь `Libbox.setup` → `CommandServer` →
  `PlatformInterface.openTun` → `VpnService`.

## Что осталось

1. **Живой прокси** — проверить на устройстве с реальной подпиской: трафик
   через vless/hysteria2, DNS, смена Wi-Fi/LTE, split, восстановление после
   kill. В эмуляторе проверен старт tun с `direct` outbound, но не реальный
   прокси-сервер.
2. **QR-сканер** — сейчас есть генерация QR; для импорта нужен CameraX/ML Kit.
3. **Подпись и сторы** — release-keystore, Google Play и F-Droid, политика
   конфиденциальности, скриншоты и метаданные.
4. **Foreground-сервис** — тонкая настройка поведения при сворачивании и
   перезагрузке на разных прошивках.

Эти пункты требуют реального устройства, сервера и внешних аккаунтов; в CI
проверяется сборка, загрузка нативного ядра и валидность конфигов.
