# Subsplit for Android

English | [Русский](README.ru.md)

The app takes your VPN subscriptions, connects to every server through the bundled Xray,
finds out the real exit country and the entry country, and builds 4 lists:

| List | What is inside |
| --- | --- |
| `ru` | exit in Russia |
| `world` | exit outside Russia |
| `<code>` | up to three lists by exit country (Settings → "Country 1/2/3"), e.g. `ge`, `kz` |
| `bridge` | the part of `world` whose server address (entry) is in a Russian network |

The exit country is taken from Cloudflare trace on ordinary sites (cloudflare.com, chatgpt.com).
IP-check services are queried as a second measurement. If they see another country, the server
uses split routing (typical for "bridges" with an entry in Russia): the server is marked " ⇄RU",
and the app shows "checkers see RU".

The lists can be viewed and copied in the app. A local server also serves them at
`http://127.0.0.1:18080/<secret-key>/<list>.txt`, and v2rayNG fetches them as an ordinary subscription
(the address is copied with the "Address" button or handed to v2rayNG with the "To v2rayNG" button).
Your own servers are added to the chosen lists without checking.

The tool is aimed mostly at Russian-speaking users, which is why "home" defaults to Russia. The
interface is in English and Russian and follows the phone language.

## Installation

1. Install `Subsplit-<version>.apk` (Android 8.0+, arm64; there is an x86_64 build for the emulator).
2. On the first start allow notifications: without them Android does not show the background service.
3. **v2rayNG → Settings → Per-app proxy:** Bypass mode, tick Subsplit.
   Otherwise the check goes through the VPN that is already on, and the latencies are skewed.
   If the exclusion is not set up, the app warns about it on the main screen.
4. Settings → "Turn off optimization": the service, the schedule and Tasker work more reliably that way.

## How to use it

1. **Sources** → "+": name, URL, User-Agent. If the provider returns "app not supported" stubs,
   choose `Streisand`. Instead of a URL you can paste the subscription content itself
   (base64, a list of links or JSON): it is checked like an ordinary subscription
   but does not update itself.
2. **Own** → "+": one link or many at once (base64, a list or JSON work too) and the lists to add
   them to. Every server becomes a separate entry; duplicates are skipped.
3. **Lists** → "Check now". The log of the check opens right there.
4. Every list has buttons:
   - "Links": copy all links (in v2rayNG: import from clipboard);
   - "Address": copy the address of the local subscription;
   - "To v2rayNG": add the subscription to v2rayNG with one tap (through `v2rayng://install-sub`).
     Then update the subscription in v2rayNG. "Subscription server" has to be on.
5. Tapping a server in an expanded list copies its link.

## Protocol filter

Settings → "Exclude protocols": the ticked ones (Shadowsocks, for example) are not checked and do not
get into the lists. Own servers are not affected by the filter.

## Automation

- **Schedule:** Settings → "Auto-check": off, 1, 3, 6, 12 or 24 hours (WorkManager, needs a network).
- **Check when Wi-Fi disconnects:** when Wi-Fi is lost, a check is scheduled N minutes later
  (5 by default). If Wi-Fi comes back earlier, it is cancelled. The network is watched by the same
  persistent service that serves the subscriptions: Android does not tell apps about network changes
  through the manifest.
- **Tasker**: the "Send Intent" action: Package `com.samas.subsplit`,
  Class `com.samas.subsplit.TaskerReceiver`, Target: Broadcast Receiver (without Package/Class
  Android 8+ does not deliver the intent), Action:
  - `com.samas.subsplit.action.RUN`: run a check;
  - `com.samas.subsplit.action.SERVER_START` / `SERVER_STOP`: the subscription server.

  If a Tasker key is set in the settings, add the extra `key:<key>`. For RUN you can pass
  `request_id:<anything>`; it comes back in the events.
  When a check starts, `com.samas.subsplit.action.STARTED` is broadcast (`%reason %request_id`);
  when it ends, `com.samas.subsplit.action.DONE` with the variables `%success %error %working %checked
  %reason %request_id %lists %finished` and a counter per list: `%list_ru %list_world %list_bridge
  %list_ge`… Details are in [docs/subsplit-tasker.md](docs/subsplit-tasker.md).
  Controlling v2rayNG itself from Tasker (plugin, `v2rayng://` links, restart) is covered in
  [docs/v2rayng-tasker.md](docs/v2rayng-tasker.md).

## Settings backup

Settings → "Settings backup": "Save…" writes a file with all subscriptions, own servers
and settings (to an SD card, the cloud, anywhere the system file picker reaches);
"Restore…" replaces the current settings with the content of the file. With a password the file is
encrypted with AES-256-GCM (the key is derived from the password with PBKDF2-HMAC-SHA256, 210,000
iterations); without one it is plain JSON.
The Android system backup and device-to-device transfer are disabled for Subsplit: the data holds server keys.

## Security and battery use

- **The local server** serves the lists only at an address with a secret key (128 bits): loopback on
  Android is reachable by any app, and without the key any of them could take the server keys.
  The key is changed in the settings ("Change the key"); after that add the subscriptions to v2rayNG again.
- **During a check** Xray opens local HTTP proxies; only requests to the geo services are let
  through them and everything else is blocked, so other apps cannot use them.
- **Tasker:** a key can be set; commands without the extra `key:<key>` are then ignored.
- **Clipboard:** copied links and addresses are marked as sensitive (Android 13+ does not show them
  in the pop-up preview or in keyboards).
- Subscriptions over `http://` (without TLS) are highlighted with a warning; responses larger than 20 MB are dropped.
- **Battery:** all configs are tested with a single Xray run (on an error the culprit is found by
  bisection), the screen refreshes the status only while it is visible, the list of Russian networks
  is downloaded at most once in 20 hours, and the check after a Wi-Fi loss runs at most once in
  30 minutes. The subscription server uses no CPU while idle (it waits for a connection).
- The build script verifies the SHA-256 of the downloaded Xray against the `.dgst` file of the release.

## How it is built

- `core/` is plain Kotlin without Android: parsing of links and JSON configs, the check through Xray,
  groups, the local HTTP server. The logic is the same as in `subsplit.py`. Link parsing was
  cross-checked against the Python version on real configs. The texts the core shows to the user
  (check log, errors, warnings) live in `core/src/main/resources/subsplit/messages*.properties`.
- `app/` is the Compose interface, WorkManager (the checks), a foreground service
  (the server on 127.0.0.1 and the Wi-Fi watch) and the intent receiver for Tasker. Interface texts
  are in `res/values/strings.xml` (English) and `res/values-ru/strings.xml` (Russian).
- Xray sits in the APK as `lib/<abi>/libxray.so` and is started as a separate process from
  `nativeLibraryDir`. One Xray with N local HTTP inbounds is brought up per check.
- App data: `files/config.json` (settings), `files/engine/` (subscription cache, `out/*.txt`,
  `status.json`), `files/last.log`. Backup is switched off: the files hold server keys.

## Building from source

You need JDK 17+ and the Android SDK (platform 36, build-tools 36.x).

```bash
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
scripts/fetch-xray.sh              # downloads Xray for arm64-v8a and x86_64 into app/src/main/jniLibs
./gradlew :core:test               # core tests
./gradlew :app:assembleRelease     # signed from keystore.properties, see below
```

Signing: `keystore.properties` and `subsplit-release.jks` sit next to the project (they do not get
into git, see `.gitignore`). Build updates with **the same key**, otherwise Android refuses to
update the app in place and it has to be removed together with its settings. Keep the key in a safe place.

End-to-end test of the core on a rig with local VLESS servers and mock geo services:
`XRAY_BIN=/path/to/xray E2E_BASE=http://127.0.0.9:8000 ./gradlew :core:test`
or simply `XRAY_BIN=/path/to/xray core/src/test/e2e/run.sh` (it brings the rig up itself).

Build in GitHub Actions: `.github/workflows/build.yml`. If the secrets `KEYSTORE_B64`,
`KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD` are set, a signed release is built, otherwise a debug build.

## Routing rules and "Own servers with routes"

The Rules tab.

- **Rule sets** are in the v2rayNG format. "From clipboard" pastes what v2rayNG gave you
  (Settings → Routing → export rules to clipboard); edit it, then "To clipboard" and back into
  v2rayNG with its import of rules from the clipboard (the current rules there are replaced).
- **Service catalog.** In the set editor "+ From the service catalog", in a rule "Add services from the catalog…":
  ready-made categories (ads, malware, telemetry, AI, Claude, OpenAI, YouTube, Telegram, Discord, games,
  crypto exchanges, Russian sites and so on). Address-based categories are merged into one rule; conditions
  on protocol and port (BitTorrent, QUIC) are added as separate rules.
- **The routed group.** An own server with the `routed` group (the Own tab) is served as the
  `routed.txt` list: a JSON array of Xray Custom profiles with the rules of the chosen set baked in.
  The routing of v2rayNG itself is not applied to such profiles. With several servers in the group,
  the "⚖ all routed" profile comes first: its `proxy` is a least-ping balancer over them.
  A v2rayNG policy group cannot be built from Custom profiles: v2rayNG does not include them in a
  group, and the connection fails with `balancer balancer-main not found`.
- **Tags** in the rules: `proxy` is the server itself, plus `direct` and `block`; any other name is a
  Subsplit group (`ru`, `ge`, `world`…) whose own servers are baked in as outbounds (several become a
  least-ping balancer); the name of an own server works too. If there are no such servers, the rule
  goes to `proxy` (a warning is shown on the tab).
- "Everything that matched no rule" is the outbound for traffic no rule caught (and for Xray's own
  DNS queries). For a "Home" mode: ad/malware rules → block, the ge rules → ge, everything else → direct.
- **Template** (DNS, inbounds, sniffing, system rules): the built-in one matches the v2rayNG default;
  your own is better: in v2rayNG, on a server, Share → copy the full configuration, then
  "From v2rayNG". Servers, keys and user rules are removed from it, and the rules of the set take
  the place of the line `{"subsplit":"user-rules"}`. The template can be edited by hand.
- **Rules for lists.** Any ordinary list (country, world, ru, bridge) can be given a set:
  `<list>-r.txt` appears next to it with the same servers as Custom profiles with the rules baked
  in (the 40 fastest) and the "⚖ best <list> (8)" profile with a least-ping balancer first. The
  ordinary list stays. Tags in the rules are still filled with the own servers of the groups.
- Profiles from a subscription get a new GUID on every update. To switch through Tasker,
  copy the JSON (the "JSON" button) and paste it into v2rayNG from the clipboard: the GUID then stays the same.
- Per-app rules (`process`) work only in Xray tun mode, as in v2rayNG itself.
- Tasker: the DONE event gains `%list_routed`.

## Geo data

The routing rules and the service catalog are designed for the
[Chocolate4U/Iran-v2ray-rules](https://github.com/Chocolate4U/Iran-v2ray-rules) geo files (`geosite.dat`, `geoip.dat`).
In v2rayNG: Asset files → Geo files source → `Chocolate4U/Iran-v2ray-rules`, then update the files.

- With the Loyalsoldier and runetfreedom sources all catalog categories work except `malware`, `phishing`
  and `cryptominers` (marked "Chocolate4U geo files only" in the catalog): Xray does not start with them.
- The catalog tags were checked against the Chocolate4U files of 14 November 2026; the set of tags in geo files changes over time.
- Subsplit neither contains nor downloads the geo files: v2rayNG keeps them.

## Limitations

- Not carried over into links: `mux` (enable Mux in v2rayNG if you need it), `finalmask`/fragmentation,
  `dialerProxy`/`proxySettings` chains. Skipped: kcp, shadowsocks with a plugin, hysteria2 with obfs,
  TLS without certificate verification, VLESS without encryption to a public address (Xray 26 itself forbids it).
- The exit country comes from Cloudflare (`loc` in the trace); the entry in Russia is detected with the
  Loyalsoldier `ru.txt` network list. A provider may send different sites out through different
  countries; Subsplit sees the exit for cloudflare.com/chatgpt.com and for the IP-check services.
- The minimum schedule interval in Android is 15 minutes. In Doze mode a run may be delayed.
- The `Streisand` User-Agent for providers that restrict clients works around their restriction,
  which may be against their terms of service.

## Not yet tested on a device

The build, lint, the core tests and API 26 compatibility of the calls have been checked. On an
Android 14 emulator: the start, all five tabs in English and Russian, and the subscription server
service. Not yet
tested on a phone: starting `libxray.so` (other clients do the same, but your particular Android may
surprise), the behavior of the service and the Wi-Fi trigger in Doze, importing a subscription with
the "To v2rayNG" button, the work of routed Custom profiles in v2rayNG (the generated configs were
checked with `xray run -test`).
If something goes wrong, start with the log on the main screen.

## License

The Subsplit code is MIT (the `LICENSE` file). The APK includes the unmodified Xray-core binary (MPL-2.0)
and libraries under Apache-2.0; see `NOTICE.md`.
