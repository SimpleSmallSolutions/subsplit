# Architecture and building from source

English | [Русский](building.ru.md) · [← Documentation](README.md)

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
