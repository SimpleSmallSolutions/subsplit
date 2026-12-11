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

You need JDK 17 (as in CI) and the Android SDK (platform 36, build-tools 35.0.0).
A wrong JDK shows up as a cryptic `java.lang.IllegalArgumentException: <version>` from
`org.jetbrains.kotlin.com.intellij.util.lang.JavaVersion.parse`: Gradle then runs on a JDK the
Kotlin plugin cannot read (for example 25). Point `JAVA_HOME` (or `-Dorg.gradle.java.home=…`)
at JDK 17 and retry.

```bash
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
scripts/fetch-xray.sh              # downloads the pinned Xray for arm64-v8a and x86_64 into app/src/main/jniLibs
./gradlew :core:test               # core tests
./gradlew :app:assembleRelease     # signed from keystore.properties, see below
```

Signing: `keystore.properties` and `subsplit-release.jks` sit next to the project (they do not get
into git, see `.gitignore`). Build updates with **the same key**, otherwise Android refuses to
update the app in place and it has to be removed together with its settings. Keep the key in a safe place.

End-to-end test of the core on a rig with local VLESS servers and mock geo services:
`XRAY_BIN=/path/to/xray E2E_BASE=http://127.0.0.9:8000 ./gradlew :core:test`
or simply `XRAY_BIN=/path/to/xray core/src/test/e2e/run.sh` (it brings the rig up itself).

Xray version: `scripts/fetch-xray.sh` downloads the version pinned in the script and checks each
archive against the SHA-256 recorded there, not only against the `.dgst` file of the same release
(that file would be replaced together with the archive). To move to a new Xray, run
`scripts/fetch-xray.sh v<version>`, test the build, then copy the printed hashes and the version
into the script.

GitHub Actions uses `.github/workflows/build.yml`. Every push to `main` and every pull request
runs the tests, a debug build and lint, and uploads the debug APK. Actions are pinned to commit
hashes.

The separate `release` job builds a signed APK for tags matching `v*` when all four signing
secrets are configured. Its settings are under **Settings → Environments → release**.

- **Environment secrets** holds `KEYSTORE_B64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and
  `KEY_PASSWORD`. Store these four secrets only in the `release` environment.
- Under **Deployment branches and tags**, choose **Selected branches and tags** and add a **Tag**
  rule for `v*`. Keep the list of branch rules empty.
- Leave **Required reviewers** disabled. The job runs without manual approval.

Renaming the GitHub owner does not require a new signing key. Existing certificate
owner fields may retain the old name: changing the certificate breaks update
compatibility. For a local key under `_local/`, set `storeFile=_local/subsplit-SimpleSmallSolutions-release.jks`
in the root `keystore.properties`; keep passwords and the key out of Git.

Version 0.10.2 switches to a new key with `CN=Subsplit, O=SimpleSmallSolutions`.
Before installing over an old signature, export settings, uninstall the old app,
install the new APK and restore the backup. The local key is
`_local/subsplit-SimpleSmallSolutions-release.jks`. GitHub Actions requires
updating `KEYSTORE_B64` and related secrets to use the same signing identity.
The old key is retained for previous releases.
