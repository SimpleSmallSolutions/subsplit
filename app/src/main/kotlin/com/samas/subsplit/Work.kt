package com.samas.subsplit

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.samas.subsplit.core.Engine
import com.samas.subsplit.core.Group
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

object Scheduler {
    const val WORK_RUN = "subsplit-run"
    const val WORK_PERIODIC = "subsplit-periodic"
    const val WORK_WIFI = "subsplit-wifi-lost"
    const val REASON = "reason"
    const val REQUEST_ID = "request_id"

    private val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** If a check is already running, the new command is not queued (the DONE of the current one will arrive). */
    fun runNow(ctx: Context, reason: String, requestId: String? = null) {
        val req = OneTimeWorkRequestBuilder<RunWorker>()
            .setInputData(workDataOf(REASON to reason, REQUEST_ID to (requestId ?: "")))
            .setConstraints(net)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(WORK_RUN, ExistingWorkPolicy.KEEP, req)
    }

    /** Periodic auto-check driven by the scheduleHours setting (0 means off). */
    fun apply(ctx: Context, cfg: AppConfig) {
        val wm = WorkManager.getInstance(ctx)
        if (cfg.scheduleHours <= 0) { wm.cancelUniqueWork(WORK_PERIODIC); return }
        val req = PeriodicWorkRequestBuilder<RunWorker>(cfg.scheduleHours.toLong(), TimeUnit.HOURS)
            .setInputData(workDataOf(REASON to "schedule"))
            .setConstraints(net)
            .setInitialDelay(cfg.scheduleHours.toLong(), TimeUnit.HOURS)
            .addTag("h${cfg.scheduleHours}")
            .build()
        // UPDATE keeps the phase but changes the interval when it has changed
        wm.enqueueUniquePeriodicWork(WORK_PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    /** Wi-Fi lost: a check in [delayMin] minutes; calling again moves the deadline. */
    fun scheduleWifiLost(ctx: Context, delayMin: Int) {
        val req = OneTimeWorkRequestBuilder<RunWorker>()
            .setInputData(workDataOf(REASON to "wifi_lost"))
            .setConstraints(net)
            .setInitialDelay(delayMin.toLong().coerceAtLeast(0), TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(WORK_WIFI, ExistingWorkPolicy.REPLACE, req)
    }

    /** Stops the running check (and the one delayed by Wi-Fi); the schedule is restored. */
    fun cancelRun(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        wm.cancelUniqueWork(WORK_RUN); wm.cancelUniqueWork(WORK_WIFI); wm.cancelUniqueWork(WORK_PERIODIC)
        apply(ctx, Store.get(ctx))
    }

    fun cancelWifiLost(ctx: Context) = WorkManager.getInstance(ctx).cancelUniqueWork(WORK_WIFI)
}

class RunWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val n = App.notification(applicationContext, App.CH_RUN, "Subsplit", applicationContext.getString(R.string.run_checking), true)
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(NOTIF_RUN, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(NOTIF_RUN, n)
    }

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val reason = inputData.getString(Scheduler.REASON) ?: "?"
        if (reason == "wifi_lost") {
            if (Net.isWifi(ctx)) return Result.success()                          // Wi-Fi is back
            // flickering Wi-Fi on the road must not run the check over and over
            val dir = Store.workDir(ctx)
            // read the tiny finish-time marker; status.json (which holds every checked server) is
            // only a fallback for an install that has not finished a run since the marker appeared
            val marker = File(dir, "last-finish")
            val last = if (marker.exists()) marker.readText().trim().toLongOrNull() ?: 0
                       else Engine.readStatus(dir)?.finishedAt ?: 0
            if (System.currentTimeMillis() - last < WIFI_COOLDOWN_MS) return Result.success()
        }
        try { setForeground(getForegroundInfo()) } catch (_: Exception) { /* in the background without an FGS it still works */ }
        val requestId = inputData.getString(Scheduler.REQUEST_ID).orEmpty()

        return mutex.withLock {
            // For Tasker: the check has really started
            ctx.sendBroadcast(Intent(App.ACTION_STARTED).putExtra("reason", reason).putExtra(Scheduler.REQUEST_ID, requestId))
            val cfg = Store.get(ctx)
            val logF = Store.logFile(ctx)
            val ts = SimpleDateFormat("HH:mm:ss", Locale.ROOT)
            // truncate under the same lock log() uses, so a leftover writer cannot interleave
            synchronized(logF) { logF.writeText("") }
            fun log(s: String) = synchronized(logF) { logF.appendText("${ts.format(Date())} $s\n") }
            log(ctx.getString(R.string.log_reason, reasonTitle(ctx, reason)))
            if (Net.isVpn(ctx)) log(ctx.getString(R.string.log_vpn_warning))

            val xray = File(ctx.applicationInfo.nativeLibraryDir, "libxray.so")
            if (!xray.exists()) { log(ctx.getString(R.string.log_no_xray, xray.path)); return@withLock finish(ctx, null, ctx.getString(R.string.err_no_xray), reason, requestId) }

            try {
                val res = runInterruptible(Dispatchers.IO) {
                    Engine(xray.path, Store.workDir(ctx), ::log, deviceInfo = mapOf(
                        "x-ver-os" to android.os.Build.VERSION.RELEASE,
                        "x-device-model" to android.os.Build.MODEL,
                    )) { isStopped }.run(cfg.sources, cfg.statics, cfg.engine)
                }
                finish(ctx, res, res.error, reason, requestId)
            } catch (e: kotlinx.coroutines.CancellationException) {
                log(ctx.getString(R.string.log_stopped)); throw e
            } catch (e: Engine.Cancelled) {
                log(ctx.getString(R.string.log_stopped)); finish(ctx, null, ctx.getString(R.string.log_stopped), reason, requestId)
            } catch (e: Engine.TimedOut) {
                log(ctx.getString(R.string.log_error_fatal, e.message)); finish(ctx, null, e.message, reason, requestId)
            } catch (e: Exception) {
                log(ctx.getString(R.string.log_error, e.javaClass.simpleName, e.message))
                finish(ctx, null, e.message ?: e.javaClass.simpleName, reason, requestId)
            }
        }
    }

    private fun finish(ctx: Context, res: com.samas.subsplit.core.RunResult?, error: String?,
                       reason: String, requestId: String): Result {
        val counts = res?.groups?.mapKeys { it.key }?.mapValues { it.value.size } ?: emptyMap()
        val text = if (res != null && error == null)
            ctx.getString(R.string.result_ok, res.working, res.checked, counts.entries.joinToString(", ") { "${it.key.key} ${it.value}" })
        else ctx.getString(R.string.result_error, error)
        ctx.getSystemService(NotificationManager::class.java)
            .notify(NOTIF_RESULT, App.notification(ctx, App.CH_RESULT, "Subsplit", text, false))
        // For Tasker: an Intent Received event, action com.samas.subsplit.action.DONE.
        // Extra names are at least 3 characters long: Tasker maps short names to variables badly.
        ctx.sendBroadcast(Intent(App.ACTION_DONE).apply {
            putExtra("success", error == null)
            putExtra("error", error ?: "")
            putExtra("working", res?.working ?: 0)
            putExtra("checked", res?.checked ?: 0)
            putExtra("reason", reason)                                            // manual / schedule / wifi_lost / tasker
            putExtra(Scheduler.REQUEST_ID, requestId)                              // echo of the RUN command
            counts.forEach { (g, n) -> putExtra("list_${g.key.replace('-', '_')}", n) }
            putExtra("lists", counts.keys.joinToString(",") { it.key })
            putExtra("finished", res?.finishedAt ?: System.currentTimeMillis())
        })
        return Result.success()
    }

    private fun reasonTitle(ctx: Context, r: String) = when (r) {
        "manual" -> ctx.getString(R.string.reason_manual); "schedule" -> ctx.getString(R.string.reason_schedule)
        "wifi_lost" -> ctx.getString(R.string.reason_wifi)
        "tasker" -> "Tasker"; else -> r
    }

    companion object {
        const val NOTIF_RUN = 10
        const val NOTIF_RESULT = 11
        const val WIFI_COOLDOWN_MS = 30L * 60 * 1000
        private val mutex = Mutex()
    }
}
