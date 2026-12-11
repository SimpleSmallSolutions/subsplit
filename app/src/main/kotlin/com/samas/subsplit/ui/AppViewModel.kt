package com.samas.subsplit.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkQuery
import com.samas.subsplit.AppConfig
import com.samas.subsplit.R
import com.samas.subsplit.Net
import com.samas.subsplit.Scheduler
import com.samas.subsplit.Store
import com.samas.subsplit.WatchService
import com.samas.subsplit.core.Backup
import com.samas.subsplit.core.Engine
import com.samas.subsplit.core.RunResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()

    val config: StateFlow<AppConfig> = Store.flow(app)

    /** True when a corrupted config was rebuilt; the Lists screen shows a banner until dismissed. */
    private val _configReset = kotlinx.coroutines.flow.MutableStateFlow(false)
    val configReset: StateFlow<Boolean> = _configReset

    val serverState: StateFlow<com.samas.subsplit.ServerState> = WatchService.state

    /**
     * Unsaved Settings fields, kept here so that switching tabs does not drop them. Paired with the saved
     * values they were started from: if those change underneath (a restore, another screen), the draft
     * is stale and the screen falls back to the saved values.
     */
    internal val settingsDraft = androidx.compose.runtime.mutableStateOf<Pair<Draft, Draft>?>(null)

    fun retryServer() = WatchService.sync(ctx)

    data class Snapshot(val status: RunResult? = null, val log: String = "", val vpn: Boolean = false)

    val running: StateFlow<Boolean> = WorkManager.getInstance(app)
        .getWorkInfosFlow(WorkQuery.fromUniqueWorkNames(Scheduler.WORK_RUN, Scheduler.WORK_PERIODIC, Scheduler.WORK_WIFI))
        .map { l -> l.any { it.state == WorkInfo.State.RUNNING } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(3000), false)

    val wifiPending: StateFlow<Boolean> = WorkManager.getInstance(app).getWorkInfosForUniqueWorkFlow(Scheduler.WORK_WIFI)
        .map { l -> l.any { it.state == WorkInfo.State.ENQUEUED } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(3000), false)

    /**
     * Status, log and the VPN flag. Polling runs only while the screen is visible (WhileSubscribed +
     * collectAsStateWithLifecycle): once a second during a check, otherwise every 5 seconds.
     */
    val snapshot: StateFlow<Snapshot> = flow {
        var statusMtime = -1L; var logMtime = -1L
        var st: RunResult? = null; var lg = ""
        while (true) {
            val vpn = withContext(Dispatchers.IO) {
                val sf = File(Store.workDir(ctx), "status.json")
                if (sf.lastModified() != statusMtime) { statusMtime = sf.lastModified(); st = Engine.readStatus(Store.workDir(ctx)) }
                val lf = Store.logFile(ctx)
                if (lf.lastModified() != logMtime) { logMtime = lf.lastModified(); lg = if (lf.exists()) lf.readText().takeLast(30_000) else "" }
                Net.isVpn(ctx)
            }
            emit(Snapshot(st, lg, vpn))
            delay(if (running.value) 1000 else 5000)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(3000), Snapshot())

    fun runNow() = Scheduler.runNow(ctx, "manual")
    fun cancelRun() = Scheduler.cancelRun(ctx)

    /** A new secret for the subscription address (the old addresses in v2rayNG stop working). */
    fun rotateToken() = update { it.copy(serverToken = com.samas.subsplit.newToken()) }

    fun exportBackup(uri: android.net.Uri, password: String?): Result<Unit> = runCatching {
        val text = Backup.pack(Store.toJson(Store.get(ctx)), password)
        ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
    }

    fun readBackupFile(uri: android.net.Uri): Result<String> = runCatching {
        ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().also { b -> require(b.size < 5_000_000) { ctx.getString(R.string.err_file_too_big) } } }
            .toString(Charsets.UTF_8)
    }

    /** Restore: replaces all settings; the server key comes from the backup when it has one. */
    /** Reads a backup without applying it, so the screen can say what it is about to replace. */
    fun previewBackup(text: String, password: String?): Result<AppConfig> = runCatching {
        Store.fromJson(Backup.unpack(text, password))
    }

    fun applyBackup(restored: AppConfig): Result<AppConfig> = runCatching {
        update { cur -> if (restored.serverToken.length >= 16) restored else restored.copy(serverToken = cur.serverToken) }
        Scheduler.apply(ctx, Store.get(ctx))
        WatchService.sync(ctx)
        Store.get(ctx)
    }

    /** Outcome of the last routed.txt build: profile count and warnings. */
    data class RoutedInfo(val count: Int, val warnings: List<String>, val error: String? = null)

    private val _routed = kotlinx.coroutines.flow.MutableStateFlow<RoutedInfo?>(null)
    val routed: StateFlow<RoutedInfo?> = _routed

    private val _listRouted = kotlinx.coroutines.flow.MutableStateFlow<Map<String, RoutedInfo>>(emptyMap())
    /** Outcome of building <list>-r.txt, by list key. */
    val listRouted: StateFlow<Map<String, RoutedInfo>> = _listRouted
    private val routedBuildMutex = Mutex()

    /** Rebuilds routed.txt from the current settings (without checking the servers). */
    fun rebuildRouted() {
        viewModelScope.launch(Dispatchers.IO) {
            routedBuildMutex.withLock {
                val c = Store.get(ctx)
                val log = ArrayList<String>()
                val eng = Engine("", Store.workDir(ctx), { log += it })
                val r = runCatching { eng.writeRouted(c.statics, c.engine) }
                _listRouted.value = runCatching { eng.writeListRouted(c.statics, c.engine) }.getOrDefault(emptyMap())
                    .mapValues { (_, v) -> RoutedInfo(v?.count ?: 0, v?.warnings ?: emptyList(), if (v == null) ctx.getString(R.string.list_empty_run) else null) }
                _routed.value = r.fold({ res -> RoutedInfo(res?.count ?: 0, res?.warnings ?: emptyList(),
                    if (res == null) log.lastOrNull()?.removePrefix("routed: ") else null) },
                    { RoutedInfo(0, emptyList(), it.message) })
            }
        }
    }

    // after an app update routed.txt may be left over from the old version, so it is rebuilt on start
    init {
        // Store.flow above already ran load(), so a config rebuilt there as corrupted is announced here
        if (Store.takeResetNotice()) _configReset.value = true
        rebuildRouted()
    }

    fun dismissConfigReset() { _configReset.value = false }

    /** Contents of routed.txt (a JSON array of Custom profiles) or null. */
    fun routedJson(): String? = File(File(Store.workDir(ctx), "out"), com.samas.subsplit.core.Group.ROUTED.file)
        .takeIf { it.exists() }?.readText()

    fun update(f: (AppConfig) -> AppConfig) {
        val old = Store.get(ctx)
        val n = Store.update(ctx, f)
        if (old.statics != n.statics || old.engine.ruleSets != n.engine.ruleSets ||
            old.engine.routedRuleSetId != n.engine.routedRuleSetId ||
            old.engine.routedCombinedProfile != n.engine.routedCombinedProfile ||
            old.engine.listRuleSets != n.engine.listRuleSets || old.engine.subsetCountries != n.engine.subsetCountries ||
            old.engine.routedTemplate != n.engine.routedTemplate) rebuildRouted()
        if (old.scheduleHours != n.scheduleHours) Scheduler.apply(ctx, n)
        if (old.keepServer != n.keepServer || old.serverPort != n.serverPort ||
            old.wifiLossCheck != n.wifiLossCheck || old.wifiLossDelayMin != n.wifiLossDelayMin ||
            old.serverToken != n.serverToken) WatchService.sync(ctx)
        if (!n.wifiLossCheck) Scheduler.cancelWifiLost(ctx)
    }
}
