# Other clients: Exclave

English | [Русский](clients.ru.md) · [← Documentation](README.md)

Subsplit is built around v2rayNG, but its lists are ordinary share links, so other clients can read them. This page covers [Exclave](https://github.com/ExclaveNetwork/Exclave) (a SagerNet fork with its own core).

Checked with Exclave 0.17.68 and Subsplit 0.10.1 on an Android 14 emulator against a local Xray 26.11.9 server. Each line below says whether it was run or only read from the Exclave source.

## What works

| What | Result | How it was checked |
| --- | --- | --- |
| Local subscription `http://127.0.0.1:<port>/<token>/<list>.txt` | Works while Exclave is disconnected | Run |
| Links of every type Subsplit writes: VLESS (REALITY + Vision, REALITY + XHTTP, XHTTP with `extra`, gRPC, WebSocket over IPv6, HTTPUpgrade), Trojan, Shadowsocks, Shadowsocks 2022, Hysteria 2, VMess | All 11 test links imported | Run |
| Connecting through VLESS REALITY + Vision and VLESS REALITY + XHTTP | The server accepted both | Run |
| "Links" button, then "Import from clipboard" in Exclave | Same parser as the subscription | Source |
| Start, stop and profile switch from Tasker | Exclave has its own Tasker plugin | Source |

Only the two REALITY profiles were connected. The other nine links were imported but not connected.

## What does not work

- **Updating the subscription while Exclave is connected.** Exclave sends the request through its own tunnel, so `127.0.0.1` is looked up on the remote server and the update fails. Disconnect, update, connect. Exclave's own automatic subscription update fails the same way while the VPN is up. (Run.)
- **Routed lists** (`routed` and lists with rules). Exclave takes only the servers out of each profile and drops the rules: one test profile with three servers became three plain profiles. Use the plain lists and set the rules in Exclave → Route. (Run.)
- **The "To v2rayNG" button.** It opens a `v2rayng://` link. Exclave understands `exclave://subscription?url=…`, but does not register that scheme with Android, so a link like that opens nothing from another app. Add the subscription by hand. (Source.)
- **The `fp` parameter** (TLS fingerprint) is not read from links. Exclave uses its own setting. (Source.)

## Setting it up

1. Exclave → Settings → Per-app VPN: Bypass mode, tick Subsplit. Its checks must go outside the tunnel, the same as with v2rayNG.
2. Subsplit → turn on "Subscription server", press "Address" on the list you need.
3. Exclave → Group → the add button → type Subscription → paste the address into "Subscription link".
4. Disconnect Exclave and press Update on the group.

On update Exclave matches profiles by name, so a selected profile stays selected if its name did not change.

## What Exclave has that v2rayNG does not

Rules in Exclave → Route can depend on the Wi-Fi network name (SSID) and on the network type (Wi-Fi or mobile data), and can be set per app. That covers part of what the [Tasker recipes](v2rayng-tasker.md) do for v2rayNG. (Source, not run.)
