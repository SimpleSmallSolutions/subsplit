# Subsplit + Tasker: commands and events

English | [Русский](subsplit-tasker.ru.md) · [← Documentation](README.md)

## In short

From Tasker you can start a server check and turn the subscription server on and off, and get the result of the check back as an event with the number of servers in each list. Everything described here works since version **0.6.1**: in it the names of the reply variables became longer than three characters, and `key` and `request_id` are accepted in any type.

The exchange goes both ways through broadcast intents:

- **Commands**, Tasker → Subsplit: the **Send Intent** action with one of three Actions.
- **Replies**, Subsplit → Tasker: two events, `STARTED` (the check began) and `DONE` (it ended). They are caught with an **Intent Received** profile.
- **The lists themselves** can be fetched with an HTTP request to the local server on 127.0.0.1 (recipe 5).

## Commands

There are three commands; only RUN gets a reply. `key` is mandatory everywhere: since 0.12.0 a command without the right key is rejected, and with no key set in the app every command is rejected. The other extras are optional.

| Action | What it does | Extras | Reply |
| --- | --- | --- | --- |
| `com.samas.subsplit.action.RUN` | Starts a check of all subscriptions | `key`, `request_id` | `STARTED`, then `DONE` |
| `com.samas.subsplit.action.SERVER_START` | Turns the subscription server on 127.0.0.1 on | `key` | none |
| `com.samas.subsplit.action.SERVER_STOP` | Turns the subscription server off | `key` | none |

- `key` is the key from Settings → Tasker. A command without it or with a wrong key is rejected and logged (`adb logcat -s subsplit`); while the app key is empty every command is rejected as well.
- `request_id` is any value (text or a number). It comes back in `STARTED` and `DONE`, which lets you tell the reply to your own command from scheduled checks.
- SERVER\_START and SERVER\_STOP change the setting for good, like the "Subscription server" switch on the main screen. While the server is off, v2rayNG cannot update the Subsplit subscriptions.

## How to send a command

A command is the **System → Send Intent** action. The important part is to fill in Package, Class and Target: since Android 8 the system does not deliver an intent without an explicit recipient.

| Field | Value |
| --- | --- |
| Action | `com.samas.subsplit.action.RUN` (or `SERVER_START`, `SERVER_STOP`) |
| Cat | None |
| Mime Type, Data | empty |
| Extra | `key:your_key` — required |
| Extra (second) | `request_id:%TIMEMS`, optional, for RUN |
| Package | `com.samas.subsplit` |
| Class | `com.samas.subsplit.TaskerReceiver` |
| Target | Broadcast Receiver |

- An extra is written as `name:value` with a colon. Tasker sends numbers and `true`/`false` not as a string but as a number or a boolean; Subsplit 0.6.1 accepts any type.
- `%TIMEMS` is a built-in Tasker variable with the current time in milliseconds: a handy unique `request_id`.
- The key is set in Settings → Tasker → "Key" and saved with the "Save" button in the bar that appears at the bottom; "Generate key" fills in a random one. A new install already has a key; an upgrade keeps the old one, and while it is empty every command is rejected. 12–16 random characters are enough.
- After installing or updating Subsplit you have to open it at least once: until then Android does not deliver intents to it.

To test, press ▶ in the action editor. The "Checking servers…" notification should appear, and the Subsplit log should show "start reason: Tasker".

## How to get the reply

The reply does not arrive in the same task but as a separate event: create an **Event → System → Intent Received** profile with the Action you need and leave the other fields empty. The task of that profile receives the data in local variables.

The exchange:

```
Tasker ──Send Intent RUN (key, request_id)──▶ Subsplit
Tasker ◀──────── STARTED (reason, request_id) ── Subsplit
            … servers are being checked …
Tasker ◀── DONE (success, error, working, list_*, request_id) ── Subsplit
```

The task with Send Intent does not get the reply itself: a separate Intent Received profile catches it. Recipe 1 shows how to tie the two together through a global variable.

| Event (Action) | When it arrives | Variables |
| --- | --- | --- |
| `com.samas.subsplit.action.STARTED` | The check has really started | `%reason`, `%request_id` |
| `com.samas.subsplit.action.DONE` | The check has ended, successfully or with an error | everything in the table below |

Variables of the DONE event:

| Variable | What it holds | Example |
| --- | --- | --- |
| `%success` | Whether the lists were written | `true` |
| `%error` | Error text, empty on success | `no server answered…` |
| `%working` | How many servers work | `142` |
| `%checked` | How many were checked | `144` |
| `%reason` | Start reason: `manual`, `schedule`, `wifi_lost` or `tasker` | `tasker` |
| `%request_id` | What you passed to RUN; empty for other reasons | `1763200000000` |
| `%lists` | Which lists exist, comma-separated | `ru,world,ge,bridge` |
| `%list_ru`, `%list_world`, `%list_bridge` | Servers in the fixed lists (own servers included) | `38` |
| `%list_ge`, `%list_kz`… | Servers in the country lists from the settings | `3` |
| `%finished` | End time, milliseconds since 1970 | `1763200045123` |

- DONE arrives after **any** check: manual, scheduled, after a Wi-Fi loss and from Tasker. If you need the reply to your own command, filter by `%request_id` or `%reason`.
- If the home country network list could not be loaded, the `bridge` count includes only servers assigned by hand. A separate country's count is sent when the country is configured. Use `%list_ge Is Set` before comparing it.
- `%success` arrives as a boolean and looks like the word `true` or `false` in Tasker: compare with `%success ~ true`.
- The text in `%error` follows the phone language (English or Russian), so do not match on it.

## Recipes

Five ready-made schemes that cover almost everything. Send Intent is filled in as described in "How to send a command" everywhere.

**1. Start a check and wait for your own result**

Task "Subsplit: check":

1. Variable Set: `%SubsplitReq` = `%TIMEMS`
2. Variable Clear: `%SubsplitDone`
3. Send Intent: Action `…RUN`, Extra `request_id:%SubsplitReq`
4. Wait Until: `%SubsplitDone eq %SubsplitReq`, for 10 minutes at most
5. Flash: `Working: %SubsplitWorking of %SubsplitChecked`

Intent Received profile `…DONE` → task:

1. Variable Set: `%SubsplitWorking` = `%working`
2. Variable Set: `%SubsplitChecked` = `%checked`
3. Variable Set: `%SubsplitDone` = `%request_id` (last, because it releases the wait)

Local variables live only in the task of the profile, so the result is passed through global ones (with a capital letter).

**2. A notification when a list is empty or the check failed**

Intent Received profile `…DONE` → task:

1. If `%success ~ false` → Notify: `Subsplit: %error`, Stop
2. If `%list_ge Is Set` AND `%list_ge eq 0` → Notify: `No working servers with an exit in Georgia`
3. If `%list_world < 5` → Notify: `Only %list_world servers left in world`

**3. A check on your own conditions**

The schedule and the Wi-Fi loss trigger are already in Subsplit itself. Tasker is for everything else: any profile (time, geofence, app launch, charging) → a task with a single Send Intent RUN. Example: profile "Time 07:30" + "State → Power → Any" gives a morning check only while charging.

**4. The subscription server on an event**

A profile with SERVER\_START as the entry task and SERVER\_STOP as the exit task. Usually it is better to keep the server on: idle, it does not use the battery, and without it v2rayNG cannot update the Subsplit subscriptions. Turning it off makes sense if you do not want a permanent notification.

**5. Read a list itself**

The address of a list is copied in Subsplit with the "Address" button; it contains the secret key. Save it into the global `%SubsplitUrl`, then:

1. HTTP Request: GET `%SubsplitUrl` (for example `http://127.0.0.1:<port>/<key>/ge.txt`) → the response is in `%http_data`
2. Variable Convert: `%http_data`, Base64 Decode, into `%links`
3. Variable Split: `%links` on the newline → `%links(#)` = the number of servers, `%links(1)` = the first (fastest) one
4. Then anything you like: Set Clipboard, sending to another device and so on.

The server serves a list only while "Subscription server" is on. The lines of a list are sorted: your own servers first, then by latency.

## Without Send Intent: shell and adb

The same commands can be sent as an `am broadcast` line, which is handy for debugging from a computer and for Termux.

```
am broadcast -a com.samas.subsplit.action.RUN -n com.samas.subsplit/.TaskerReceiver --es key YOUR_KEY --es request_id test1
```

- **Tasker:** the Run Shell action, no root needed. It usually works, but some firmwares forbid `am` from an app; then only Send Intent remains.
- **Computer:** the same line through `adb shell`. The reply does not come to the console: look at the log on the Subsplit main screen, and for commands rejected because of the key at `adb logcat -s subsplit`.
- `--es` passes a string; the type does not matter to Subsplit, `--ei request_id 42` works too.
- For SERVER\_START and SERVER\_STOP only the Action after `-a` changes.

Reading a list from Termux: `curl -s http://127.0.0.1:<port>/<key>/world.txt | base64 -d`.

## Good to know

**Queue and timing**

- A check takes from half a minute to several minutes: dead servers wait for the timeout. Allow a generous wait; 10 minutes is enough.
- A RUN that arrives while a check is running is ignored. The DONE of the running check arrives, with its own `%request_id` or an empty one. Recipe 1 then waits until its timeout; repeat the command after that.
- Without a network the check does not start but waits for a connection; STARTED and DONE arrive later.
- The check after a Wi-Fi loss may not happen (Wi-Fi came back, or less than 30 minutes passed since the previous one). Then neither STARTED nor DONE arrives.

**Battery**

- Commands from Tasker are not subject to the "at most once in 30 minutes" limit. Do not hang RUN on frequent events such as the screen turning on: every check means hundreds of connections.
- For reliable background work turn off battery optimization for both Subsplit and Tasker.

**Security**

- The command receiver is open to all apps, otherwise Tasker could not see it. Since 0.12.0 commands without the right key are rejected, so other apps cannot start checks or turn the server off; while the key is empty nothing gets through at all.
- The STARTED and DONE events are also visible to any app. They carry only numbers and the error text: no links, keys or server addresses.
- The address of the local server and the Tasker key are secrets. When you export a Tasker project or publish it to TaskerNet they end up in the file; remove them before sharing.
- After "Change the key" for the server, update `%SubsplitUrl` in Tasker; after changing the Tasker key, update the `key` extra in every Send Intent.

## Troubleshooting

The first place to look is the log on the Subsplit main screen: if it shows "start reason: Tasker", the command got through.

| Symptom | Likely cause | What to do |
| --- | --- | --- |
| Nothing happens on RUN | Package, Class or Target is not filled in | Fill in all three fields |
| Nothing happens on RUN, the fields are fine | The `key` extra is missing or wrong, or the app key is empty | Check `key:…`; `adb logcat -s subsplit` shows the rejection |
| Nothing happens right after an update | Android keeps the app "stopped" | Open Subsplit once |
| The check runs, the DONE profile does not fire | A typo in the Action, or Cat/Scheme/Mime are filled in | Only the Action in Intent Received, the rest empty |
| `%list_ge` is shown instead of a number | There is no such list: the country is not set, or there is no bridge | An `Is Set` condition before the comparison |
| `%var_ok`, `%var_ru` are shown | Subsplit is older than 0.6.1 | Update Subsplit |
| `%success` = false, "no server answered" | No network, or a VPN wraps the check | Exclude Subsplit in v2rayNG: Per-app proxy → Bypass mode |
| DONE arrived with someone else's `%request_id` | A check was already running, your RUN was ignored | Repeat RUN after that DONE |
| HTTP Request answers 404 | Wrong key in the address, or the list does not exist yet | Copy the address again with the "Address" button |
| HTTP Request does not connect | The subscription server is off | Turn it on on the main screen or with SERVER\_START |

## Sources

- [Tasker: Intents](https://tasker.joaoapps.com/userguide/en/intents.html): the format of extras, value types, naming rules for Intent Received variables
- Subsplit 0.6.1 source: `Receivers.kt`, `Work.kt`
