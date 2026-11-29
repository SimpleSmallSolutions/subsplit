# Subsplit for Linux

English | [Русский](README.ru.md) · [← Project](../README.md)

The script checks VPN subscriptions and publishes ordinary server lists on Linux.
Clients can refresh the lists on their own HTTPS schedule. It needs Python 3.11+ and Xray-core.

## First run

1. Install Xray-core and set its path in the [example configuration](config.example.toml).
2. Copy the example to your own `config.toml`. Set writable `state_dir` and `out_dir` paths,
   your `home_country`, and subscription URLs under `[[sources]]`. Restrict access with `chmod 600 config.toml`.
3. Check the settings. `--dry-run` prints the result and updates the local cache and report.
   Run without this flag to publish lists.

```bash
python3 subsplit.py -c config.toml --dry-run
python3 subsplit.py -c config.toml
```

| File | Contents |
| --- | --- |
| `ru.txt` | Exit in the home country |
| `world.txt` | Exit elsewhere |
| `<code>.txt` | Up to three countries from `subset_countries`. The separate `RU` list uses `country-ru.txt` |
| `bridge.txt` | Entry in the home country and exit outside it |

The network list URL for `bridge` uses the home country code. A custom `entry_cidr_url` may contain `{cc}`.
If the network list is unavailable and there is no cached copy, the run cannot produce a bridge list.

## If a subscription does not load

Check the URL and the log. If the response contains placeholders, set `user_agent` to the string of a
supported client. For subscriptions that require device registration, add the needed fields to the
source's `headers` table, such as `x-hwid` and `X-Device-ID` with the same persistent ID.
Custom headers are dropped on redirects. If the final endpoint needs them, configure its URL directly.
You can also read an exported subscription from a local file using `file`.

## Schedule and publish

1. For systemd, install the script at `/opt/subsplit/subsplit.py` and the configuration at
   `/etc/subsplit/config.toml`. Create a `subsplit` system user with access to the configuration and output directory.
2. Install `subsplit.service` and `subsplit.timer` in `/etc/systemd/system/`. Run
   `sudo systemctl daemon-reload`, `sudo systemctl start subsplit.service` and
   `sudo systemctl enable --now subsplit.timer`. Read the log with `journalctl -u subsplit`.
3. For nginx, use the [HTTPS configuration example](nginx-subsplit.conf) and a random token in the
   output path. Give the web server read access only, for example through the `www-data` group
   and `out_mode = "640"`. Add a URL such as `https://example.com/subsplit/<token>/world.txt` to the VPN client.

The Android app also offers a local subscription server, Tasker, settings backups and Custom profiles
with routing rules. The Linux script publishes ordinary server links.
