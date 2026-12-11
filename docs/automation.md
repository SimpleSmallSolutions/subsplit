# Automation

English | [Русский](automation.ru.md) · [← Documentation](README.md)

A check can start on a schedule, after a Wi-Fi loss, or on a command from Tasker. The full Tasker reference is on separate pages: [Subsplit + Tasker](subsplit-tasker.md) and [v2rayNG + Tasker](v2rayng-tasker.md).

- **Schedule:** Settings → "Auto-check": off, 1, 3, 6, 12 or 24 hours (WorkManager, needs a network).
- **Check when Wi-Fi disconnects:** when Wi-Fi is lost, a check is scheduled N minutes later
  (5 by default). If Wi-Fi comes back earlier, it is cancelled. The network is watched by the same
  persistent service that serves the subscriptions: Android does not tell apps about network changes
  through the manifest.
- **Tasker**: the "Send Intent" action: Package `com.samas.subsplit`,
  Class `com.samas.subsplit.TaskerReceiver`, Target: Broadcast Receiver (without Package/Class
  Android 8+ does not deliver the intent), Action:
  - `com.samas.subsplit.action.RUN`: run a check;
  - `com.samas.subsplit.action.SERVER_START` / `SERVER_STOP`: the subscription server.

  Add the extra `key:<key>`: since 0.12.0 a command without the right key is rejected, and with no
  key set in the app every command is rejected too. For RUN you can pass `request_id:<anything>`;
  it comes back in the events.
  When a check starts, `com.samas.subsplit.action.STARTED` is broadcast (`%reason %request_id`);
  when it ends, `com.samas.subsplit.action.DONE` with the variables `%success %error %working %checked
  %reason %request_id %lists %finished` and a counter per list: `%list_ru %list_world %list_bridge
  %list_ge`… Details are in [docs/subsplit-tasker.md](subsplit-tasker.md).
  Controlling v2rayNG itself from Tasker (plugin, `v2rayng://` links, restart) is covered in
  [docs/v2rayng-tasker.md](v2rayng-tasker.md).
