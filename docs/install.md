# Installation and first run

English | [Русский](install.ru.md) · [← Documentation](README.md)

Install the APK, exclude Subsplit from the VPN in v2rayNG, add a subscription and run the first check.

## Installation

1. Install `Subsplit-<version>.apk` (Android 8.0+, arm64; there is an x86_64 build for the emulator).
2. On the first start allow notifications: without them Android does not show the background service.
3. **v2rayNG → Settings → Per-app proxy:** Bypass mode, tick Subsplit.
   Otherwise the check goes through the VPN that is already on, and the latencies are skewed.
   If the exclusion is not set up, the app warns about it on the main screen.
4. Settings → "Turn off optimization": the service, the schedule and Tasker work more reliably that way.

## How to use it

1. **Sources** → "+": name, URL, User-Agent. Add all the sources you want to check.
   Instead of a URL you can paste the subscription content itself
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

## If a subscription does not load

Open the check log on the **Lists** tab. If the source returns an HTTP error, an empty response,
or placeholders such as “App not supported”, check that the URL is current and works in a client
your provider supports. If the log shows that server profiles were downloaded but failed to respond,
the issue is with connecting to those servers.

1. In Subsplit, go to **Sources → the affected subscription → User-Agent**. Choose a preset or enter
   the exact User-Agent of a supported client. You can edit the string and the version manually.
   Save the source and run another check.
2. If the provider binds the subscription to a device, or a compatible User-Agent still gives you
   placeholders, turn on **Send HWID and client headers**. Use your existing device ID if you have
   one, or use the ID Subsplit generates. Save and check again with the same User-Agent.
3. If the issue persists, ask the provider which clients and device registration methods it supports.
   If the subscription works in another client and that client exports server profiles, paste the
   contents into Subsplit for checks. Pasted sources do not refresh by URL.

Subsplit sends the same ID in `x-hwid` and `X-Device-ID`, along with Android details and the client
name and version from User-Agent. The ID is stored per source. Replace it only when necessary,
because a new ID may use another device slot. The User-Agent, ID, and toggle are included in plain
and encrypted backups. Your VPN client can read local `127.0.0.1` lists without the provider's HWID.
Subsplit uses the configured headers when it requests the original subscription.
