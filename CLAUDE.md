# Instructions for Claude

One author maintains two **independent** products. They share notes and a
backlog, nothing else: no common code, dependencies, data formats or threat
model. Decide which product a task belongs to, then apply only its section.

| | Seed Tools | Subsplit |
|---|---|---|
| Repo | `SimpleSmallSolutions/seed-tools` | `SimpleSmallSolutions/subsplit` |
| What | Offline BIP-39 tool: generate, verify, recover, back up seed phrases | Checks VPN subscriptions through bundled Xray, sorts servers by exit/entry country, serves lists and routed profiles to v2rayNG; Tasker; Linux script |
| Network | **Never.** No `INTERNET` permission | **Core function.** Do not remove it to match Seed Tools |
| Stack | Rust core (`core/`, no I/O) + UniFFI + Android Compose (`android/`) | Pure Kotlin `core/` + Android Compose `app/`; `script/subsplit.py` |
| Requirements | Documentation folder outside the repo (Russian, private) | `README*.md` and `docs/` in the repo |
| UI language | English only in the APK (`localeFilters = ["en"]`) | English and Russian, follows the phone |

## Both products

- Talk to the author in Russian. Code, comments, commits and repo docs in
  English, except Subsplit's public docs, which come in ru/en pairs.
- Ask about anything unclear before writing code.
- Git: Claude may commit, push, build and publish releases. One commit per
  finished task, author
  `samas77 <35962492+samas77@users.noreply.github.com>`.
- Never commit or publish secrets: signing keys, `keystore.properties`,
  `_local/`, tokens, subscription URLs, real seed phrases.
- Backlog for both products: `12-бэклог.md` in the documentation folder, each
  item labelled with its product. Do not commit that folder into a repo.
- A comment explains why, not what. Indentation per `.editorconfig`
  (LF, spaces).
- The author's machine is Windows, PowerShell 5.1: no `&&`, one command at
  a time.

## Seed Tools

Read first: `README.md` of the documentation folder (status, what is next),
then `SECURITY.md`. If the folder is not attached, ask for it before deciding
behaviour or wording. Key documents: `01-требования` (requirements),
`03-концепт` (screens, design), `05-тест-план` (manual tests), `07-аудит`
(findings A-N), `13-ворклог` (work log).

Code, without exceptions:

1. A secret is never a `String`: `ByteArray`/`CharArray` wiped explicitly,
   `Zeroizing` in Rust. A phrase crosses UniFFI as bytes (two per word index,
   big-endian) and lives in `SecretWords`; screens take `SecretWords` and call
   `use { }`.
2. No logging where a secret passes.
3. No `INTERNET` permission. The core has no dependency that pulls in
   networking. New core dependencies only after discussion.
4. No cryptographic function without an official test vector; no home-made
   primitives; no deviation from standards.
5. The core does not know the UI language: it returns codes, flags, numbers;
   words come from `res/values` (en) and `values-ru`. Language-free data
   (addresses, paths, keys) is the exception (A-26, A-56).
6. Russian in code only as data or quotation (transliteration, keyboard
   layout, NFKD passphrases, invalid input, `[а-яёА-ЯЁ]` guard). Do not tidy it.

Interface:

- A secret on screen sits in `SecretContainer`; secrets are typed on
  `SecureKeyboard` only.
- Meaning never rests on colour alone: colour, mark and words.
- A gated wizard step cannot be skipped; the program never fills in its own
  answer when the person checks what they wrote down.
- No network resources (fonts ship as files). All strings via
  `stringResource`.
- In a bottom-pinned panel, anything that changes height goes above the
  controls (A-47).
- Rules expressible as pure functions live outside Compose with tests
  (`qr/`, `recovery/`, `format/`, `qr/AddressUri.kt`).

Check (`cargo test` is mandatory, see A-14):

```
cd core; cargo test; cargo clippy --all-targets; cargo fmt --check
cd android; .\gradlew.bat test assembleDebug
python tools\crosscheck-slip39.py   # needs shamir-mnemonic
```

After a significant change: update the documentation `README.md` and
`05-тест-план.md`, add a `13-ворклог.md` entry, and go through `07-аудит.md`
(numbers never reused; closed stays marked closed; trade-offs stay as
"accepted"; an empty list means no check was done). Only the author marks a
manual scenario as passed. No Russian locale in the APK until screens settle.

## Subsplit

Read first: `README.ru.md`, `docs/README.ru.md`, `docs/backup-security.ru.md`,
`docs/building.ru.md`. Seed Tools rules do not apply here.

- Treat subscription URLs and server links as credentials. When touching the
  network, storage or IPC, check: HTTP without TLS, the local server token
  (bound to `127.0.0.1`), the exported Tasker receiver and its key, response
  limits, background services.
- Settings live in `files/config.json`; Android backup stays disabled.
- `scripts/fetch-xray.sh` verifies Xray's SHA-256 against the release
  `.dgst`; never drop that check.
- User-facing text: `res/values` and `values-ru` for the app,
  `core/src/main/resources/subsplit/messages*.properties` for the core.
- Releases are signed with the same keystore every time, or users cannot
  update in place.
- Check: `./gradlew :core:test`, `./gradlew :app:assembleRelease`
  (or `lint`). Update docs in both languages when behaviour changes.
