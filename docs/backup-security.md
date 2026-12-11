# Backup, security and battery

English | [Русский](backup-security.ru.md) · [← Documentation](README.md)

## Settings backup

Settings → "Settings backup": "Save…" writes a file with all subscriptions, own servers
and settings (to an SD card, the cloud, anywhere the system file picker reaches);
"Restore…" shows how many subscriptions and own servers the file holds and, after confirmation,
replaces the current settings with it. A backup that carries its own server key also warns at
confirmation: restoring it changes the subscription address, so the addresses must be added to
v2rayNG again. With a password the file is encrypted with AES-256-GCM (the key
is derived from the password with PBKDF2-HMAC-SHA256, 210,000 iterations); the password is typed twice.
Without one it is plain JSON. A file whose iteration count lies outside 100,000–5,000,000 is refused.
The Android system backup and device-to-device transfer are disabled for Subsplit: the data holds server keys.

## Security and battery use

- **The local server** serves the lists only at an address with a secret key (128 bits): loopback on
  Android is reachable by any app, and without the key any of them could take the server keys.
  The key is changed in the settings ("Change the key"); after that add the subscriptions to v2rayNG again.
- **Server port:** a new install picks a random port between 20000 and 59999 rather than one shared by
  every install. If the port is taken anyway (another app bound it first), the Lists tab shows the server
  as not running with the reason and a "Retry" button, and a notification says so: v2rayNG would
  otherwise keep sending the subscription address, key included, to whatever holds the port.
- **"To v2rayNG"** sends the address to the v2rayNG app (`com.v2ray.ang`) only, not to any app that
  claims the `v2rayng://` scheme. Without v2rayNG the address is copied instead.
- **During a check** Xray opens local HTTP proxies; only requests to the geo services are let
  through them and everything else is blocked, so other apps cannot use them.
- **Tasker:** since 0.12.0 a command without the right `key:<key>` extra is rejected, and while the
  app key is empty every command is rejected as well (fail closed). A new install gets a random key;
  an upgrade keeps the old one, and while that key is empty the Lists tab warns and offers to create
  one ("Generate key" fills one in). The `STARTED` and `DONE` broadcasts carry no keys, but any app
  can see that a check ran and its counts.
- **Clipboard:** copied links and addresses are marked as sensitive (Android 13+ does not show them
  in the pop-up preview or in keyboards).
- Subscriptions over `http://` (without TLS) are highlighted with a warning; responses larger than 20 MB are dropped.
- **Battery:** all configs are tested with a single Xray run (on an error the culprit is found by
  bisection), the screen refreshes the status only while it is visible, the home country network list
  is downloaded at most once in 20 hours, and the check after a Wi-Fi loss runs at most once in
  30 minutes. The subscription server uses no CPU while idle (it waits for a connection).
- The build script downloads the Xray version pinned in it and checks the SHA-256 recorded there, not
  only the `.dgst` file of the same release.
