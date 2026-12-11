package com.samas.subsplit.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Base64

/** A format/parameter that is unsupported on purpose: the server is skipped with an explanation. */
class Unsupported(msg: String) : Exception(msg)

data class ParsedLink(
    val name: String,
    val outbound: JSONObject,
    val key: String,
    val host: String,
    val port: Int,
    /** Non-fatal problems (e.g. an unparsable xhttp extra: checked without it, as v2rayNG does). */
    val warnings: List<String> = emptyList(),
)

object Links {
    private val SCHEMES = setOf("vless", "trojan", "vmess", "ss", "hysteria2", "hy2")

    // ------------------------------------------------------------ utilities

    fun b64d(s: String): ByteArray {
        var t = s.filterNot { it.isWhitespace() }.replace('-', '+').replace('_', '/')
        t += "=".repeat((4 - t.length % 4) % 4)
        return Base64.getDecoder().decode(t)
    }

    fun b64e(b: ByteArray): String = Base64.getEncoder().encodeToString(b)

    /** Decodes %XX only ('+' stays a plus, as a URI requires). */
    fun pctDecode(s: String): String {
        if ('%' !in s) return s
        val out = ByteArrayOutputStream()
        val run = StringBuilder()                       // ordinary characters are collected as is (an emoji is 2 chars)
        fun flush() {
            if (run.isNotEmpty()) { out.write(run.toString().toByteArray(Charsets.UTF_8)); run.setLength(0) }
        }
        var i = 0
        while (i < s.length) {
            if (s[i] == '%' && i + 2 < s.length &&
                s.substring(i + 1, i + 3).all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
            ) {
                flush(); out.write(s.substring(i + 1, i + 3).toInt(16)); i += 3
            } else {
                run.append(s[i]); i++
            }
        }
        flush()
        return out.toString(Charsets.UTF_8.name())
    }

    /** Like Python quote(s, safe=""): everything except A-Za-z0-9-._~ becomes %XX. */
    fun pctEncode(s: String): String {
        val sb = StringBuilder()
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xff
            val ch = c.toChar()
            if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch in "-._~") sb.append(ch)
            else sb.append('%').append("%02X".format(c))
        }
        return sb.toString()
    }

    fun flag(cc: String): String =
        if (cc.length == 2 && cc.all { it in 'A'..'Z' })
            String(Character.toChars(0x1F1E6 + (cc[0] - 'A'))) + String(Character.toChars(0x1F1E6 + (cc[1] - 'A')))
        else cc

    private fun fmtHost(h: String) = if (':' in h) "[$h]" else h

    /** Recursively removes null, "", [] and {}. */
    fun clean(v: Any?): Any? = when (v) {
        is JSONObject -> JSONObject().also { o ->
            for (k in v.keys()) {
                val c = clean(v.opt(k))
                if (!isEmpty(c)) o.put(k, c)
            }
        }
        is JSONArray -> JSONArray().also { a -> for (i in 0 until v.length()) a.put(clean(v.opt(i))) }
        else -> v
    }

    private fun isEmpty(v: Any?) = v == null || v == JSONObject.NULL || v == "" ||
        (v is JSONArray && v.length() == 0) || (v is JSONObject && v.length() == 0)

    private fun obj(vararg p: Pair<String, Any?>) = JSONObject().apply { p.forEach { (k, v) -> if (v != null) put(k, v) } }
    private fun arr(vararg v: Any?) = JSONArray().apply { v.forEach { put(it) } }
    private fun strArr(list: List<String>) = JSONArray().apply { list.forEach { put(it) } }

    // ------------------------------------------------- parsing a link

    private data class Url(
        val scheme: String, val user: String, val host: String, val port: Int,
        val q: Map<String, String>, val fragment: String,
    )

    private fun splitUrl(link: String): Url {
        val scheme = link.substringBefore("://").lowercase()
        val noFrag = link.substringBefore('#')
        val fragment = pctDecode(link.substringAfter('#', ""))
        val rest = noFrag.substringAfter("://")
        val authority = rest.substringBefore('?').substringBefore('/')
        val query = if ('?' in rest) rest.substringAfter('?') else ""
        val user = pctDecode(authority.substringBeforeLast('@', ""))
        val hp = authority.substringAfterLast('@')
        val host: String
        val portStr: String
        if (hp.startsWith("[")) {
            host = hp.substringAfter('[').substringBefore(']')
            portStr = hp.substringAfter("]:", "")
        } else {
            host = hp.substringBeforeLast(':')
            portStr = hp.substringAfterLast(':', "")
        }
        val port = portStr.toIntOrNull() ?: throw Unsupported(Msg.t("unsup.no_port"))
        if (host.isBlank()) throw Unsupported(Msg.t("unsup.no_host"))
        val q = LinkedHashMap<String, String>()
        if (query.isNotEmpty()) for (part in query.split('&')) {
            if (part.isEmpty()) continue
            q[pctDecode(part.substringBefore('='))] = pctDecode(part.substringAfter('=', ""))
        }
        return Url(scheme, user, host, port, q, fragment)
    }

    /** xhttp extra: JSON, sometimes encoded twice or with '+' instead of spaces. */
    private fun parseExtra(raw: String): JSONObject? {
        for (cand in listOf(raw, pctDecode(raw), raw.replace('+', ' '), pctDecode(raw).replace('+', ' '))) {
            try { return JSONObject(cand.trim()) } catch (_: Exception) { }
        }
        return null
    }

    private fun streamFromQuery(q: Map<String, String>, defaultSecurity: String, warn: MutableList<String>): JSONObject {
        var net = (q["type"]?.ifEmpty { null } ?: "tcp").lowercase()
        net = mapOf("raw" to "tcp", "splithttp" to "xhttp")[net] ?: net
        if (net !in setOf("tcp", "ws", "grpc", "httpupgrade", "xhttp")) throw Unsupported(Msg.t("unsup.transport", net))
        val s = obj("network" to net)
        val path = q["path"].orEmpty()
        val host = q["host"].orEmpty()
        when {
            net == "tcp" && q["headerType"] == "http" -> s.put("tcpSettings", obj("header" to obj(
                "type" to "http", "request" to obj(
                    "path" to arr(path.ifEmpty { "/" }),
                    "headers" to obj("Host" to if (host.isNotEmpty()) arr(host) else JSONArray())))))
            net == "ws" -> s.put("wsSettings", obj("path" to path.ifEmpty { "/" }, "host" to host))
            net == "httpupgrade" -> s.put("httpupgradeSettings", obj("path" to path.ifEmpty { "/" }, "host" to host))
            net == "grpc" -> s.put("grpcSettings", obj(
                "serviceName" to (q["serviceName"]?.ifEmpty { null } ?: path),
                "multiMode" to (q["mode"] == "multi"),
                "authority" to q["authority"].orEmpty()))
            net == "xhttp" -> {
                val xs = obj("path" to path.ifEmpty { "/" }, "host" to host, "mode" to (q["mode"]?.ifEmpty { null } ?: "auto"))
                // extra=null / {} shows up in public lists and simply means "no extra"
                q["extra"]?.trim()?.takeIf { it.isNotEmpty() && it != "null" && it != "{}" }?.let {
                    val ex = parseExtra(it)
                    // as v2rayNG does: an unparsable extra is dropped and the server is checked without it
                    if (ex != null) xs.put("extra", ex) else warn += Msg.t("warn.xhttp_extra", it.take(60))
                }
                s.put("xhttpSettings", xs)
            }
        }
        when (val sec = (q["security"]?.ifEmpty { null } ?: defaultSecurity).lowercase()) {
            "tls" -> {
                if (q["allowInsecure"] in setOf("1", "true") || q["insecure"] in setOf("1", "true"))
                    throw Unsupported(Msg.t("unsup.tls_insecure"))
                s.put("security", "tls")
                s.put("tlsSettings", obj(
                    "serverName" to (q["sni"]?.ifEmpty { null } ?: q["peer"].orEmpty()),
                    "fingerprint" to q["fp"].orEmpty(),
                    "alpn" to strArr(q["alpn"].orEmpty().split(',').filter { it.isNotEmpty() })))
            }
            "reality" -> {
                val pbk = q["pbk"]?.ifEmpty { null } ?: throw Unsupported(Msg.t("unsup.reality_no_pbk"))
                s.put("security", "reality")
                s.put("realitySettings", obj(
                    "serverName" to q["sni"].orEmpty(), "fingerprint" to (q["fp"]?.ifEmpty { null } ?: "chrome"),
                    "publicKey" to pbk, "shortId" to q["sid"].orEmpty(), "spiderX" to q["spx"].orEmpty(),
                    "mldsa65Verify" to q["pqv"].orEmpty()))
            }
            "none" -> Unit
            else -> throw Unsupported("security $sec")
        }
        return s
    }

    private fun parseVmess(link: String): ParsedLink {
        val warn = mutableListOf<String>()
        val j = JSONObject(String(b64d(link.removePrefix("vmess://").substringBefore('#')), Charsets.UTF_8))
        val host = j.getString("add")
        val port = j.get("port").toString().toInt()
        val net = j.optString("net").ifEmpty { "tcp" }
        val q = mutableMapOf(
            "type" to net, "security" to j.optString("tls").ifEmpty { "none" }, "sni" to j.optString("sni"),
            "fp" to j.optString("fp"), "alpn" to j.optString("alpn"), "path" to j.optString("path"),
            "host" to j.optString("host"), "headerType" to j.optString("type"))
        if (net == "grpc") {
            q["serviceName"] = j.optString("path"); q["mode"] = if (j.optString("type") == "multi") "multi" else "gun"
        }
        val id = j.getString("id")
        val ob = obj("protocol" to "vmess",
            "settings" to obj("vnext" to arr(obj("address" to host, "port" to port, "users" to arr(obj(
                "id" to id, "alterId" to (j.optString("aid").toIntOrNull() ?: 0),
                "security" to j.optString("scy").ifEmpty { "auto" }))))),
            "streamSettings" to streamFromQuery(q, "none", warn))
        return ParsedLink(j.optString("ps"), clean(ob) as JSONObject,
            listOf("vmess", host.lowercase(), port, id, net, q["path"]).joinToString("|"), host, port, warn)
    }

    /** Link → Xray outbound. */
    fun parse(linkIn: String): ParsedLink {
        var link = linkIn.trim()
        val scheme = link.substringBefore("://").lowercase()
        // happ://crypt* and v2raytun://crypt* carry an encrypted blob that only the issuing app can
        // open; say so instead of the generic "unsupported scheme" and point at a regular link
        if (scheme in setOf("happ", "v2raytun") &&
            link.substringAfter("://", "").substringBefore('/').startsWith("crypt"))
            throw Unsupported(Msg.t("unsup.crypt", scheme))
        if (scheme !in SCHEMES) throw Unsupported(Msg.t("unsup.scheme", scheme))
        if (scheme == "vmess") return parseVmess(link)
        if (scheme == "ss" && '@' !in link.substringBefore('#')) {          // ss://BASE64(everything)#name
            val body = link.removePrefix("ss://").substringBefore('#').substringBefore('?')
            val frag = link.substringAfter('#', "")
            link = "ss://" + String(b64d(body), Charsets.UTF_8) + if (frag.isNotEmpty()) "#$frag" else ""
        }
        val u = splitUrl(link)
        val q = u.q
        val warn = mutableListOf<String>()
        val ob: JSONObject = when (scheme) {
            "vless" -> obj("protocol" to "vless",
                "settings" to obj("vnext" to arr(obj("address" to u.host, "port" to u.port, "users" to arr(obj(
                    "id" to u.user, "encryption" to (q["encryption"]?.ifEmpty { null } ?: "none"),
                    "flow" to q["flow"].orEmpty()))))),
                "streamSettings" to streamFromQuery(q, "none", warn))
            "trojan" -> obj("protocol" to "trojan",
                "settings" to obj("servers" to arr(obj("address" to u.host, "port" to u.port, "password" to u.user))),
                "streamSettings" to streamFromQuery(q, "tls", warn))
            "ss" -> {
                if (!q["plugin"].isNullOrEmpty()) throw Unsupported(Msg.t("unsup.ss_plugin"))
                val ui = if (':' in u.user) u.user else String(b64d(u.user), Charsets.UTF_8)
                obj("protocol" to "shadowsocks", "settings" to obj("servers" to arr(obj(
                    "address" to u.host, "port" to u.port,
                    "method" to ui.substringBefore(':'), "password" to ui.substringAfter(':')))))
            }
            else -> {                                                          // hysteria2 / hy2
                if (!q["obfs"].isNullOrEmpty()) throw Unsupported(Msg.t("unsup.hy2_obfs"))
                if (q["insecure"] in setOf("1", "true")) throw Unsupported(Msg.t("unsup.hy2_insecure"))
                obj("protocol" to "hysteria",
                    "settings" to obj("address" to u.host, "port" to u.port, "version" to 2),
                    "streamSettings" to obj("network" to "hysteria",
                        "hysteriaSettings" to obj("version" to 2, "auth" to u.user),
                        "security" to "tls",
                        "tlsSettings" to obj("serverName" to q["sni"].orEmpty(),
                            "alpn" to strArr((q["alpn"]?.ifEmpty { null } ?: "h3").split(',').filter { it.isNotEmpty() }))))
            }
        }
        val key = listOf(scheme.replace("hy2", "hysteria2"), u.host.lowercase(), u.port, u.user,
            q["type"].orEmpty(), q["path"].orEmpty(), q["sni"].orEmpty()).joinToString("|")
        return ParsedLink(u.fragment, clean(ob) as JSONObject, key, u.host, u.port, warn)
    }

    // ------------------------------------------------- outbound → link

    private class Srv(val host: String?, val port: Int?, val fields: JSONObject)

    private fun first(settings: JSONObject, key: String): Srv {
        val lst = settings.optJSONArray(key)
        if (lst != null && lst.length() > 0) {
            val srv = lst.getJSONObject(0)
            val merged = JSONObject(srv.toString())
            srv.optJSONArray("users")?.optJSONObject(0)?.let { u -> for (k in u.keys()) merged.put(k, u.get(k)) }
            return Srv(srv.optString("address"), srv.optInt("port"), merged)
        }
        return Srv(settings.optString("address"), settings.optInt("port"), settings)
    }

    private fun queryFromStream(ss: JSONObject): LinkedHashMap<String, String> {
        if (ss.optJSONObject("sockopt")?.optString("dialerProxy").orEmpty().isNotEmpty())
            throw Unsupported(Msg.t("unsup.dialer_proxy"))
        var net = ss.optString("network").ifEmpty { "tcp" }
        net = mapOf("raw" to "tcp", "splithttp" to "xhttp")[net] ?: net
        val r = linkedMapOf("type" to net)
        when (net) {
            "tcp" -> {
                val hdr = (ss.optJSONObject("tcpSettings") ?: ss.optJSONObject("rawSettings"))?.optJSONObject("header")
                if (hdr?.optString("type") == "http") {
                    val req = hdr.optJSONObject("request") ?: JSONObject()
                    r["headerType"] = "http"
                    r["path"] = req.optJSONArray("path")?.optString(0)?.ifEmpty { null } ?: "/"
                    r["host"] = req.optJSONObject("headers")?.optJSONArray("Host")?.optString(0).orEmpty()
                }
            }
            "ws", "httpupgrade" -> {
                val w = ss.optJSONObject("${net}Settings") ?: JSONObject()
                r["path"] = w.optString("path")
                r["host"] = w.optString("host").ifEmpty { w.optJSONObject("headers")?.optString("Host").orEmpty() }
            }
            "grpc" -> {
                val g = ss.optJSONObject("grpcSettings") ?: JSONObject()
                r["serviceName"] = g.optString("serviceName")
                r["mode"] = if (g.optBoolean("multiMode")) "multi" else "gun"
                r["authority"] = g.optString("authority")
            }
            "xhttp" -> {
                val x = ss.optJSONObject("xhttpSettings") ?: ss.optJSONObject("splithttpSettings") ?: JSONObject()
                r["path"] = x.optString("path"); r["host"] = x.optString("host"); r["mode"] = x.optString("mode")
                x.optJSONObject("extra")?.let { r["extra"] = it.toString() }
            }
            else -> throw Unsupported(Msg.t("unsup.transport", net))
        }
        when (val sec = ss.optString("security").ifEmpty { "none" }) {
            "tls" -> {
                val t = ss.optJSONObject("tlsSettings") ?: JSONObject()
                if (t.optBoolean("allowInsecure")) throw Unsupported(Msg.t("unsup.tls_insecure"))
                r["security"] = "tls"; r["sni"] = t.optString("serverName"); r["fp"] = t.optString("fingerprint")
                r["alpn"] = t.optJSONArray("alpn")?.let { a -> (0 until a.length()).joinToString(",") { a.getString(it) } }.orEmpty()
            }
            "reality" -> {
                val x = ss.optJSONObject("realitySettings") ?: JSONObject()
                r["security"] = "reality"; r["sni"] = x.optString("serverName"); r["fp"] = x.optString("fingerprint")
                r["pbk"] = x.optString("publicKey").ifEmpty { x.optString("password") }
                r["sid"] = x.optString("shortId"); r["spx"] = x.optString("spiderX"); r["pqv"] = x.optString("mldsa65Verify")
            }
            "none" -> r["security"] = "none"
            else -> throw Unsupported("security $sec")
        }
        r.entries.removeAll { it.value.isEmpty() }
        return r
    }

    private fun enc(m: Map<String, String>) = m.entries.joinToString("&") { "${pctEncode(it.key)}=${pctEncode(it.value)}" }

    fun outboundToLink(ob: JSONObject, name: String): String {
        val p = ob.optString("protocol")
        val st = ob.optJSONObject("settings") ?: JSONObject()
        val ss = ob.optJSONObject("streamSettings") ?: JSONObject()
        val frag = "#" + pctEncode(name)
        return when (p) {
            "vless" -> {
                val s = first(st, "vnext")
                val r = queryFromStream(ss)
                r["encryption"] = s.fields.optString("encryption").ifEmpty { "none" }
                s.fields.optString("flow").takeIf { it.isNotEmpty() }?.let { r["flow"] = it }
                "vless://${pctEncode(s.fields.getString("id"))}@${fmtHost(s.host!!)}:${s.port}?${enc(r)}$frag"
            }
            "trojan" -> {
                val s = first(st, "servers")
                "trojan://${pctEncode(s.fields.getString("password"))}@${fmtHost(s.host!!)}:${s.port}?${enc(queryFromStream(ss))}$frag"
            }
            "shadowsocks" -> {
                val s = first(st, "servers")
                if (ss.optString("network").ifEmpty { "tcp" } !in setOf("tcp", "raw")) throw Unsupported(Msg.t("unsup.ss_transport"))
                val ui = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString("${s.fields.getString("method")}:${s.fields.getString("password")}".toByteArray())
                "ss://$ui@${fmtHost(s.host!!)}:${s.port}$frag"
            }
            "vmess" -> {
                val s = first(st, "vnext")
                val r = queryFromStream(ss)
                val type = r["headerType"] ?: if (r["type"] == "grpc" && r["mode"] == "multi") "multi" else "none"
                val j = obj("v" to "2", "ps" to name, "add" to s.host, "port" to s.port.toString(),
                    "id" to s.fields.getString("id"), "aid" to s.fields.optInt("alterId", 0).toString(),
                    "scy" to s.fields.optString("security").ifEmpty { "auto" }, "net" to r["type"], "type" to type,
                    "host" to r["host"].orEmpty(), "path" to (r["serviceName"] ?: r["path"].orEmpty()),
                    "tls" to (if (r["security"] == "none") "" else r["security"].orEmpty()),
                    "sni" to r["sni"].orEmpty(), "alpn" to r["alpn"].orEmpty(), "fp" to r["fp"].orEmpty())
                "vmess://" + b64e(j.toString().toByteArray(Charsets.UTF_8))
            }
            "hysteria", "hysteria2" -> {
                if (st.optInt("version", 2) != 2) throw Unsupported("hysteria v1")
                var h = st.optString("address"); var port = st.optInt("port")
                if (h.isEmpty()) st.optJSONArray("servers")?.optJSONObject(0)?.let { h = it.optString("address"); port = it.optInt("port") }
                val auth = ss.optJSONObject("hysteriaSettings")?.optString("auth")?.ifEmpty { null } ?: st.optString("password")
                val t = ss.optJSONObject("tlsSettings") ?: JSONObject()
                if (t.optBoolean("allowInsecure")) throw Unsupported(Msg.t("unsup.hy2_insecure"))
                val r = linkedMapOf("sni" to t.optString("serverName"),
                    "alpn" to (t.optJSONArray("alpn")?.let { a -> (0 until a.length()).joinToString(",") { a.getString(it) } }.orEmpty()))
                r.entries.removeAll { it.value.isEmpty() }
                "hysteria2://${pctEncode(auth)}@${fmtHost(h)}:$port?${enc(r)}$frag"
            }
            else -> throw Unsupported(Msg.t("unsup.protocol", p))
        }
    }

    /** Parses a subscription response: base64/text with links, or JSON with full Xray configs. */
    fun fromPayload(text: String, warn: (String) -> Unit = {}): List<String> {
        var t = text.trim().removePrefix("﻿")
        if (t.isEmpty()) return emptyList()
        if (t[0] == '[' || t[0] == '{') return fromJson(t, warn)
        if (t.startsWith("proxies:") || t.startsWith("port:") || t.startsWith("mixed-port:") ||
            t.startsWith("log-level:") || "\nproxies:" in t
        ) throw Unsupported(Msg.t("unsup.clash"))
        if ("://" !in t) t = String(b64d(t), Charsets.UTF_8)
        return t.lines().map { it.trim() }.filter { "://" in it }
    }

    private fun fromJson(t: String, warn: (String) -> Unit): List<String> {
        val configs: List<JSONObject> = if (t.startsWith("[")) {
            val a = JSONArray(t); (0 until a.length()).mapNotNull { a.optJSONObject(it) }
        } else listOf(JSONObject(t))
        val out = mutableListOf<String>()
        for (c in configs) {
            val obs: List<JSONObject> = c.optJSONArray("outbounds")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }
                ?: listOf(c)
            val ob = obs.firstOrNull { it.optString("tag") == "proxy" }
                ?: obs.firstOrNull { it.optString("protocol") !in setOf("freedom", "blackhole", "dns") } ?: continue
            val name = c.optString("remarks").ifEmpty { ob.optString("tag") }
            if (ob.has("proxySettings")) { warn(Msg.t("warn.skip", name, Msg.t("unsup.proxy_settings"))); continue }
            try { out += outboundToLink(ob, name) } catch (e: Unsupported) { warn(Msg.t("warn.skip", name, e.message)) }
        }
        return out
    }

    fun nameOf(link: String): String = try { parse(link).name } catch (e: Exception) { pctDecode(link.substringAfter('#', "")) }

    fun relabel(link: String, name: String): String {
        if (link.startsWith("vmess://")) {
            val j = JSONObject(String(b64d(link.removePrefix("vmess://")), Charsets.UTF_8))
            j.put("ps", name)
            return "vmess://" + b64e(j.toString().toByteArray(Charsets.UTF_8))
        }
        return link.substringBefore('#') + "#" + pctEncode(name)
    }
}
