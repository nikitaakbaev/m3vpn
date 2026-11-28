# Проверка релизных артефактов

## GitHub build provenance

Каждый релиз содержит attestation для пакетов и `SHA256SUMS`:

```bash
gh attestation verify m3vpn-1.0.0-1-x86_64.pkg.tar.zst \
  --repo nikitaakbaev/m3vpn
gh attestation verify SHA256SUMS --repo nikitaakbaev/m3vpn
```

## SHA-256

```bash
sha256sum -c SHA256SUMS
```

## minisign

Если в репозитории настроен секрет `MINISIGN_SECRET_KEY`, release workflow
дополнительно создаёт `SHA256SUMS.minisig`. Секрет должен содержать
незашифрованный secret key: CI не может ввести пароль. Публичный ключ
проекта нужно добавить в release notes или в этот документ после генерации.

```bash
minisign -Vm SHA256SUMS -P <публичный-ключ>
```

Без настроенного секрета подпись не создаётся, но GitHub attestation и
`SHA256SUMS` остаются обязательными.

## AUR

```bash
bash scripts/publish-aur.sh 1.0.0 dist/SHA256SUMS
```

Скрипт требует SSH-ключ AUR и заранее опубликованный GitHub Release:
он подставляет SHA-256 из `SHA256SUMS` и делает push в
`ssh://aur@aur.archlinux.org/m3vpn-bin.git`.

## Структурный smoke

```bash
bash scripts/verify-package.sh dist
```

Проверяются бинарник, helper, sidecars, systemd unit, desktop-файл и все
лицензии во всех форматах пакетов.
