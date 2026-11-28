# Subsplit for Android

English | [Русский](README.ru.md)

Subsplit takes your VPN subscriptions, connects to every server through the bundled Xray, finds out
the real exit country and the entry country, and builds lists that v2rayNG picks up as an ordinary subscription:

| List | What is inside |
| --- | --- |
| `home` | exit inside home country |
| `world` | exit outside home coumtry |
| `<code>` | up to three lists by exit country, e.g. `ge`, `kz` |
| `bridge` | the part of `world` whose server address (entry) is in the selected home country |

It can also build profiles with routing rules baked in, runs checks on a schedule or after a Wi-Fi loss,
and takes commands from Tasker. The tool is aimed mostly at Russian-speaking users, which is why "home"
defaults to Russia. The interface is in English and Russian and follows the phone language.

## Quick start

1. Install `Subsplit-<version>.apk` from the [releases](../../releases) (Android 8.0+, arm64).
2. In v2rayNG: Settings → Per-app proxy → Bypass mode → tick Subsplit.
3. In Subsplit: **Sources** → "+" → paste the subscription URL.
4. **Lists** → "Check now", then "To v2rayNG" on the lists you need.

Details: [Installation and first run](docs/install.md).

## Documentation

All pages: [docs/](docs/README.md).

- [Lists and how servers are sorted](docs/lists.md)
- [Routing rules and routed profiles](docs/routing.md)
- [Automation](docs/automation.md), [Subsplit + Tasker](docs/subsplit-tasker.md), [v2rayNG + Tasker](docs/v2rayng-tasker.md)
- [Backup, security and battery](docs/backup-security.md)
- [Troubleshooting](docs/troubleshooting.md)
- [Architecture and building from source](docs/building.md)
- [Server script](script/README.md): the same sorting as a daily job on a Linux server

## Status

Version 0.10.3: the author confirmed NETZ subscriptions with the INCY User-Agent and HWID on a real phone on 2026-11-27. All IDs are included in backups, including encrypted backups, and can be edited or regenerated. Build, lint, core and backup tests pass. Upgrading from 0.10.1 requires exporting settings, uninstalling the old app, installing the APK signed with the new SimpleSmallSolutions certificate, and restoring the backup.

Previously, version 0.10.1 was verified on a real phone. Checked on an Android 14 emulator: the start, all five tabs in
English and Russian, and the subscription server service. The build, lint and the core tests pass.
Not verified separately: the behavior of the service and the Wi-Fi trigger in Doze, and the work of
routed Custom profiles in v2rayNG (the generated configs were checked with `xray run -test`).

## License

The Subsplit code is MIT (the `LICENSE` file). The APK includes the unmodified Xray-core binary (MPL-2.0)
and libraries under Apache-2.0; see [NOTICE.md](NOTICE.md).
