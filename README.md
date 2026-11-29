# Subsplit for Android

English | [Русский](README.ru.md)

Subsplit started as a companion app for v2rayNG and other V2Ray clients. It is for people who use
several VPN subscriptions and regularly want exits in the same countries. For example, you can keep
a list for your home country and lists for two other countries as providers change their servers.

Subsplit checks servers through the bundled Xray, detects each server's exit country, and checks
whether its entry address is in the home country. It then builds lists that v2rayNG can refresh as subscriptions.

| List | What is inside |
| --- | --- |
| `ru` | exit in the selected home country |
| `world` | exit outside the home country |
| `<code>` | up to three lists by exit country, e.g. `ge`, `kz` |
| `bridge` | the part of `world` whose server address (entry) is in the selected home country |

Subsplit can also build profiles with routing rules, run checks on a schedule or after a Wi-Fi loss,
and take commands from Tasker. The interface follows the phone language and supports English and Russian.

## Quick start

1. Install `Subsplit-<version>.apk` from the [releases](../../releases) (Android 8.0+, arm64).
2. In v2rayNG: Settings → Per-app proxy → Bypass mode → tick Subsplit.
3. In Subsplit: **Sources** → "+" → paste the subscription URL.
4. **Lists** → "Check now", then "To v2rayNG" on the lists you need.

Details: [Installation and first run](docs/install.md).

## Documentation

All pages: [docs/](docs/README.md).

- [Lists and how servers are sorted](docs/lists.md)
- [Routing rules and routed profiles](docs/routing.md), [ru_default rule set](presets/ru_default.json)
- [Automation](docs/automation.md), [Subsplit + Tasker](docs/subsplit-tasker.md), [v2rayNG + Tasker](docs/v2rayng-tasker.md)
- [Backup, security and battery](docs/backup-security.md)
- [Troubleshooting](docs/troubleshooting.md)
- [Architecture and building from source](docs/building.md)

## Linux script

The script checks subscriptions on a server and publishes lists for your VPN client. It requires
Python 3.11+ and Xray-core. Copy `script/config.example.toml`, set the paths, home country and sources,
then run `python3 script/subsplit.py -c config.toml --dry-run`. [Installation, timer and HTTPS setup](script/README.md).

## Status

Since 0.10.3, Subsplit lets you set a User-Agent and HWID per source. If a subscription fails to load or delivers placeholders, see [Source setup](docs/install.md#if-a-subscription-does-not-load).
If you are upgrading from an APK signed with the old key (before 0.10.2), export your settings, uninstall the app, install the APK with the new certificate, and restore the backup.

Previously, version 0.10.1 was verified on a real phone. Checked on an Android 14 emulator: the start, all five tabs in
English and Russian, and the subscription server service. The build, lint and the core tests pass.
Not verified separately: the behavior of the service and the Wi-Fi trigger in Doze, and the work of
routed Custom profiles in v2rayNG (the generated configs were checked with `xray run -test`).

## License

The Subsplit code is MIT (the `LICENSE` file). The APK includes the unmodified Xray-core binary (MPL-2.0)
and libraries under Apache-2.0; see [NOTICE.md](NOTICE.md).
