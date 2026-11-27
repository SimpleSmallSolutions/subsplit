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

User-Agent presets include `Happ/4.12.0/Android` and
`INCY/1.0.0/android Dalvik/2.1.0`. Choose a preset, then edit the **User-Agent**
field and save the source when a newer client version is needed. This does not
require updating Subsplit. Each source stores its own value, included in settings
backups. Tapping a preset again inserts its original string; it does not change
the saved settings of other sources.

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

## HWID (0.10.3)

Enable “Send HWID and client headers” in the source editor. The first enable generates
an ID; edit it or generate a new one manually. For NETZ choose
`INCY/1.0.0/android Dalvik/2.1.0`. Requests send `x-hwid`, `X-Device-ID`, Android,
OS version, device model, locale, and the client name/version from User-Agent.
The ID is random, not read from hardware, and remains stable until you replace it.
Changes apply on Save; Cancel retains the previous ID. A new ID may consume another
device slot. All IDs and toggles are included in backups, even for disabled and pasted
sources. Older backups restore with HWID sending off. Gzip responses are decoded
with a limit on decompressed size.
