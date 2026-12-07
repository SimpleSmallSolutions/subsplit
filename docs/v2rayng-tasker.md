# v2rayNG + Tasker: plugin, links and intents

English | [Русский](v2rayng-tasker.ru.md) · [← Documentation](README.md)

## In short

v2rayNG can take commands but reports nothing back: there are no VPN state events for Tasker. Everything below was checked against the v2rayNG **2.4.0** source (as of 13 November 2026); details may differ in other versions.

The guide was written against the Russian v2rayNG interface. The v2rayNG menu and toast names below are translations, so the exact wording in the English interface may differ.

| Method | What it can do | How reliable |
| --- | --- | --- |
| Tasker plugin | Start the VPN (with the current or a chosen server), stop it | The official way |
| `v2rayng://install-sub` and `install-config` links | Import a subscription, links, base64 or a JSON config | The official way |
| "Share" with text (`ACTION_SEND`) | The same import, the text is passed directly | The official way |
| Internal broadcasts | Toggle the VPN like the widget, stop or **restart** it | Unofficial, may break in any update |

Not possible from outside: updating subscriptions, changing routing rules, choosing a server by name, learning the VPN state. The last section says what to use instead.

## Tasker plugin

v2rayNG supports Tasker plugins in the Locale format. The plugin can do only two things: turn the VPN **on** (with a chosen server) or **off**.

**How to set it up**

1. In a Tasker task: **+ → Plugin → v2rayNG**, tap the pencil (Configuration).
2. A v2rayNG screen opens. The "Start service" switch: on means a start command, off means a stop command.
3. Choose the server below. The first item, **Default**, is the server currently selected in v2rayNG. All servers from all groups follow.
4. Tap the check mark at the top. Tasker shows a caption like "Start: <name>".

**What happens on start**

| Chosen | Behavior |
| --- | --- |
| On + Default | Starts with the currently selected server. If no server is selected: a toast and nothing happens |
| On + a specific server | That server **becomes the selected one** in v2rayNG, then the VPN starts |
| Off (any server) | Stops the VPN. The chosen server does not matter |

**Important: Default instead of a specific server**

The plugin remembers not the name but the server's internal identifier (GUID). Servers from a subscription are recreated with new GUIDs on every update of it. After the Subsplit subscription updates, an action with a specific server silently stops working: the code has neither an error nor a notification, simply nothing happens.

- For servers from subscriptions always choose **Default**. v2rayNG keeps the server selection across a subscription update itself: it moves it to the same server in the new list.
- Choose a specific server only for your own servers added by hand outside subscriptions: their GUID does not change.
- After importing a manual server again, the plugin action has to be configured anew.

**Other details**

- Starting with another server while the VPN is already running only makes that server the selected one; the core keeps working with the old one. To switch: stop → Wait 2 seconds → start with the server you need (or the restart from the broadcast section).
- On the first start Android asks for the VPN permission. It can only be answered on screen, so turn the VPN on by hand once.
- If "Always-on VPN" is enabled for v2rayNG in Android, the system may start the VPN itself, and stopping it from Tasker will conflict with that.
- The plugin returns no reply: Tasker considers the action done immediately. Errors are visible only as a toast. Check the result over the network (the "Where is the exit now" recipe).
- The plugin can also be called through Send Intent, but that needs a Bundle inside an extra, which Tasker cannot do. Use the Plugin action.

## v2rayng:// links

Format: `v2rayng://<host>?url=<content>#<name>`. Two hosts work: `install-sub` and `install-config`.

**The main thing about the host.** In 2.4.0 both hosts are handled by the same code. What gets imported is decided not by the host but by the content of `url`:

| What is in `url` | Result |
| --- | --- |
| `https://…` or `http://127.0.0.1…` / a local IP | A subscription is added with the name from `#…` (without a name: "import sub"), then **all** subscriptions are updated |
| `vless://`, `vmess://`, `trojan://` and similar links (one, or several separated by newlines), base64 of them, a JSON config | The servers are imported into the default group (see the warning) |
| `http://` to an external address | Nothing, an error toast |

**Warning: importing links replaces the default group.** According to the 2.4.0 code, importing servers through a `v2rayng://` link (as well as through "Share" and the QR scanner shortcut) works in "replace" mode, not "add": servers added by hand outside subscriptions are deleted (except the selected one). Importing from the clipboard inside v2rayNG, on the contrary, adds to the current group. Back up your own servers before trying this on a phone. It is safer to keep your own servers in Subsplit (the Own tab) and receive them as a subscription.

**How to build a link**

v2rayNG decodes the `url` value **twice**. With single encoding the `+` character turns into a space, and `%2F` and the like inside the link are decoded too early, so the subscription or server comes out corrupted. Therefore:

- Reliable: URL-encode the content **twice**. In Tasker: Variable Convert → URL Encode, two times.
- Once is enough if the content has no `%`, `+`, `&` or `#`; a plain subscription URL like the Subsplit one usually qualifies.
- Do not encode the name after `#` twice; for non-Latin letters and spaces one URL Encode is right.

Example for a Subsplit list (the key is yours, from the "Address" button):

```
v2rayng://install-sub?url=http%3A%2F%2F127.0.0.1%3A<port>%2F<key>%2Fworld.txt#Subsplit%20world
```

**Sending from Tasker**: the **Send Intent** action:

| Field | Value |
| --- | --- |
| Action | `android.intent.action.VIEW` |
| Data | the `v2rayng://…` link (variables are allowed) |
| Package | `com.v2ray.ang` (the F-Droid build: `com.v2ray.ang.fdroid`) |
| Class | empty |
| Target | Activity |

Simpler: the **Browse URL** action with the same link. From a shell: `am start -a android.intent.action.VIEW -d '<link>'`.

**Things to keep in mind**

- After the import the v2rayNG main screen opens: this does not work unnoticed in the background.
- The result is only a toast: success or "cannot import". Tasker gets no reply.
- A subscription with the same URL is not added a second time, hence the error on the second tap. The existing subscription is not updated either.
- A subscription over plain `http://` is accepted only on 127.0.0.1 and private IPs. That is enough for Subsplit.
- Any app and any web page can open such a link. Do not tap `v2rayng://` links from unknown sources: that is a way to get someone else's subscription or lose your own servers.

## Import through "Share"

If you share text with v2rayNG (or send it with an `ACTION_SEND` intent), the text goes into the same import as a `v2rayng://` link. The rules are the same: a subscription URL adds a subscription, server links **replace** the default group.

In Tasker, **Send Intent**:

| Field | Value |
| --- | --- |
| Action | `android.intent.action.SEND` |
| Mime Type | `text/plain` |
| Extra | `android.intent.extra.TEXT:%links` |
| Package | `com.v2ray.ang` |
| Class | `com.v2ray.ang.ui.UrlSchemeActivity` |
| Target | Activity |

- Before the import the text is URL-decoded once. The `+` character turns into a space, which breaks ordinary base64. Pass the links as plain text (one per line), not base64; or apply URL Encode once.
- Class can be left empty, but with it the app chooser dialog does not appear.
- Like the links, it opens the v2rayNG main screen and returns no reply.

For a bulk import of your own servers it is more convenient to paste them into Subsplit on the Own tab: that way they do not wipe the manual v2rayNG servers and land in the right lists by themselves.

## Unofficial: internal broadcasts

These commands are not documented. v2rayNG uses them itself, for the widget and the notification buttons. They work on 2.4.0, but the author may change them in any update without notice. Check them again after updating v2rayNG.

All of them are sent through **Send Intent** with Target **Broadcast Receiver**.

| Command | Action | Extra | Package / Class |
| --- | --- | --- | --- |
| Toggle (like the widget) | `com.v2ray.ang.action.widget.click` | none | `com.v2ray.ang` / `com.v2ray.ang.receiver.WidgetProvider` |
| Stop | `com.v2ray.ang.action.service` | `key:4` | `com.v2ray.ang` / empty |
| **Restart** | `com.v2ray.ang.action.service` | `key:5` | `com.v2ray.ang` / empty |

**Toggle.** Starts the VPN with the selected server if it is off, and stops it if it is on. Works on any Android version. The drawback: without knowing the current state the result is unpredictable. For an explicit on/off the plugin is better.

**Restart** is the most useful of the three. The service stops and half a second later starts again with the **currently selected server and current settings**. So it applies both a server change made by the plugin and changed routing rules. If the VPN is not running, the command does nothing.

**Limits of the `action.service` commands**

- They are accepted only while the VPN is running: the receiver is created together with it.
- They work only on **Android 13 and newer**. On older versions v2rayNG registers the receiver as closed to other apps.
- `key` has to be a number of type int. Tasker sends `key:5` as an int by itself; do not add quotes or an `L` suffix.
- Class is not given (the receiver is created in code, not in the manifest). It is better to give Package so that other apps do not see the broadcast.

**From a shell or adb**

```
# restart
am broadcast -a com.v2ray.ang.action.service -p com.v2ray.ang --ei key 5
# stop
am broadcast -a com.v2ray.ang.action.service -p com.v2ray.ang --ei key 4
# toggle
am broadcast -a com.v2ray.ang.action.widget.click -n com.v2ray.ang/.receiver.WidgetProvider
```

For completeness: over the same channel v2rayNG tells its own screens about the state (`com.v2ray.ang.action.activity`). These messages are addressed to v2rayNG only, so Intent Received in Tasker does not get them.

## Recipes

**1. VPN off at home, on everywhere else**

Profile: State → Net → **Wifi Connected**, the SSID of your network, **Active: Any**. Without "Any" Tasker stops seeing Wi-Fi as soon as the VPN is on, and the profile will flap.

- Enter: Plugin v2rayNG, off, Default.
- Exit: Plugin v2rayNG, on, Default.

**2. Switch the profile: the "Away" and "Home" tasks**

The Tasker plugin does not wait for v2rayNG to carry out the command. So a "Stop" followed at once by a "Start" race each other: the start arrives while the VPN is still running and is ignored, then the stop takes effect and the VPN is off. It is more reliable to choose the profile with the plugin and let v2rayNG restart itself.

The "Away" task:

1. Variable Clear `%Home`.
2. Plugin v2rayNG, on, profile `ru` (a policy group created by hand: its GUID does not change). If the VPN is off it starts with this profile; if it is on, the profile only becomes the selected one.
3. Wait 1 s.
4. Send Intent: Action `com.v2ray.ang.action.service`, Extra `key:5`, Package `com.v2ray.ang`, Target Broadcast Receiver. This restarts with the profile that is now selected.
5. Check (optional): Wait Until `%V2rayProfile eq ru`, for 10 s at most (recipe 6), or a trace (recipe 5).

For the "Home" task, pick the desired profile from Subsplit routed. To bind it to a Tasker action, import its JSON from the clipboard into a manual group in v2rayNG. That copy has a fixed GUID and fixed contents. A profile from an auto-updated subscription gets a new GUID.

If the restart does not work (Android below 13, or v2rayNG changed the command): plugin "off" → Wait 2 s → plugin "on" with the profile you need. A separate "Start Default" after that is not needed and only adds a race.

**Option for two auto-updated profiles (source checked, device verification pending).** The standard and `-fdroid` APKs from the v2rayNG release can be installed together because they use different package names. Leave the "Home" profile selected in one app and "Away" in the other. Enable subscription auto-update in each app and launch each VPN manually once to grant Android permission. In Tasker, stop the previous VPN and start **Default** through the plugin for the other build. Test both directions after refreshing the subscriptions, with the screen locked. This relies on v2rayNG keeping the intended profile selected on refresh, so check the selection after a refresh that changes the server list.

**3. Different rules on different Wi-Fi networks (for example, without "to LAN" but with the ge rules)**

Routing rules cannot be changed from outside. A working detour is two Custom JSON profiles. Note that such a profile uses the routing from its own JSON and ignores the rules of the app.

1. Make two Custom JSON configs with the same outbound (your server) and the ge rules. One has a "private → direct" rule, the other does not.
2. Add them to v2rayNG by hand: the GUID of such profiles does not change, so the plugin is reliable with them.
3. A Tasker profile with the SSID you need: Enter runs recipe 2 with the "no LAN" profile, Exit runs recipe 2 with the usual one.

The price: the server is baked into the JSON, so this is only for your own permanent servers and does not suit public lists. The rules have to be kept in two places. This recipe has not been tested on a device.

**4. Connect the Subsplit lists and keep them fresh**

1. Once per list: the "To v2rayNG" button in Subsplit, or Browse URL with a `v2rayng://install-sub?…` link.
2. In v2rayNG: Settings → automatic subscription update, and its interval (at least 15 minutes). Also enable auto-update for the subscription itself.
3. Choose an interval shorter than the Subsplit schedule (for example 60 minutes with a check once a day). v2rayNG has no "update the subscription now" command, so it cannot be tied to the Subsplit DONE event.
4. The Subsplit subscription server ("Subscription server") has to be running, otherwise the update ends with an error. Subsplit should be excluded from the VPN in v2rayNG (Per-app proxy → Bypass mode).

**5. Where is the exit now**

Neither the plugin nor the links report the result, so check over the network:

1. Wait 3 s (after a start or restart).
2. HTTP Request: GET `https://www.cloudflare.com/cdn-cgi/trace`, Timeout 10.
3. Variable Search Replace: `%http_data`, Search `loc=(\w+)`, Store Matches In `%loc`.
4. If `%loc1` neq `GE` → Notify: `Exit: %loc1`.

Mind split routing: the request to Cloudflare follows your v2rayNG rules. If the rules send it to direct, you will see your real IP and not the VPN exit. An empty `%http_data` or a request error usually means that the VPN did not come up or the server does not work.

**6. Which profile is running, from the v2rayNG notification**

v2rayNG has no events for other apps, but its notification can be read. Tasker has to be in the "Notification access" list (Android settings → special access).

How the notification appears (from the 2.4.0 source, checked on a phone): first the service shows it with the title "v2rayNG", and only after the core has started does it update the title to the profile name. That is an update of the same notification, so with **New Only** the event arrives only with "v2rayNG" and the profile name is lost.

The recipe:

1. In v2rayNG turn off the speed display in the notification: otherwise it updates every few seconds and runs the task each time.
2. Profile: Event → UI → **Notification**, Owner Application v2rayNG, **New Only off**.
3. Task: Variable Set `%V2rayProfile` = `%evtprm2`, **If** `%evtprm2 neq v2rayNG` (check the number of the parameter holding the title once with Flash `%evtprm()`).
4. In the switching task (recipe 2): before the restart, Variable Clear `%V2rayProfile`; after it, Wait Until `%V2rayProfile eq ru` for 10 s at most.

Limits:

- Other notifications come from v2rayNG too: subscription auto-update, server test. If their titles end up in `%V2rayProfile`, add them to the exclusion condition (for example by matching the beginning of the title with `!~`).
- The Notification Removed event is unreliable for resetting the variable: subscription notifications disappear too, and they can be told apart only if Tasker passes the title (check with Flash `%evtprm()`). For "is the VPN on", recipe 5 is more reliable.
- For a policy group the title holds the group name (`ru`), not the server it picked.
- The notification says that the service is running, not that traffic flows. Recipe 5 checks that.

## Geo data for Subsplit rules

The routing rules and the service catalog are designed for the
[Chocolate4U/Iran-v2ray-rules](https://github.com/Chocolate4U/Iran-v2ray-rules) geo files (`geosite.dat`, `geoip.dat`).
In v2rayNG: Asset files → Geo files source → `Chocolate4U/Iran-v2ray-rules`, then update the files.

- With the Loyalsoldier and runetfreedom sources all catalog categories work except `malware`, `phishing`
  and `cryptominers` (marked "Chocolate4U geo files only" in the catalog): Xray does not start with them.
- The catalog tags were checked against the Chocolate4U files of 14 November 2026; the set of tags in geo files changes over time.
- Subsplit neither contains nor downloads the geo files: v2rayNG keeps them.

## What is missing and what to use instead

| Wanted | In v2rayNG 2.4.0 | Substitute |
| --- | --- | --- |
| Update subscriptions with a command | No | Auto-update with an interval from 15 minutes (recipe 4) |
| Choose a server by name or country | No, only by GUID in the plugin | Own servers: by hand and by GUID; for subscriptions: Default |
| Change routing rules | No | A profile with baked-in rules from Subsplit routed (recipe 2), or sing-box with a `wifi_ssid` condition |
| Learn whether the VPN is on | No events for other apps | The v2rayNG notification (recipe 6), a network check (recipe 5) |
| Import without opening the screen | No | Subsplit subscriptions: add once, auto-update afterwards |
| Start when the phone boots | Yes: auto-connect at device boot | It also updates subscriptions at boot |

**Security**

- Unlike Subsplit, v2rayNG has no key or sender check. Any app on the phone can turn the VPN on or off and add a subscription. On a personal phone with trusted apps the risk is small, but it is worth understanding.
- `v2rayng://` links can come from a web page or a messenger. Importing links replaces the manual servers, so do not open them from untrusted sources.
- The Subsplit subscription address with the key ends up in Tasker tasks. Remove it before exporting or publishing a Tasker project.

**Troubleshooting**

- `adb logcat -s com.v2ray.ang` is the v2rayNG log: it shows whether a command arrived ("StartCore-Manager: Restart service", "Stop service") and why an import failed.
- The import reports that it cannot import: the subscription already exists, http to an external address, or the encoding is broken (see "twice").
- The plugin with "on" does nothing: the GUID of the chosen server changed (reconfigure it or choose Default), or the VPN permission was not granted.
- `key:5` does not restart: the VPN is off, Android is below 13, or the command was changed in a new v2rayNG version.

## Sources

- [v2rayNG source](https://github.com/2dust/v2rayNG) (version 2.4.0): `receiver/TaskerReceiver.kt`, `ui/shortcut/TaskerActivity.kt`, `ui/UrlSchemeActivity.kt`, `handler/AngConfigManager.kt`, `handler/MmkvManager.kt`, `handler/NotificationManager.kt`, `core/CoreServiceManager.kt`, `receiver/WidgetProvider.kt`, `AndroidManifest.xml`
- [Tasker: Intents](https://tasker.joaoapps.com/userguide/en/intents.html): value types of extras
- [Tasker: Wifi Connected](https://tasker.joaoapps.com/userguide/en/help/sh_wifi_connect.html): behavior with a VPN on
- [Tasker: events](https://tasker.joaoapps.com/userguide/en/help/eh_index.html) and [Notification Removed](https://tasker.joaoapps.com/userguide/en/help/eh_notification_removed.html): reading notifications, New Only
