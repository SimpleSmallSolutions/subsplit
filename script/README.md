# subsplit

English | [Русский](README.ru.md)

Once a day it fetches the subscriptions, connects to every server through Xray,
finds out the real exit country, checks the entry country and publishes 4 subscriptions.

The exit country is taken from Cloudflare trace on ordinary sites (cloudflare.com, chatgpt.com).
IP-check services (ipinfo and others) are queried as a second measurement: many "bridges" with an
entry in Russia send those out through Russia and the rest of the traffic abroad. Such servers are marked " ⇄RU".

| File | What is inside |
| --- | --- |
| `ru.txt` | exit in Russia |
| `world.txt` | exit outside Russia |
| `<code>.txt` | up to three lists by exit country (`subset_countries`, e.g. `ge.txt`, `kz.txt`) |
| `bridge.txt` | a subset of `world`: the entry (server address) is in Russia, the exit is abroad |

Dead servers, stubs and duplicates are dropped; within a group servers are sorted by latency.
The output is ordinary links (`vless://`, `trojan://`, `hysteria2://`, `ss://`, `vmess://`),
so your routing rules in v2rayNG apply to them.

The script writes its log in English.

## Installation (Debian 12 / Ubuntu 24.04; Python 3.11+)

```bash
sudo apt install -y python3 unzip curl openssl
sudo useradd --system --home /var/lib/subsplit --shell /usr/sbin/nologin subsplit

# Xray-core
cd /tmp && curl -LO https://github.com/XTLS/Xray-core/releases/latest/download/Xray-linux-64.zip
sudo unzip -o Xray-linux-64.zip xray -d /usr/local/bin && sudo chmod 755 /usr/local/bin/xray

# the script and the config
sudo install -D -m 755 subsplit.py /opt/subsplit/subsplit.py
sudo install -D -m 600 -o subsplit -g subsplit config.example.toml /etc/subsplit/config.toml
TOKEN=$(openssl rand -hex 16); echo "TOKEN=$TOKEN"
sudo sed -i "s/CHANGE_ME_TOKEN/$TOKEN/" /etc/subsplit/config.toml
# the served directory: nginx group (www-data), setgid, so the 0640 files are readable by nginx only
sudo install -d -m 2750 -o subsplit -g www-data /var/www/subsplit
sudo install -d -m 700 -o subsplit -g subsplit /var/lib/subsplit
sudoedit /etc/subsplit/config.toml        # paste the subscription URLs
```

A trial run that writes no files:

```bash
sudo -u subsplit python3 /opt/subsplit/subsplit.py -c /etc/subsplit/config.toml --dry-run
```

The timer and serving:

```bash
sudo cp subsplit.service subsplit.timer /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl start subsplit.service && journalctl -u subsplit -n 40 --no-pager
sudo systemctl enable --now subsplit.timer
# nginx: paste nginx-subsplit.conf into the server{} block with HTTPS, then
sudo nginx -t && sudo systemctl reload nginx
```

In v2rayNG: subscriptions → "+" → `https://YOUR_DOMAIN/subsplit/<TOKEN>/world.txt` (and likewise `ru`, `ge`, `bridge`).

## Diagnostics

- `journalctl -u subsplit` is the log of a run: what was skipped and why, the totals per group.
- `/var/lib/subsplit/status.json` has, per server: exit country and IP, what the checkers see
  (`checker_country`, `split`), entry IP, latency, error.

## Behavior on failures

- A subscription did not download or is empty → the last good version from the cache is used.
- A group came out empty → yesterday's file stays (`keep_previous_if_empty`).
- No server answered (no network on the host) → the files are left untouched, exit code 3.
- A second start while a run is in progress is blocked.

## Limitations

- Not carried over into links: `mux` (enable Mux in the v2rayNG settings if you need it),
  `finalmask`/fragmentation, `dialerProxy`/`proxySettings` chains.
- Skipped: kcp, shadowsocks with a plugin, hysteria2 with obfs, TLS without certificate verification,
  VLESS without encryption to a public address (Xray 26 itself rejects it).
- The check runs from your server. If a provider lets only Russian IPs reach a server
  (some of the "whitelists"), that server looks dead from a VPS abroad.
- The exit country comes from Cloudflare (`loc` in the trace). A provider may route different sites
  through different exits; subsplit sees the exit for cloudflare.com/chatgpt.com and for the IP-check services.
- An entry "in Russia" is detected by the first IPv4 address of the server and the Loyalsoldier `ru.txt` network list.
- The `Streisand` User-Agent for providers that restrict clients works around their restriction;
  this may be against their terms.

## Security

The output files contain working keys. Access is only through the secret token in the path,
only over HTTPS, with `access_log off` and directory listing closed. Files are written with mode 0640
(owner subsplit, group www-data), so other users of the server cannot read them
(`out_mode` in the config if you need something else).

During a check Xray opens local HTTP proxies on 127.0.0.1; only requests to the geo services from
the config are allowed through them, everything else is blocked. Subscription downloads
are limited to 20 MB. If the token is compromised,
generate a new one, rename the directory and update `out_dir`.
