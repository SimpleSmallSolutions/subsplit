# Routing rules and routed profiles

English | [Русский](routing.ru.md) · [← Documentation](README.md)

The Rules tab builds profiles with routing rules baked in: for your own servers (the `routed` group) and for any ordinary list. Everything here is designed for v2rayNG and its formats; it has not been tested with other clients.

- **Rule sets** are in the v2rayNG format. "From clipboard" pastes what v2rayNG gave you
  (Settings → Routing → export rules to clipboard); edit it, then "To clipboard" and back into
  v2rayNG with its import of rules from the clipboard (the current rules there are replaced).
- **Service catalog.** In the set editor "+ From the service catalog", in a rule "Add services from the catalog…":
  ready-made categories (ads, malware, telemetry, AI, Claude, OpenAI, YouTube, Telegram, Discord, games,
  crypto exchanges, Russian sites and so on). Address-based categories are merged into one rule; conditions
  on protocol and port (BitTorrent, QUIC) are added as separate rules.
- **The routed group.** An own server with the `routed` group (the Own tab) is served as the
  `routed.txt` list: a JSON array of Xray Custom profiles with the rules of the chosen set baked in.
  Subsplit creates one profile per server. v2rayNG uses the routing rules from each profile.
  Turn on **Create ⚖ all routed** to add a profile that selects a server by latency.
  The switch is off by default. The combined profile appears when at least two servers are available.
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

## Recommended ru_default rule set

[`ru_default.json`](../presets/ru_default.json) is a rule set for keeping the VPN on in Russia.
Russian sites matched by the rules connect directly. Other traffic uses the VPN by default.
Use it when local sites work best over your direct connection and other traffic should go through
the selected VPN server.

In Subsplit, open **Rules → Rule sets → Add ru_default**. Review the rules, save your copy, and
assign it to `routed` or to a list. You can also import the file contents in v2rayNG with
“Import rules from clipboard”. This replaces the rules currently configured in the client.

## Geo data

The routing rules and the service catalog are designed for the
[Chocolate4U/Iran-v2ray-rules](https://github.com/Chocolate4U/Iran-v2ray-rules) geo files (`geosite.dat`, `geoip.dat`).
In v2rayNG: Asset files → Geo files source → `Chocolate4U/Iran-v2ray-rules`, then update the files.

- With the Loyalsoldier and runetfreedom sources all catalog categories work except `malware`, `phishing`
  and `cryptominers` (marked "Chocolate4U geo files only" in the catalog): Xray does not start with them.
- The catalog tags were checked against the Chocolate4U files of 14 November 2026; the set of tags in geo files changes over time.
- Subsplit neither contains nor downloads the geo files: v2rayNG keeps them.
