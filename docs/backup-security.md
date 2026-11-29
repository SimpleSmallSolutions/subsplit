# Backup, security and battery

English | [Русский](backup-security.ru.md) · [← Documentation](README.md)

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
  bisection), the screen refreshes the status only while it is visible, the home country network list
  is downloaded at most once in 20 hours, and the check after a Wi-Fi loss runs at most once in
  30 minutes. The subscription server uses no CPU while idle (it waits for a connection).
- The build script verifies the SHA-256 of the downloaded Xray against the `.dgst` file of the release.
