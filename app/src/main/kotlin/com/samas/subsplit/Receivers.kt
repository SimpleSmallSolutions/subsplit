package com.samas.subsplit

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Tasker: "Send Intent", Target = Broadcast Receiver, Package = com.samas.subsplit
 *   com.samas.subsplit.action.RUN           start a check
 *   com.samas.subsplit.action.SERVER_START  turn the subscription server on
 *   com.samas.subsplit.action.SERVER_STOP   turn the subscription server off
 * Optional extras: key:<Tasker key>, request_id:<anything> (echoed back in STARTED/DONE).
 * When a check starts: com.samas.subsplit.action.STARTED (reason, request_id);
 * when it ends: com.samas.subsplit.action.DONE (success, error, working, checked, reason, request_id,
 * list_ru, list_world, list_bridge, list_<country code>…, lists, finished).
 */
/** An extra of any type as a string: Tasker sends "1234" as a number and "true" as a boolean. */
@Suppress("DEPRECATION")
private fun Intent.extraString(name: String): String? = extras?.get(name)?.toString()

class TaskerReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        // The receiver is open to every app; the key (when set) stops strangers from triggering checks
        val key = Store.get(ctx).taskerKey
        if (key.isNotEmpty() && !java.security.MessageDigest.isEqual(
                key.toByteArray(), (intent.extraString("key") ?: "").toByteArray())) {
            android.util.Log.w("subsplit", "Tasker: wrong key, command ${intent.action} rejected")
            return
        }
        when (intent.action) {
            App.ACTION_RUN -> Scheduler.runNow(ctx, "tasker", intent.extraString(Scheduler.REQUEST_ID))
            App.ACTION_SERVER_START -> { Store.update(ctx) { it.copy(keepServer = true) }; WatchService.sync(ctx) }
            App.ACTION_SERVER_STOP -> { Store.update(ctx) { it.copy(keepServer = false) }; WatchService.sync(ctx) }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        Scheduler.apply(ctx, Store.get(ctx))
        WatchService.sync(ctx)
    }
}
