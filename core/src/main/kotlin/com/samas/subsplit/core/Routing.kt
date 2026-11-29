package com.samas.subsplit.core

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A routing rule in the v2rayNG format (RulesetItem): the same fields and names. */
data class RuleItem(
    val id: String = UUID.randomUUID().toString(),
    val remarks: String = "",
    val domain: List<String> = emptyList(),
    val ip: List<String> = emptyList(),
    val port: String = "",
    val network: String = "",
    val protocol: List<String> = emptyList(),
    /** Android package names; v2rayNG turns them into UIDs itself (Xray tun mode only). */
    val process: List<String> = emptyList(),
    /** proxy / direct / block or a custom tag (a Subsplit group name or the name of an own server). */
    val outboundTag: String = Rules.PROXY,
    val enabled: Boolean = true,
    val locked: Boolean = false,
) {
    /** Xray rejects a rule without conditions. */
    val hasMatcher: Boolean get() = domain.isNotEmpty() || ip.isNotEmpty() || port.isNotBlank() ||
        network.isNotBlank() || protocol.isNotEmpty() || process.isNotEmpty()
}

data class RuleSet(
    val id: String = UUID.randomUUID().toString(),
    val name: String = Msg.t("ruleset.new"),
    val rules: List<RuleItem> = emptyList(),
    /** Where everything that matched no rule goes: "" means proxy (as in v2rayNG), otherwise a tag. */
    val finalOutbound: String = "",
)

object Rules {
    const val PROXY = "proxy"; const val DIRECT = "direct"; const val BLOCK = "block"
    val BUILTIN = listOf(PROXY, DIRECT, BLOCK)

    fun ruDefault(): RuleSet {
        val json = checkNotNull(Rules::class.java.getResourceAsStream("/subsplit/presets/ru_default.json"))
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
        return RuleSet(name = "ru_default", rules = parseV2rayNg(json))
    }

    private fun strList(a: JSONArray?): List<String> =
        if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optString(it).trim().ifEmpty { null } }

    private fun field(o: JSONObject, k: String): String = if (o.isNull(k)) "" else o.optString(k).trim()

    fun itemFromJson(o: JSONObject) = RuleItem(
        id = field(o, "id").ifEmpty { UUID.randomUUID().toString() },
        remarks = field(o, "remarks"),
        domain = strList(o.optJSONArray("domain")), ip = strList(o.optJSONArray("ip")),
        port = field(o, "port"), network = field(o, "network"),
        protocol = strList(o.optJSONArray("protocol")), process = strList(o.optJSONArray("process")),
        outboundTag = field(o, "outboundTag").ifEmpty { PROXY },
        enabled = o.optBoolean("enabled", true), locked = o.optBoolean("locked", false))

    /** The way v2rayNG exports: empty fields are not written. */
    fun itemToJson(r: RuleItem): JSONObject = JSONObject().put("id", r.id).put("remarks", r.remarks)
        .put("outboundTag", r.outboundTag).put("enabled", r.enabled).put("locked", r.locked).apply {
            if (r.domain.isNotEmpty()) put("domain", JSONArray(r.domain))
            if (r.ip.isNotEmpty()) put("ip", JSONArray(r.ip))
            if (r.port.isNotBlank()) put("port", r.port)
            if (r.network.isNotBlank()) put("network", r.network)
            if (r.protocol.isNotEmpty()) put("protocol", JSONArray(r.protocol))
            if (r.process.isNotEmpty()) put("process", JSONArray(r.process))
        }

    /**
     * Parses v2rayNG's "Export rules to clipboard" (a JSON array) or an Xray config with routing.rules.
     * Errors carry a readable text.
     */
    fun parseV2rayNg(text: String): List<RuleItem> {
        val t = text.trim()
        require(t.isNotEmpty()) { Msg.t("rules.empty") }
        val arr = when {
            t.startsWith("[") -> JSONArray(t)
            t.startsWith("{") -> JSONObject(t).let { o ->
                o.optJSONObject("routing")?.optJSONArray("rules") ?: o.optJSONArray("rules")
                    ?: throw IllegalArgumentException(Msg.t("rules.no_list"))
            }
            else -> throw IllegalArgumentException(Msg.t("rules.not_array"))
        }
        val out = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map(::itemFromJson)
        require(out.isNotEmpty()) { Msg.t("rules.none") }
        return out
    }

    /** For "Import rules from clipboard" in v2rayNG. */
    fun toV2rayNg(rules: List<RuleItem>): String = JSONArray().apply { rules.forEach { put(itemToJson(it)) } }.toString(2)

    fun setToJson(s: RuleSet): JSONObject = JSONObject().put("id", s.id).put("name", s.name)
        .put("finalOutbound", s.finalOutbound).put("rules", JSONArray().apply { s.rules.forEach { put(itemToJson(it)) } })

    fun setFromJson(o: JSONObject) = RuleSet(
        id = field(o, "id").ifEmpty { UUID.randomUUID().toString() }, name = field(o, "name").ifEmpty { Msg.t("ruleset.unnamed") },
        rules = o.optJSONArray("rules")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map(::itemFromJson) }
            ?: emptyList(),
        finalOutbound = field(o, "finalOutbound"))
}

/**
 * Builds v2rayNG Custom profiles: a full Xray config for every server of [Group.ROUTED] with
 * the rules of a set baked in. The result is a JSON array of configs: v2rayNG accepts it both
 * as a subscription and from the clipboard (each element becomes a Custom profile).
 */
object RoutedBuilder {
    /** Marker in the template: the rules of the set are inserted here. */
    const val MARKER_KEY = "subsplit"
    const val MARKER_VALUE = "user-rules"
    const val DNS_TAG = "dns-module"
    private const val PROBE_URL = "https://www.gstatic.com/generate_204"
    private val SYSTEM_PROTOCOLS = setOf("freedom", "blackhole", "dns")

    /** As in v2rayNG: these geoip tags come from its bundled file. */
    private val GEOIP_EXT = mapOf("geoip:cn" to "ext:geoip-only-cn-private.dat:cn",
        "geoip:private" to "ext:geoip-only-cn-private.dat:private")

    /**
     * Built-in template modelled on v2rayNG 2.4.0 (assets/v2ray_config_with_tun.json and its default
     * DNS). The socks inbound 127.0.0.1:10808 is for hev-tunnel mode (the v2rayNG default); in Xray
     * tun mode v2rayNG adds the tun inbound itself. The template has no rule for the DNS module's own
     * queries (dns-module): the generator adds one pointing at the set's default outbound (direct at home).
     */
    val DEFAULT_TEMPLATE: String = JSONObject()
        .put("log", JSONObject().put("loglevel", "warning"))
        .put("policy", JSONObject().put("levels", JSONObject().put("8", JSONObject().put("handshake", 4)
            .put("connIdle", 300).put("uplinkOnly", 1).put("downlinkOnly", 1))))
        .put("inbounds", JSONArray().put(JSONObject().put("tag", "socks").put("listen", "127.0.0.1").put("port", 10808)
            .put("protocol", "socks").put("settings", JSONObject().put("auth", "noauth").put("udp", true).put("userLevel", 8))
            .put("sniffing", JSONObject().put("enabled", true).put("destOverride", JSONArray(listOf("http", "tls", "quic"))))))
        .put("outbounds", JSONArray()
            .put(JSONObject().put("tag", Rules.DIRECT).put("protocol", "freedom").put("streamSettings", JSONObject()
                .put("sockopt", JSONObject().put("domainStrategy", "UseIP")
                    .put("happyEyeballs", JSONObject().put("tryDelayMs", 250).put("interleave", 2)))))
            .put(JSONObject().put("tag", Rules.BLOCK).put("protocol", "blackhole")
                .put("settings", JSONObject().put("response", JSONObject().put("type", "http"))))
            .put(JSONObject().put("tag", "dns-out").put("protocol", "dns")))
        .put("dns", JSONObject().put("tag", DNS_TAG)
            .put("hosts", JSONObject()
                .put("cloudflare-dns.com", JSONArray(listOf("104.16.248.249", "104.16.249.249", "2606:4700::6810:f8f9", "2606:4700::6810:f9f9")))
                .put("dns.cloudflare.com", JSONArray(listOf("162.159.61.8", "172.64.41.8", "2a06:98c1:52::8", "2803:f800:53::8"))))
            .put("servers", JSONArray().put("https://cloudflare-dns.com/dns-query")))
        .put("routing", JSONObject().put("domainStrategy", "AsIs").put("rules", JSONArray()
            .put(JSONObject().put("inboundTag", JSONArray().put("socks")).put("port", "53").put("outboundTag", "dns-out"))
            .put(JSONObject().put("inboundTag", JSONArray().put("tun")).put("port", "53").put("outboundTag", "dns-out"))
            .put(JSONObject().put(MARKER_KEY, MARKER_VALUE))))
        .toString(2)

    private fun isMarker(o: JSONObject) = o.optString(MARKER_KEY) == MARKER_VALUE

    /**
     * Cleans a template pasted from v2rayNG's "Copy full configuration": servers (with their keys),
     * balancers and user rules are removed; system rules (those with inboundTag: DNS and the like)
     * stay, and a marker takes the place of the user rules. Returns the text to store.
     */
    fun sanitizeTemplate(text: String): String {
        val c = try { JSONObject(text.trim()) } catch (e: Exception) { throw IllegalArgumentException(Msg.t("tmpl.not_object")) }
        require(c.has("outbounds") || c.has("routing") || c.has("dns")) { Msg.t("tmpl.not_xray") }
        c.remove("remarks"); c.remove("observatory"); c.remove("burstObservatory"); c.remove("stats")
        c.optJSONObject("policy")?.remove("system")
        val keptOut = JSONArray()
        c.optJSONArray("outbounds")?.let { a ->
            for (i in 0 until a.length()) a.optJSONObject(i)?.takeIf { it.optString("protocol") in SYSTEM_PROTOCOLS }?.let { keptOut.put(it) }
        }
        c.put("outbounds", keptOut)
        val routing = c.optJSONObject("routing") ?: JSONObject().also { c.put("routing", it) }
        routing.remove("balancers")
        val src = routing.optJSONArray("rules") ?: JSONArray()
        val rules = JSONArray()
        var marker = false
        for (i in 0 until src.length()) {
            val r = src.optJSONObject(i) ?: continue
            if (isMarker(r) || !r.has("inboundTag")) {
                if (!marker) { rules.put(JSONObject().put(MARKER_KEY, MARKER_VALUE)); marker = true }
                continue
            }
            rules.put(r)
        }
        if (!marker) rules.put(JSONObject().put(MARKER_KEY, MARKER_VALUE))
        routing.put("rules", rules)
        if (!c.has("inbounds")) c.put("inbounds", JSONArray())
        return c.toString(2)
    }

    class Result(val json: String, val count: Int, val warnings: List<String>)

    /**
     * @param statics all own servers (tags are filled with them)
     * @param set the rule set
     * @param template template text; empty means [DEFAULT_TEMPLATE]
     */
    fun build(statics: List<StaticEntry>, set: RuleSet, template: String, includeCombined: Boolean = false): Result {
        val warn = LinkedHashSet<String>()
        val base = try { JSONObject(template.ifBlank { DEFAULT_TEMPLATE }) }
            catch (e: Exception) { throw IllegalArgumentException(Msg.t("tmpl.not_json", e.message)) }
        val enabled = statics.filter { it.enabled }.mapNotNull { st ->
            try { st to Links.parse(st.link) } catch (e: Exception) { warn += Msg.t("warn.server_skipped", e.message); null }
        }
        val routed = enabled.filter { Group.ROUTED in it.first.groups }.map { it.second }
        val out = JSONArray()
        if (includeCombined && routed.size > 1) {
            out.put(buildOne(routed, "⚖ all routed (${routed.size})", enabled, set, base, warn))
        }
        for (p in routed) out.put(buildOne(listOf(p), "${p.name.ifEmpty { p.host }} · ${set.name}", enabled, set, base, warn))
        return Result(out.toString(2), out.length(), warn.toList())
    }

    /** How many servers of a list become profiles (the fastest come first). */
    const val LIST_LIMIT = 40
    /** How many of the best servers of a list go into the shared "⚖ best" profile. */
    const val LIST_BEST = 8

    /**
     * Profiles with rules for an ordinary list (country, world, ru, bridge): "⚖ best N" first
     * (a least-ping balancer), then one profile per server. Tags in the rules are still filled
     * with the own servers of the groups.
     * @param links links of the list in its own order (by latency)
     */
    fun buildForList(listKey: String, links: List<String>, statics: List<StaticEntry>, set: RuleSet, template: String): Result {
        val warn = LinkedHashSet<String>()
        val base = try { JSONObject(template.ifBlank { DEFAULT_TEMPLATE }) }
            catch (e: Exception) { throw IllegalArgumentException(Msg.t("tmpl.not_json", e.message)) }
        val enabled = statics.filter { it.enabled }.mapNotNull { st ->
            try { st to Links.parse(st.link) } catch (e: Exception) { null }
        }
        val servers = links.mapNotNull { runCatching { Links.parse(it) }.getOrNull() }
        if (servers.size > LIST_LIMIT) warn += Msg.t("warn.list_limit", servers.size, LIST_LIMIT)
        val top = servers.take(LIST_LIMIT)
        val out = JSONArray()
        if (top.size > 1) top.take(LIST_BEST).let { out.put(buildOne(it, "⚖ best $listKey (${it.size})", enabled, set, base, warn)) }
        for (p in top) out.put(buildOne(listOf(p), "${p.name.ifEmpty { p.host }} · ${set.name}", enabled, set, base, warn))
        return Result(out.toString(2), out.length(), warn.toList())
    }

    /** @param selves servers for proxy: one is a plain outbound, several become the "proxy" balancer. */
    private fun buildOne(selves: List<ParsedLink>, remarks: String, all: List<Pair<StaticEntry, ParsedLink>>, set: RuleSet,
                         base: JSONObject, warn: MutableSet<String>): JSONObject {
        val c = JSONObject(base.toString())
        c.put("remarks", remarks)
        val proxyBalanced = selves.size > 1

        // outbounds: proxy first (Xray's default route), then the system ones from the template
        val outs = JSONArray()
        if (proxyBalanced) selves.forEachIndexed { i, p -> outs.put(JSONObject(p.outbound.toString()).put("tag", "${Rules.PROXY}#${i + 1}")) }
        else outs.put(JSONObject(selves[0].outbound.toString()).put("tag", Rules.PROXY))
        val tmplOut = c.optJSONArray("outbounds") ?: JSONArray()
        val have = HashSet<String>().apply { if (!proxyBalanced) add(Rules.PROXY) }
        for (i in 0 until tmplOut.length()) tmplOut.optJSONObject(i)?.let { o ->
            if (o.optString("tag") != Rules.PROXY) { outs.put(o); have += o.optString("tag") }
        }
        if (Rules.DIRECT !in have) { outs.put(JSONObject().put("tag", Rules.DIRECT).put("protocol", "freedom")); have += Rules.DIRECT }
        if (Rules.BLOCK !in have) { outs.put(JSONObject().put("tag", Rules.BLOCK).put("protocol", "blackhole")); have += Rules.BLOCK }

        // custom tags: a Subsplit group (its own servers) or the name of an own server
        val balancers = JSONArray(); val selectors = ArrayList<String>()
        val resolved = HashMap<String, Pair<String, Boolean>?>()       // tag → (name, is a balancer)
        if (proxyBalanced) {
            balancers.put(JSONObject().put("tag", Rules.PROXY).put("selector", JSONArray().put("${Rules.PROXY}#"))
                .put("strategy", JSONObject().put("type", "leastPing")))
            selectors += "${Rules.PROXY}#"; resolved[Rules.PROXY] = Rules.PROXY to true
        }
        fun resolve(tag: String): Pair<String, Boolean>? = resolved.getOrPut(tag) {
            if (tag in Rules.BUILTIN || tag in have) return@getOrPut tag to false
            val g = Group.byKey(tag)
            val members = if (g != null) all.filter { g in it.first.groups }.map { it.second }
                else all.filter { it.second.name == tag }.map { it.second }
            when {
                members.isEmpty() -> {
                    warn += Msg.t(if (g != null) "warn.tag_empty_group" else "warn.tag_unknown", tag)
                    null
                }
                members.size == 1 -> { outs.put(JSONObject(members[0].outbound.toString()).put("tag", tag)); have += tag; tag to false }
                else -> {
                    members.forEachIndexed { i, m -> outs.put(JSONObject(m.outbound.toString()).put("tag", "$tag#${i + 1}")) }
                    balancers.put(JSONObject().put("tag", tag).put("selector", JSONArray().put("$tag#"))
                        .put("strategy", JSONObject().put("type", "leastPing")))
                    selectors += "$tag#"; tag to true
                }
            }
        }
        fun target(rule: JSONObject, tag: String) {
            val r = resolve(tag)
            rule.remove("outboundTag"); rule.remove("balancerTag")
            val rr = r ?: resolve(Rules.PROXY)!!
            if (rr.second) rule.put("balancerTag", rr.first) else rule.put("outboundTag", rr.first)
        }

        val userRules = ArrayList<JSONObject>()
        for (r in set.rules) {
            if (!r.enabled) continue
            if (!r.hasMatcher) { warn += Msg.t("warn.rule_no_matcher", r.remarks); continue }
            val o = JSONObject()
            if (r.domain.isNotEmpty()) o.put("domain", JSONArray(r.domain))
            if (r.ip.isNotEmpty()) o.put("ip", JSONArray(r.ip.map { GEOIP_EXT[it] ?: it }))
            if (r.port.isNotBlank()) o.put("port", r.port)
            if (r.network.isNotBlank()) o.put("network", r.network)
            if (r.protocol.isNotEmpty()) o.put("protocol", JSONArray(r.protocol))
            if (r.process.isNotEmpty()) o.put("process", JSONArray(r.process))
            target(o, r.outboundTag)
            userRules += o
        }

        val routing = c.optJSONObject("routing") ?: JSONObject().also { c.put("routing", it) }
        val tmplRules = routing.optJSONArray("rules") ?: JSONArray()
        val rules = JSONArray()
        var inserted = false; var dnsRouted = false
        for (i in 0 until tmplRules.length()) {
            val r = tmplRules.optJSONObject(i) ?: continue
            if (isMarker(r)) { if (!inserted) { userRules.forEach { rules.put(it) }; inserted = true }; continue }
            val ib = r.optJSONArray("inboundTag")
            if (ib != null && (0 until ib.length()).any { ib.optString(it) == DNS_TAG }) dnsRouted = true
            // points at a balancer/outbound our config does not have (e.g. a v2rayNG policy group)
            val bt = r.optString("balancerTag"); val ot = r.optString("outboundTag")
            if (bt.isNotEmpty() || (ot.isNotEmpty() && ot !in have)) target(r, if (bt.isNotEmpty()) bt else ot)
            rules.put(r)
        }
        if (!inserted) userRules.forEach { rules.put(it) }
        val fin = set.finalOutbound.trim()
        if (!dnsRouted) rules.put(JSONObject().put("inboundTag", JSONArray().put(DNS_TAG)).also { target(it, fin.ifEmpty { Rules.PROXY }) })
        // Xray defaults to the first outbound; a balancer needs an explicit rule
        if ((fin.isNotEmpty() && fin != Rules.PROXY) || proxyBalanced)
            rules.put(JSONObject().put("network", "tcp,udp").also { target(it, fin.ifEmpty { Rules.PROXY }) })
        routing.put("rules", rules)
        if (balancers.length() > 0) {
            routing.put("balancers", balancers)
            c.put("observatory", JSONObject().put("subjectSelector", JSONArray(selectors)).put("probeUrl", PROBE_URL)
                .put("probeInterval", "3m").put("enableConcurrency", true))
        } else routing.remove("balancers")
        c.put("outbounds", outs)
        if (!c.has("inbounds")) c.put("inbounds", JSONArray())
        return c
    }
}
