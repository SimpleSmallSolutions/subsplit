package com.samas.subsplit

import android.content.Context
import com.samas.subsplit.core.EngineConfig
import com.samas.subsplit.core.Group
import com.samas.subsplit.core.Rules
import com.samas.subsplit.core.Source
import com.samas.subsplit.core.StaticEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class AppConfig(
    val engine: EngineConfig = EngineConfig(),
    val sources: List<Source> = emptyList(),
    val statics: List<StaticEntry> = emptyList(),
    val serverPort: Int = 18080,
    val keepServer: Boolean = true,
    val scheduleHours: Int = 24,          // 0 means the auto-check is off
    val wifiLossCheck: Boolean = false,
    val wifiLossDelayMin: Int = 5,
    /** The secret in the local server path: without it other apps cannot read the subscriptions. */
    val serverToken: String = "",
    /** When set, Tasker has to send the extra key:<value>. */
    val taskerKey: String = "",
) {
    val serverBase: String get() = "http://127.0.0.1:$serverPort/$serverToken/"
}

fun newToken(): String = java.security.SecureRandom().let { r -> ByteArray(16).also(r::nextBytes) }
    .joinToString("") { "%02x".format(it) }

/**
 * Port for a new install. A fixed port shared by every install is a port another app can bind first:
 * v2rayNG would then hand it the subscription URL together with the token.
 */
fun newServerPort(): Int = 20000 + java.security.SecureRandom().nextInt(40000)

/** App settings in filesDir/config.json plus a StateFlow for the UI. */
object Store {
    private val lock = Any()
    private var flow: MutableStateFlow<AppConfig>? = null

    private fun file(ctx: Context) = File(ctx.filesDir, "config.json")
    fun workDir(ctx: Context) = File(ctx.filesDir, "engine")
    fun logFile(ctx: Context) = File(ctx.filesDir, "last.log")

    fun flow(ctx: Context): StateFlow<AppConfig> = synchronized(lock) {
        flow ?: MutableStateFlow(load(ctx.applicationContext)).also { flow = it }
    }

    fun get(ctx: Context): AppConfig = flow(ctx).value

    fun update(ctx: Context, f: (AppConfig) -> AppConfig): AppConfig = synchronized(lock) {
        val st = flow(ctx) as MutableStateFlow
        val n = f(st.value)
        save(ctx.applicationContext, n)
        st.value = n
        n
    }

    // --------------------------------------------------------------- JSON

    /** Set when load() had to rebuild a corrupted config; the UI takes it once via takeResetNotice(). */
    var resetNotice = false
        private set

    /** Read the reset notice and clear it, so the banner shows once per rebuild. */
    fun takeResetNotice(): Boolean = synchronized(lock) { val v = resetNotice; resetNotice = false; v }

    private fun load(ctx: Context): AppConfig {
        val f = file(ctx)
        // A new install gets its own port and a Tasker key, so the exported receiver is not open to every
        // app by default. Existing settings keep theirs: changing them would silently break the user's
        // v2rayNG subscriptions and Tasker tasks.
        val c = if (!f.exists()) AppConfig(serverPort = newServerPort(), taskerKey = newToken())
            else try { fromJson(JSONObject(f.readText())) }
            catch (e: Exception) {
                // A corrupted file must not fall back to the fixed default port (18080) and an empty
                // Tasker key: keep it aside for inspection and rebuild like a new install
                f.renameTo(File(f.path + ".corrupt"))
                resetNotice = true
                android.util.Log.w("subsplit", "config.json is corrupted, rebuilt with a new port and key", e)
                AppConfig(serverPort = newServerPort(), taskerKey = newToken())
            }
        if (c.serverToken.length >= 16) return c
        return c.copy(serverToken = newToken()).also { save(ctx, it) }
    }

    private fun save(ctx: Context, c: AppConfig) {
        val f = file(ctx)
        val tmp = File(f.path + ".tmp")
        tmp.writeText(toJson(c).toString(1))
        // renameTo can fail (full disk, odd permissions); a silent failure would keep the old config
        // while the UI shows the new one, so fall back to a direct write and log it
        if (!tmp.renameTo(f)) {
            android.util.Log.w("subsplit", "could not rename ${tmp.path} to ${f.path}, writing directly")
            tmp.copyTo(f, overwrite = true)
            tmp.delete()
        }
    }

    private fun strList(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).map { a.getString(it) }
    private fun jarr(l: Iterable<Any>) = JSONArray().apply { l.forEach { put(it) } }

    fun toJson(c: AppConfig): JSONObject {
        val e = c.engine
        return JSONObject()
            .put("engine", JSONObject().put("nameTemplate", e.nameTemplate).put("homeCountry", e.homeCountry)
                .put("subsetCountries", jarr(e.subsetCountries)).put("keepPreviousIfEmpty", e.keepPreviousIfEmpty)
                .put("basePort", e.basePort).put("workers", e.workers).put("workersV2", true).put("probeTimeoutSec", e.probeTimeoutSec)
                .put("fetchTimeoutSec", e.fetchTimeoutSec).put("geoUrls", jarr(e.geoUrls)).put("exitUrls", jarr(e.exitUrls))
                .put("entryCidrUrl", e.entryCidrUrl).put("excludeProtocols", jarr(e.excludeProtocols))
                .put("ruleSets", jarr(e.ruleSets.map(Rules::setToJson))).put("routedRuleSetId", e.routedRuleSetId)
                .put("routedCombinedProfile", e.routedCombinedProfile)
                .put("listRuleSets", JSONObject(e.listRuleSets))
                .put("routedTemplate", e.routedTemplate))
            .put("sources", jarr(c.sources.map {
                JSONObject().put("name", it.name).put("url", it.url).put("userAgent", it.userAgent).put("enabled", it.enabled)
                    .put("sendHwid", it.sendHwid).put("hwid", it.hwid)
                    .apply { it.content?.let { c -> put("content", c) } }
            }))
            .put("statics", jarr(c.statics.map {
                JSONObject().put("link", it.link).put("groups", jarr(it.groups.map { g -> g.key })).put("enabled", it.enabled)
            }))
            .put("serverPort", c.serverPort).put("keepServer", c.keepServer).put("scheduleHours", c.scheduleHours)
            .put("wifiLossCheck", c.wifiLossCheck).put("wifiLossDelayMin", c.wifiLossDelayMin)
            .put("serverToken", c.serverToken).put("taskerKey", c.taskerKey)
    }

    fun fromJson(j: JSONObject): AppConfig {
        val d = AppConfig()
        val de = d.engine
        val e = j.optJSONObject("engine") ?: JSONObject()
        val sources = j.optJSONArray("sources")?.let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }.map {
                Source(it.optString("name"), it.optString("url"), it.optString("userAgent").ifEmpty { com.samas.subsplit.core.DEFAULT_UA },
                    it.optBoolean("enabled", true), if (it.has("content")) it.optString("content") else null,
                    it.optBoolean("sendHwid", false), it.optString("hwid", ""))
            }
        } ?: emptyList()
        val statics = j.optJSONArray("statics")?.let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }.map {
                StaticEntry(it.optString("link"), strList(it.optJSONArray("groups")).mapNotNull(Group::byKey).toSet(),
                    it.optBoolean("enabled", true))
            }
        } ?: emptyList()
        return AppConfig(
            engine = EngineConfig(
                // the old default template (0.1.0) is replaced with the new one that has {split}
                nameTemplate = e.optString("nameTemplate", de.nameTemplate)
                    .let { if (it == "{flag} {cc} | {name} | {source}") de.nameTemplate else it },
                homeCountry = e.optString("homeCountry", de.homeCountry),
                // 0.5 and earlier: a single subsetCountry field
                subsetCountries = e.optJSONArray("subsetCountries")?.let { strList(it) }
                    ?: (if (e.has("subsetCountry")) listOf(e.optString("subsetCountry")) else de.subsetCountries),
                keepPreviousIfEmpty = e.optBoolean("keepPreviousIfEmpty", de.keepPreviousIfEmpty),
                basePort = e.optInt("basePort", de.basePort),
                // the previous default (8) made a check of hundreds of servers take almost an hour
                workers = e.optInt("workers", de.workers).let { if (!e.has("workersV2") && it == 8) de.workers else it },
                probeTimeoutSec = e.optInt("probeTimeoutSec", de.probeTimeoutSec),
                fetchTimeoutSec = e.optInt("fetchTimeoutSec", de.fetchTimeoutSec),
                geoUrls = strList(e.optJSONArray("geoUrls")).ifEmpty { de.geoUrls },
                exitUrls = strList(e.optJSONArray("exitUrls")).ifEmpty { de.exitUrls },
                entryCidrUrl = e.optString("entryCidrUrl", de.entryCidrUrl),
                excludeProtocols = strList(e.optJSONArray("excludeProtocols")).toSet(),
                ruleSets = e.optJSONArray("ruleSets")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map(Rules::setFromJson) }
                    ?: emptyList(),
                routedRuleSetId = e.optString("routedRuleSetId", ""),
                routedCombinedProfile = e.optBoolean("routedCombinedProfile", de.routedCombinedProfile),
                listRuleSets = e.optJSONObject("listRuleSets")?.let { o -> o.keys().asSequence().associateWith { o.optString(it) } } ?: emptyMap(),
                routedTemplate = e.optString("routedTemplate", ""),
            ),
            sources = sources, statics = statics,
            serverPort = j.optInt("serverPort", d.serverPort),
            keepServer = j.optBoolean("keepServer", d.keepServer),
            scheduleHours = j.optInt("scheduleHours", d.scheduleHours),
            wifiLossCheck = j.optBoolean("wifiLossCheck", d.wifiLossCheck),
            wifiLossDelayMin = j.optInt("wifiLossDelayMin", d.wifiLossDelayMin),
            serverToken = j.optString("serverToken", ""),
            taskerKey = j.optString("taskerKey", ""),
        )
    }
}
