# Troubleshooting

English | [Русский](troubleshooting.ru.md) · [← Documentation](README.md)

Start with the log: Lists tab → "Log". It says what was downloaded, what was skipped and why, and how the check ended.

## The app and the check

| Symptom | Likely cause | What to do |
| --- | --- | --- |
| The app closes right after start | Version 0.10.0, which crashed on every device | Install 0.10.1 or later |
| The settings reset themselves, with a notice about a damaged file | `config.json` could not be read; the app rebuilt it and kept the damaged copy as `config.json.corrupt` | Restore your settings from a backup; the server port and Tasker key are new, so set up v2rayNG and Tasker again |
| A warning that traffic goes through the VPN; latencies look wrong | Subsplit is not excluded from the VPN | v2rayNG → Per-app proxy → Bypass mode → tick Subsplit |
| "no server answered", the lists are left untouched | No network, or the VPN wraps the check | Check the network; exclude Subsplit from the VPN |
| A subscription fails to load or contains only "app not supported" placeholders | The URL is outdated, the provider checks User-Agent, or it requires device registration | Check the URL, choose a compatible User-Agent and enable HWID if required. See [source setup](install.md#if-a-subscription-does-not-load) |
| A pasted or shared link is reported as an "encrypted link" | It is a `…://crypt…` encrypted link; only the issuing app can open it | Ask the provider for a regular https subscription link |
| "the response is in Clash format" | The provider returned a Clash config for this User-Agent | Choose another User-Agent |
| Some servers are skipped | Unsupported on purpose: kcp, shadowsocks with a plugin, hysteria2 with obfs, TLS without certificate verification, VLESS without encryption | Nothing; see [Limitations](lists.md#limitations) |
| The `bridge` list is empty | No servers match, or the home country network list could not be loaded | Check the log and the network list URL in Settings |
| A country list is missing | The country field is empty or equals the home country | Settings → "Country 1/2/3" |
| A check takes very long | Dead servers wait for the timeout | Settings → "Parallel checks" and "Request timeout, s" |
| Checks or the service stop in the background | Battery optimization | Settings → "Turn off optimization" |

## v2rayNG

| Symptom | Likely cause | What to do |
| --- | --- | --- |
| v2rayNG cannot update a Subsplit subscription | "Subscription server" is off | Turn it on on the Lists tab |
| The subscription stopped updating after a change | The key was changed, or the country of the list was changed: the address is different now | Add the subscription again with "To v2rayNG" |
| "To v2rayNG" only copies the address | v2rayNG was not found on the phone | Add the copied address in v2rayNG by hand |
| `balancer balancer-main not found` | Custom profiles were put into a v2rayNG policy group | Start the desired Custom profile directly. For a policy group, select an ordinary subscription with server links |
| A profile with rules does not start | The rules use `malware`, `phishing` or `cryptominers`, and the geo files are not Chocolate4U | Switch the geo files source, see [Geo data](routing.md#geo-data) |
| Tasker no longer selects a Custom profile after a subscription update | v2rayNG recreated the profile and the Tasker action still points to its old GUID | The v2rayNG plugin cannot select an auto-updated Custom profile by name |
| A warning on the Rules tab that a tag has no own servers | The group named in the rule has no own servers | Add own servers to that group on the Own tab, or change the tag |
| Per-app rules do nothing | They work only in Xray tun mode | Switch the mode in v2rayNG |

## Tasker

Commands that do not get through, events that do not fire and variables that stay empty are covered in [Subsplit + Tasker: Troubleshooting](subsplit-tasker.md#troubleshooting). Controlling v2rayNG itself is covered in [v2rayNG + Tasker](v2rayng-tasker.md).

## The server script

See "Diagnostics" and "Behavior on failures" in the [script README](../script/README.md).
