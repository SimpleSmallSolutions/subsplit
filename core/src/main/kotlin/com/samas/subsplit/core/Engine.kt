package com.samas.subsplit.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The engine: collects subscriptions, checks the exit through Xray, sorts servers into groups,
 * writes [workDir]/out/<group>.txt (base64) and [workDir]/status.json.
 *
 * @param xray path to the Xray executable (on Android: nativeLibraryDir/libxray.so)
 * @param log  line-by-line log for the UI/file
 * @param cancelled polled between stages to see whether the run was cancelled
 */
class Engine(
    private val xray: String,
    private val workDir: File,
    private val log: (String) -> Unit = {},
    private val deviceInfo: Map<String, String> = emptyMap(),
    private val cancelled: () -> Boolean = { false },
) {
    val outDir = File(workDir, "out")
    private val cacheDir = File(workDir, "cache")
    private val tmpDir = File(workDir, "tmp")

    private class Cand(val link: String, val name: String, val source: String, val outbound: JSONObject, val host: String) {
        var cc: String? = null; var exitIp: String? = null; var ms: Int? = null; var error: String? = null
        var checkCc: String? = null; var checkIp: String? = null
        var entryIp: String? = null; var entryHome: Boolean? = null
    }

    class Cancelled : Exception(Msg.t("err.cancelled"))

    class TimedOut(stage: String) : Exception(Msg.t("err.timed_out", MAX_RUN_MS / 60_000, stage))

    // Watchdog: no stage may hang forever, whatever happens to the network or Xray
    @Volatile private var deadline = Long.MAX_VALUE
    @Volatile private var stage = Msg.t("stage.start")

    private fun stage(name: String) { stage = name; log(Msg.t("log.stage", name)) }

    private fun checkCancel() {
        if (cancelled() || Thread.currentThread().isInterrupted) throw Cancelled()
        if (System.currentTimeMillis() > deadline) throw TimedOut(stage)
    }

    /** Waits for the result in short steps, so cancellation and the watchdog react within a second. */
    private fun <T> await(f: java.util.concurrent.Future<T>): T {
        while (true) {
            checkCancel()
            try { return f.get(1, TimeUnit.SECONDS) } catch (_: java.util.concurrent.TimeoutException) { }
        }
    }

    // ------------------------------------------------------------------ network

    fun fetch(url: String, ua: String, timeoutSec: Int, headers: Map<String, String> = emptyMap()): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeoutSec * 1000; c.readTimeout = timeoutSec * 1000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", ua); c.setRequestProperty("Accept", "*/*")
        c.setRequestProperty("Accept-Encoding", "gzip")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        try {
            if (c.responseCode !in 200..299) throw RuntimeException("HTTP ${c.responseCode}")
            val stream = if (c.contentEncoding.equals("gzip", true)) java.util.zip.GZIPInputStream(c.inputStream) else c.inputStream
            return stream.use { readLimited(it, MAX_FETCH) }.toString(Charsets.UTF_8)
        } finally { c.disconnect() }
    }

    /** Size-limited read: a huge response must not kill the app with an out-of-memory error. */
    private fun readLimited(inp: java.io.InputStream, max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16384)
        while (true) {
            val n = inp.read(buf)
            if (n < 0) break
            if (out.size() + n > max) throw RuntimeException(Msg.t("err.too_big", max / 1_000_000))
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    // ------------------------------------------------------------------ collecting

    private fun collect(sources: List<Source>, cfg: EngineConfig): List<Cand> {
        cacheDir.mkdirs()
        val out = mutableListOf<Cand>()
        val seen = HashSet<String>()
        for (src in sources.filter { it.enabled }) {
            checkCancel()
            // The hash of the full name keeps two sources whose sanitized names collide ("a/b" vs
            // "a\b") from sharing one cache file; the old cache files simply become unused
            val cache = File(cacheDir, src.name.replace(Regex("[^\\w.-]"), "_") +
                "-" + Integer.toUnsignedString(src.name.hashCode(), 16) + ".txt")
            var links: List<String>
            try {
                if (src.content == null) log(Msg.t("log.fetching", src.name))
                val text = src.content ?: fetch(src.url, src.userAgent, cfg.fetchTimeoutSec, src.requestHeaders(deviceInfo))
                links = Links.fromPayload(text) { log("  ${src.name}: $it") }
                if (links.isEmpty()) throw RuntimeException(Msg.t(if (src.content != null) "err.no_links_pasted" else "err.empty_response"))
                cache.writeText(links.joinToString("\n"))
                log(Msg.t(if (src.content != null) "log.links_pasted" else "log.links_fetched", src.name, links.size))
            } catch (e: Exception) {
                if (cache.exists()) {
                    links = cache.readLines()
                    log(Msg.t("log.fetch_failed_cache", src.name, e.message, links.size))
                } else {
                    log(Msg.t("log.fetch_failed_nocache", src.name, e.message)); continue
                }
            }
            var filtered = 0
            val skipped = linkedMapOf<String, Int>()      // reason → count
            val warned = linkedMapOf<String, Pair<Int, String>>()
            for (link in links) {
                val proto = link.substringBefore("://").lowercase().let { if (it == "hy2") "hysteria2" else it }
                if (proto in cfg.excludeProtocols) { filtered++; continue }
                val p = try { Links.parse(link) } catch (e: Unsupported) {
                    skipped.merge(e.message ?: "?", 1, Int::plus); continue
                } catch (e: Exception) {
                    skipped.merge(Msg.t("skip.unparsed", e.javaClass.simpleName), 1, Int::plus); continue
                }
                for (w in p.warnings) {
                    val k = w.substringBefore(':')
                    warned[k] = (warned[k]?.first ?: 0) + 1 to (warned[k]?.second ?: w)
                }
                if (p.host in setOf("0.0.0.0", "127.0.0.1", "localhost") || p.port in setOf(0, 1)) {
                    log(Msg.t("log.skip_stub", src.name, p.name)); continue
                }
                if (!seen.add(p.key)) continue
                out += Cand(link, p.name, src.name, p.outbound, p.host)
            }
            if (filtered > 0) log(Msg.t("log.filtered", src.name, filtered))
            skipped.forEach { (why, n) -> log(Msg.t("log.skipped", src.name, n, why)) }
            warned.forEach { (_, v) -> log(Msg.t("log.warned", src.name, v.first, v.second)) }
        }
        return out
    }

    // ------------------------------------------------------------- Xray

    private fun runXray(vararg args: String, timeoutSec: Long = 60): Pair<Int, String> {
        val pb = ProcessBuilder(listOf(xray) + args).redirectErrorStream(true)
        pb.environment()["XRAY_LOCATION_ASSET"] = workDir.absolutePath
        val p = pb.start()
        val text = StringBuilder()
        val reader = Thread { p.inputStream.bufferedReader().forEachLine { if (text.length < 20000) text.appendLine(it) } }
        reader.start()
        try {
            if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) { p.destroyForcibly(); return TIMEOUT to Msg.t("err.xray_timeout", timeoutSec) }
        } catch (e: InterruptedException) { p.destroyForcibly(); throw Cancelled() }
        reader.join(2000)
        return p.exitValue() to text.toString()
    }

    /** One `xray run -test` for a set of outbounds; null means everything was accepted. */
    private fun xrayTest(obs: List<JSONObject>, timeoutSec: Long = 60): Pair<Int, String?> {
        tmpDir.mkdirs()
        val f = File.createTempFile("chk", ".json", tmpDir)
        try {
            val arr = JSONArray()
            obs.forEachIndexed { i, ob -> arr.put(JSONObject(ob.toString()).put("tag", "t$i")) }
            f.writeText(JSONObject().put("log", JSONObject().put("loglevel", "none")).put("outbounds", arr).toString())
            val (code, out) = runXray("run", "-test", "-c", f.absolutePath, timeoutSec = timeoutSec)
            return code to (if (code == 0) null else out.trim().lines().lastOrNull()?.takeLast(300) ?: Msg.t("err.exit_code", code))
        } finally { f.delete() }
    }

    /**
     * Checks all configs with a single Xray process; if something is rejected, bisects to find
     * the culprits. Usually this is 1 run instead of N, which saves a lot of CPU and battery.
     */
    private fun xrayCheckAll(obs: List<JSONObject>): Array<String?> {
        val errs = arrayOfNulls<String>(obs.size)
        fun rec(idx: List<Int>) {
            if (idx.isEmpty()) return
            checkCancel()
            var (code, e) = xrayTest(idx.map { obs[it] })
            if (code == TIMEOUT) {
                // A timeout is not a "bad config": bisecting it would mean hundreds of minute-long runs.
                // One retry with a generous limit; if that fails too, drop the whole batch with a clear reason.
                log(Msg.t("log.xray_retry", idx.size))
                xrayTest(idx.map { obs[it] }, 180).let { code = it.first; e = it.second }
                if (code == TIMEOUT) { idx.forEach { errs[it] = e }; return }
            }
            if (e == null) return
            if (idx.size == 1) { errs[idx[0]] = e; return }
            rec(idx.subList(0, idx.size / 2)); rec(idx.subList(idx.size / 2, idx.size))
        }
        rec(obs.indices.toList())
        return errs
    }

    private fun waitPort(port: Int, timeoutMs: Long): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            try { Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), 500); return true } } catch (_: Exception) { }
            Thread.sleep(300)
        }
        return false
    }

    /** @param dead the server stayed silent for the whole timeout, so trying the other URLs is pointless */
    private class Probe(val cc: String?, val ip: String?, val ms: Int?, val err: String?, val dead: Boolean = false)

    /** Parses a response: JSON of an IP-check service or Cloudflare trace text (ip=…, loc=…). */
    private fun parseGeo(body: String): Pair<String?, String?> {
        val t = body.trim()
        if (t.startsWith("{")) {
            val j = JSONObject(t)
            val cc = listOf("country_code", "countryCode", "country").map { j.optString(it) }
                .firstOrNull { it.length == 2 }?.uppercase()
            return cc to j.optString("ip").ifEmpty { j.optString("query") }.ifEmpty { null }
        }
        val kv = t.lines().mapNotNull { l -> l.indexOf('=').takeIf { it > 0 }?.let { l.substring(0, it) to l.substring(it + 1) } }.toMap()
        return kv["loc"]?.takeIf { it.length == 2 && it != "XX" }?.uppercase() to kv["ip"]
    }

    private fun probe(port: Int, urls: List<String>, timeoutSec: Int): Probe {
        val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", port))
        var err: String? = null
        for (url in urls) {
            val t0 = System.nanoTime()
            try {
                val c = URL(url).openConnection(proxy) as HttpURLConnection
                c.connectTimeout = timeoutSec * 1000; c.readTimeout = timeoutSec * 1000
                c.setRequestProperty("User-Agent", "curl/8.5.0"); c.setRequestProperty("Accept", "*/*")
                try {
                    if (c.responseCode !in 200..299) { err = "$url: HTTP ${c.responseCode}"; continue }
                    val (cc, ip) = parseGeo(c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) })
                    if (cc != null) return Probe(cc, ip, ((System.nanoTime() - t0) / 1_000_000).toInt(), null)
                    err = Msg.t("err.no_country", url)
                } finally { c.disconnect() }
            } catch (e: Exception) {
                err = "${e.javaClass.simpleName}: ${e.message}".take(200)
                // Silent for nearly the whole timeout means the server is dead. Trying every URL in turn
                // used to cost up to a minute per such server, and most servers in public lists are dead.
                if ((System.nanoTime() - t0) / 1_000_000 >= timeoutSec * 800L) return Probe(null, null, null, err, dead = true)
            }
        }
        return Probe(null, null, null, err)
    }

    /** Xray config for the check: inbound 127.0.0.1:basePort+i → outbound i, geo services only. */
    internal fun probeConfig(outbounds: List<JSONObject>, cfg: EngineConfig): JSONObject {
        val conf = JSONObject().put("log", JSONObject().put("loglevel", "none"))
        // While the check runs, the local inbounds are reachable by any app on the device.
        // So only requests to our geo services are let through; everything else goes to blackhole
        // (the first outbound is the default route).
        val hosts = (cfg.exitUrls + cfg.geoUrls).mapNotNull { runCatching { URL(it).host }.getOrNull() }.distinct()
        val ipHosts = hosts.filter { h -> h.all { it.isDigit() || it == '.' || it == ':' } }
        val domHosts = (hosts - ipHosts.toSet()).map { "full:$it" }
        val inb = JSONArray(); val outb = JSONArray().put(JSONObject().put("tag", "deny").put("protocol", "blackhole"))
        val rules = JSONArray()
        outbounds.forEachIndexed { i, ob ->
            inb.put(JSONObject().put("tag", "in$i").put("listen", "127.0.0.1").put("port", cfg.basePort + i).put("protocol", "http"))
            outb.put(JSONObject(ob.toString()).put("tag", "out$i"))
            if (domHosts.isNotEmpty()) rules.put(JSONObject().put("type", "field").put("inboundTag", JSONArray().put("in$i"))
                .put("domain", JSONArray(domHosts)).put("outboundTag", "out$i"))
            if (ipHosts.isNotEmpty()) rules.put(JSONObject().put("type", "field").put("inboundTag", JSONArray().put("in$i"))
                .put("ip", JSONArray(ipHosts)).put("outboundTag", "out$i"))
        }
        conf.put("inbounds", inb).put("outbounds", outb).put("routing", JSONObject().put("rules", rules))
        return conf
    }

    private fun probeAll(c: List<Cand>, cfg: EngineConfig) {
        if (c.isEmpty()) return
        val conf = probeConfig(c.map { it.outbound }, cfg)
        tmpDir.mkdirs()
        val f = File.createTempFile("probe", ".json", tmpDir)
        f.writeText(conf.toString())
        // Redirect.DISCARD is Java 9+ and missing on old Android, so the output goes to a file
        val pb = ProcessBuilder(xray, "run", "-c", f.absolutePath).redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.to(File(tmpDir, "xray.out")))
        pb.environment()["XRAY_LOCATION_ASSET"] = workDir.absolutePath
        val proc = pb.start()
        try {
            if (!waitPort(cfg.basePort, 20_000) || !waitPort(cfg.basePort + c.size - 1, 20_000))
                throw RuntimeException(Msg.t("err.ports", cfg.basePort))
            val pool = Executors.newFixedThreadPool(cfg.workers.coerceIn(1, 64))
            try {
                // 1) exit as ordinary sites see it (Cloudflare trace), 2) what IP-check services see
                val futures = c.indices.map { i -> pool.submit(Callable {
                    val site = probe(cfg.basePort + i, cfg.exitUrls, cfg.probeTimeoutSec)
                    // the sites did not answer, so the server is most likely dead: one checker attempt instead of all
                    if (site.dead) site to site
                    else site to probe(cfg.basePort + i, if (site.cc != null) cfg.geoUrls else cfg.geoUrls.take(1), cfg.probeTimeoutSec)
                }) }
                c.forEachIndexed { i, s ->
                    val (site, chk) = await(futures[i])
                    if ((i + 1) % 50 == 0 && i + 1 < c.size) log(Msg.t("log.progress", i + 1, c.size))
                    // sites unreachable but checkers answered: take the country from the checkers
                    val main = if (site.cc != null) site else chk
                    s.cc = main.cc; s.exitIp = main.ip; s.ms = main.ms
                    s.error = if (main.cc == null) (site.err ?: chk.err) else null
                    s.checkCc = chk.cc; s.checkIp = chk.ip
                }
            } finally { pool.shutdownNow() }
        } finally {
            proc.destroy()
            if (!proc.waitFor(5, TimeUnit.SECONDS)) proc.destroyForcibly()
            f.delete()
        }
    }

    // ---------------------------------------------------------- entry in the home country

    private fun loadCidrs(cfg: EngineConfig, homeCountry: String): CidrSet? {
        val source = cfg.entryCidrUrl.let {
            if (it == LEGACY_DEFAULT_ENTRY_CIDR_URL) DEFAULT_ENTRY_CIDR_URL else it
        }.replace("{cc}", homeCountry.lowercase())
        val cacheKey = Integer.toUnsignedString(source.hashCode(), 16)
        val cache = File(workDir, "entry_cidrs_${homeCountry.lowercase()}_$cacheKey.txt")
        if (cache.exists() && System.currentTimeMillis() - cache.lastModified() < CIDR_TTL_MS) {
            return CidrSet(cache.readLines().asSequence())            // fresh cache: saves ~0.5 MB of traffic
        }
        return try {
            val txt = fetch(source, "curl/8.5.0", 60)
            val cs = CidrSet(txt.lineSequence())
            if (cs.size == 0) throw RuntimeException(Msg.t("err.short_cidr", cs.size))
            cache.writeText(txt); cs
        } catch (e: Exception) {
            if (cache.exists()) { log(Msg.t("log.cidr_cache", e.message)); CidrSet(cache.readLines().asSequence()) }
            else { log(Msg.t("log.cidr_none", e.message)); null }
        }
    }

    private fun resolve(host: String): String? = try {
        val all = InetAddress.getAllByName(host)
        (all.firstOrNull { it is Inet4Address } ?: all.first()).hostAddress
    } catch (e: Exception) { null }

    // ---------------------------------------------------------------- run

    fun run(sources: List<Source>, statics: List<StaticEntry>, cfg: EngineConfig): RunResult {
        val started = System.currentTimeMillis()
        val home = cfg.homeCode()
        workDir.mkdirs(); outDir.mkdirs()
        deadline = started + MAX_RUN_MS
        log(Msg.t("log.start", sources.count { it.enabled }, statics.count { it.enabled }))

        stage(Msg.t("stage.fetch"))
        var cands = collect(sources, cfg)
        checkCancel()
        if (cands.isNotEmpty()) {
            stage(Msg.t("stage.xray_test", cands.size))
            val errs = xrayCheckAll(cands.map { it.outbound })
            cands.zip(errs).filter { it.second != null }.forEach { (s, e) -> log(Msg.t("log.xray_rejected", s.source, s.name, e)) }
            cands = cands.filterIndexed { i, _ -> errs[i] == null }
            checkCancel()
            stage(Msg.t("stage.probe", cands.size))
            probeAll(cands, cfg)
            checkCancel()
            stage(Msg.t("stage.entry"))
            loadCidrs(cfg, home)?.let { cidrs ->
                val pool2 = Executors.newFixedThreadPool(8)
                try {
                    cands.map { s -> pool2.submit(Callable { resolve(s.host) }) }.forEachIndexed { i, f ->
                        val ip = await(f); cands[i].entryIp = ip; cands[i].entryHome = ip?.let { it in cidrs }
                    }
                } finally { pool2.shutdownNow() }
            }
        }
        cands.filter { it.cc == null }.forEach { log(Msg.t("log.unreachable", it.source, it.name, it.error)) }

        val ok = cands.filter { it.cc != null }.sortedBy { it.ms ?: Int.MAX_VALUE }
        fun res(s: Cand): ServerResult {
            val split = s.checkCc != null && s.checkCc != s.cc
            val name = cfg.nameTemplate.replace("{flag}", Links.flag(s.cc!!)).replace("{cc}", s.cc!!)
                .replace("{split}", if (split) " ⇄${s.checkCc}" else "").replace("{checker}", s.checkCc ?: "")
                .replace("{name}", s.name).replace("{source}", s.source).replace("{ms}", s.ms.toString())
            return ServerResult(s.source, s.name, Links.relabel(s.link, name), s.cc, s.exitIp, s.ms, s.entryIp, s.entryHome, null,
                checkerCountry = s.checkCc, checkerIp = s.checkIp)
        }
        val okRes = ok.associateWith { res(it) }
        val byGroup = LinkedHashMap<Group, List<Cand>>()
        byGroup[Group.RU] = ok.filter { it.cc == home }
        byGroup[Group.WORLD] = ok.filter { it.cc != home }
        for (cc in cfg.countryLists()) byGroup[Group.country(cc)] = ok.filter { it.cc == cc }
        byGroup[Group.BRIDGE] = ok.filter { it.cc != home && it.entryHome == true }
        val groups = LinkedHashMap<Group, List<ServerResult>>()
        byGroup.forEach { (g, v) -> groups[g] = v.map { okRes.getValue(it) } }

        // own servers: prepended to the chosen groups, unchecked
        val staticRes = statics.filter { it.enabled }.mapNotNull { st ->
            try { Links.parse(st.link); st } catch (e: Exception) { log(Msg.t("log.static_skipped", e.message)); null }
        }
        for (g in groups.keys.toList()) {
            val mine = staticRes.filter { g in it.groups }.map {
                ServerResult(Msg.t("source.own"), Links.nameOf(it.link), it.link.trim(), isStatic = true)
            }
            groups[g] = mine + groups.getValue(g)
        }
        log(Msg.t("log.summary", ok.size, cands.size, groups.entries.joinToString(" ") { "${it.key.key}=${it.value.size}" }))

        val all = cands.map { s -> okRes[s] ?: ServerResult(s.source, s.name, s.link, null, null, null, s.entryIp, s.entryHome, s.error,
            checkerCountry = s.checkCc, checkerIp = s.checkIp) }
        ok.filter { it.checkCc != null && it.checkCc != it.cc }.takeIf { it.isNotEmpty() }?.let { l ->
            log(Msg.t("log.split", l.joinToString(", ") { "${it.name} ${it.cc}/${it.checkCc}" }))
        }
        var written = false
        var error: String? = null
        if (cands.isNotEmpty() && ok.isEmpty()) {
            error = Msg.t("err.none_answered")
            log(error)
        } else {
            val publishedHome = File(outDir, ".home-country")
            val sameHome = publishedHome.exists() && publishedHome.readText() == home
            for ((g, list) in groups) {
                val f = File(outDir, g.file)
                val dependsOnHome = g in HOME_GROUPS
                if (list.isEmpty() && cfg.keepPreviousIfEmpty && f.exists() && (!dependsOnHome || sameHome)) {
                    log(Msg.t("log.keep_previous", g.key))
                    continue
                }
                val tmp = File(outDir, g.file + ".tmp")
                tmp.writeText(Links.b64e(list.joinToString("\n") { it.link }.toByteArray(Charsets.UTF_8)))
                Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            }
            writeRouted(statics, cfg)       // removes routed.txt itself when it is not needed
            // lists of countries that are no longer in the settings are not served
            val keep = groups.keys.map { it.file }.toSet() + Group.ROUTED.file
            outDir.listFiles { f -> f.name.endsWith(".txt") && !f.name.endsWith("-r.txt") && f.name !in keep }?.forEach {
                log(Msg.t("log.remove_stale", it.name)); it.delete()
            }
            writeListRouted(statics, cfg)
            publishedHome.writeText(home)
            written = true
        }
        val routedList = statics.filter { it.enabled && Group.ROUTED in it.groups }
            .map { ServerResult(Msg.t("source.own"), Links.nameOf(it.link), it.link.trim(), isStatic = true) }
        if (routedList.isNotEmpty()) groups[Group.ROUTED] = routedList
        val result = RunResult(started, System.currentTimeMillis(), cands.size, ok.size, groups, all, written, error, home)
        writeStatus(result)
        return result
    }

    // ------------------------------------------------- own servers with routes

    /**
     * Rebuilds out/routed.txt (a JSON array of Custom profiles) without checking the servers.
     * null means no rule set is chosen or the group has no servers (the file is removed).
     */
    fun writeRouted(statics: List<StaticEntry>, cfg: EngineConfig): RoutedBuilder.Result? {
        outDir.mkdirs()
        val f = File(outDir, Group.ROUTED.file)
        val set = cfg.ruleSets.firstOrNull { it.id == cfg.routedRuleSetId }
        val has = statics.any { it.enabled && Group.ROUTED in it.groups }
        if (set == null || !has) {
            if (f.exists()) { log(Msg.t(if (set == null) "log.routed_no_set" else "log.routed_no_servers")); f.delete() }
            return null
        }
        return try {
            val r = RoutedBuilder.build(statics, set, cfg.routedTemplate, includeCombined = cfg.routedCombinedProfile)
            r.warnings.forEach { log("routed: $it") }
            val tmp = File(outDir, Group.ROUTED.file + ".tmp")
            tmp.writeText(r.json)
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            log(Msg.t("log.profiles_built", "routed", r.count, set.name))
            r
        } catch (e: Exception) {
            log(Msg.t("log.routed_failed", e.message)); null
        }
    }

    /**
     * Rebuilds <list>-r.txt for the lists that have a rule set assigned ([EngineConfig.listRuleSets]).
     * Servers come from the already written <list>.txt; no check is run. Stale -r files are removed.
     * @return list key → result (null means there was nothing to build from)
     */
    fun writeListRouted(statics: List<StaticEntry>, cfg: EngineConfig): Map<String, RoutedBuilder.Result?> {
        outDir.mkdirs()
        val res = LinkedHashMap<String, RoutedBuilder.Result?>()
        val valid = Group.all(cfg).associateBy { it.key }
        for ((key, setId) in cfg.listRuleSets) {
            val g = valid[key] ?: continue
            val set = cfg.ruleSets.firstOrNull { it.id == setId } ?: continue
            val src = File(outDir, g.file)
            res[key] = try {
                val links = if (src.exists()) Links.fromPayload(src.readText()) else emptyList()
                if (links.isEmpty()) null else {
                    val r = RoutedBuilder.buildForList(g.key, links, statics, set, cfg.routedTemplate)
                    r.warnings.forEach { log("${g.routedFile}: $it") }
                    val tmp = File(outDir, g.routedFile + ".tmp")
                    tmp.writeText(r.json)
                    Files.move(tmp.toPath(), File(outDir, g.routedFile).toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                    log(Msg.t("log.profiles_built", g.routedFile, r.count, set.name))
                    r
                }
            } catch (e: Exception) { log(Msg.t("log.build_failed", g.routedFile, e.message)); null }
        }
        val keep = res.filterValues { it != null }.keys.map { "$it-r.txt" }.toSet()
        outDir.listFiles { f -> f.name.endsWith("-r.txt") && f.name !in keep }?.forEach { it.delete() }
        return res
    }

    // ---------------------------------------------------------- status

    private fun srJson(s: ServerResult) = JSONObject().put("source", s.source).put("name", s.name).put("link", s.link)
        .put("country", s.country ?: JSONObject.NULL).put("exit_ip", s.exitIp ?: JSONObject.NULL)
        .put("ms", s.ms ?: JSONObject.NULL).put("entry_ip", s.entryIp ?: JSONObject.NULL)
        .put("entry_home", s.entryHome ?: JSONObject.NULL)
        .put("error", s.error ?: JSONObject.NULL).put("static", s.isStatic)
        .put("checker_country", s.checkerCountry ?: JSONObject.NULL).put("checker_ip", s.checkerIp ?: JSONObject.NULL)

    private fun writeStatus(r: RunResult) {
        val j = JSONObject().put("started", r.startedAt).put("finished", r.finishedAt).put("checked", r.checked)
            .put("working", r.working).put("files_written", r.filesWritten).put("error", r.error ?: JSONObject.NULL)
            .put("home_country", r.homeCountry ?: JSONObject.NULL)
        val g = JSONObject()
        r.groups.forEach { (k, v) -> g.put(k.key, JSONArray().apply { v.forEach { put(srJson(it)) } }) }
        j.put("groups", g).put("groups_order", JSONArray(r.groups.keys.map { it.key })).put("all", JSONArray().apply { r.all.forEach { put(srJson(it)) } })
        val tmp = File(workDir, "status.json.tmp")
        tmp.writeText(j.toString())
        Files.move(tmp.toPath(), File(workDir, "status.json").toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        // A tiny marker with the finish time: the Wi-Fi cooldown in RunWorker reads this instead of
        // parsing the whole status.json, which holds every checked server
        File(workDir, "last-finish").writeText(r.finishedAt.toString())
    }

    companion object {
        /** Limit for the whole check. */
        const val MAX_RUN_MS = 30L * 60 * 1000
        private const val TIMEOUT = -1
        const val MAX_FETCH = 20_000_000
        const val CIDR_TTL_MS = 20L * 3600 * 1000
        private val HOME_GROUPS = setOf(Group.RU, Group.WORLD, Group.BRIDGE)

        fun readStatus(workDir: File): RunResult? {
            val f = File(workDir, "status.json")
            if (!f.exists()) return null
            return try {
                val j = JSONObject(f.readText())
                fun sr(o: JSONObject) = ServerResult(o.optString("source"), o.optString("name"), o.optString("link"),
                    o.optString("country").ifEmpty { null }.takeIf { !o.isNull("country") },
                    o.optString("exit_ip").takeIf { !o.isNull("exit_ip") },
                    if (o.isNull("ms")) null else o.optInt("ms"),
                    o.optString("entry_ip").takeIf { !o.isNull("entry_ip") },
                    if (o.has("entry_home")) o.optBoolean("entry_home").takeUnless { o.isNull("entry_home") }
                    else o.optBoolean("entry_ru").takeUnless { o.isNull("entry_ru") },
                    o.optString("error").takeIf { !o.isNull("error") }, o.optBoolean("static"),
                    o.optString("checker_country").takeIf { o.has("checker_country") && !o.isNull("checker_country") },
                    o.optString("checker_ip").takeIf { o.has("checker_ip") && !o.isNull("checker_ip") })
                fun list(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).map { sr(a.getJSONObject(it)) }
                val g = j.optJSONObject("groups") ?: JSONObject()
                RunResult(j.optLong("started"), j.optLong("finished"), j.optInt("checked"), j.optInt("working"),
                    LinkedHashMap<Group, List<ServerResult>>().apply {
                        val order = j.optJSONArray("groups_order")?.let { a -> (0 until a.length()).map { a.getString(it) } }
                            ?: g.keys().asSequence().toList()
                        order.forEach { k -> Group.byKey(k)?.let { put(it, list(g.optJSONArray(k))) } }
                    }, list(j.optJSONArray("all")),
                    j.optBoolean("files_written"), j.optString("error").takeIf { !j.isNull("error") },
                    j.optString("home_country").takeIf { !j.isNull("home_country") })
            } catch (e: Exception) { null }
        }
    }
}
