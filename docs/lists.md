# Lists and how servers are sorted

English | [Русский](lists.ru.md) · [← Documentation](README.md)

Subsplit connects to every server of your subscriptions through the bundled Xray and sorts the ones that work into lists by where they really exit.

| List | What is inside |
| --- | --- |
| `ru` | exit in the selected home country |
| `world` | exit anywhere else |
| `<code>` | up to three lists by exit country (Settings → "Country 1/2/3"), e.g. `ge`, `kz`; each is a subset of `world` |
| `bridge` | the part of `world` whose server address (entry) is in the home country |
| `routed` | your own servers as profiles with routing rules baked in, see [Routing rules](routing.md) |

## How the countries are determined

- **Exit country**: Cloudflare trace on ordinary sites (cloudflare.com, chatgpt.com), tried in order until one answers.
- **Second measurement**: IP-check services (ipinfo.io and others). If they see another country, the server uses split routing; its name shows the checker's country code.
- **Entry**: the first IPv4 address of the server is looked up in the CIDR list for the selected home country. By default, the Loyalsoldier URL is built from that country code (for example, `ge.txt`); a custom URL may contain `{cc}`. If it cannot be downloaded and there is no cache for that country, the `bridge` list is not built.

## What gets into a list

- Dead servers, stub entries ("app not supported") and duplicates are dropped; the log says how many and why.
- Inside a list, your own servers come first, then the rest by latency.
- Own servers (the Own tab) are added to the lists you choose without checking.
- If a list comes out empty, the previous version of it is kept.

## Names

Settings → "Name template" sets how servers are named in the lists. Fields: `{flag}` `{cc}` (exit country), `{split}` (the checker's country for split routing), `{checker}`, `{name}` (original name), `{source}` (subscription), `{ms}` (latency). Group and entry labels use the selected home country.

## Getting a list into a client

- "Links" copies all links of a list to the clipboard.
- "Address" copies the address of the local subscription: `http://127.0.0.1:<port>/<secret-key>/<list>.txt`. The local server ("Subscription server" on the Lists tab) has to be on; the port is shown there and set in Settings (a new install picks a random one). If the server could not start, the Lists tab says why and offers "Retry".
- "To v2rayNG" hands that address to v2rayNG through its `v2rayng://install-sub` link.
- A country list is named after the country code, so changing the country changes the address.
- The home list uses `ru.txt`. If `RU` is selected as an additional country, its separate list uses `country-ru.txt`. After changing the home country, run a check in Subsplit, then refresh the subscriptions in the client.

## Protocol filter

Settings → "Exclude protocols": the ticked ones (Shadowsocks, for example) are not checked and do not
get into the lists. Own servers are not affected by the filter.

## Limitations

- Not carried over into links: `mux` (enable Mux in v2rayNG if you need it), `finalmask`/fragmentation,
  `dialerProxy`/`proxySettings` chains. Skipped: kcp, shadowsocks with a plugin, hysteria2 with obfs,
  TLS without certificate verification, VLESS without encryption to a public address (Xray 26 itself forbids it).
- The exit country comes from Cloudflare (`loc` in the trace); entry is detected with the selected
  home country's CIDR list. A provider may send different sites out through different
  countries; Subsplit sees the exit for cloudflare.com/chatgpt.com and for the IP-check services.
- The minimum schedule interval in Android is 15 minutes. In Doze mode a run may be delayed.
- If a source fails to load, see [User-Agent and HWID setup](install.md#if-a-subscription-does-not-load).
