package com.samas.subsplit.core

const val DEFAULT_UA = "v2rayNG/1.10.30"
/** IP-check services (the second measurement: what "checkers" and banks see). */
val DEFAULT_GEO_URLS = listOf("https://ipinfo.io/json", "https://api.ip.sb/geoip", "https://ipwho.is/")
/** Cloudflare trace on ordinary sites: it decides the exit country. */
val DEFAULT_EXIT_URLS = listOf("https://www.cloudflare.com/cdn-cgi/trace", "https://chatgpt.com/cdn-cgi/trace")
const val DEFAULT_ENTRY_CIDR_URL = "https://raw.githubusercontent.com/Loyalsoldier/geoip/release/text/{cc}.txt"
const val LEGACY_DEFAULT_ENTRY_CIDR_URL = "https://raw.githubusercontent.com/Loyalsoldier/geoip/release/text/ru.txt"

/** Protocols for the filter: the key is the link scheme, same as in the deduplication key. */
val PROTOCOLS = linkedMapOf("vless" to "VLESS", "trojan" to "Trojan", "vmess" to "VMess", "ss" to "Shadowsocks", "hysteria2" to "Hysteria2")

/**
 * An output list (subscription): the fixed ru / world / bridge and up to three per-country lists
 * (the key is the lower-case country code: ge, kz, …). Equality is by key.
 */
class Group private constructor(val key: String, private val titleKey: String, private val titleArg: String? = null) {
    /** Title in the current [Msg.lang]: resolved on every read, so it follows a language switch. */
    val title: String get() = if (titleArg == null) Msg.t(titleKey) else Msg.t(titleKey, titleArg)
    fun title(homeCountry: String): String = when (key) {
        "ru" -> Msg.t("group.home_ru", countryLabel(homeCountry))
        "world" -> Msg.t("group.home_world", countryLabel(homeCountry))
        "bridge" -> Msg.t("group.home_bridge", countryLabel(homeCountry))
        else -> title
    }
    val file: String get() = "$key.txt"
    /** The same list as Custom profiles with the rules baked in. */
    val routedFile: String get() = "$key-r.txt"
    override fun equals(other: Any?) = other is Group && other.key == key
    override fun hashCode() = key.hashCode()
    override fun toString() = key

    companion object {
        val RU = Group("ru", "group.ru")
        val WORLD = Group("world", "group.world")
        val BRIDGE = Group("bridge", "group.bridge")
        /** Own servers served as Custom profiles with the rules baked in (routed.txt, JSON). */
        val ROUTED = Group("routed", "group.routed")
        private val CC = Regex("[A-Za-z]{2}")

        fun country(cc: String): Group = cc.uppercase().let {
            Group(if (it == "RU") "country-ru" else it.lowercase(), "group.country", countryLabel(it))
        }

        fun byKey(k: String): Group? = when (k) {
            "ru" -> RU; "world" -> WORLD; "bridge" -> BRIDGE; "routed" -> ROUTED
            "country-ru" -> country("RU")
            else -> if (CC.matches(k)) country(k) else null
        }

        /** Lists under the current settings: ru, world, countries 1–3, bridge. */
        fun all(cfg: EngineConfig): List<Group> = listOf(RU, WORLD) + cfg.countryLists().map(::country) + BRIDGE

        /** Where an own server can be added: every list plus the routed group. */
        fun forStatics(cfg: EngineConfig): List<Group> = all(cfg) + ROUTED

        fun isValidCountry(cc: String) = CC.matches(cc)

        private fun countryLabel(cc: String): String = "${Links.flag(cc)} ${cc.uppercase()}"
    }
}

data class Source(
    val name: String,
    val url: String,
    val userAgent: String = DEFAULT_UA,
    val enabled: Boolean = true,
    /** Pasted content (base64 / links / JSON) instead of downloading from url. */
    val content: String? = null,
    val sendHwid: Boolean = false,
    val hwid: String = "",
) {
    fun requestHeaders(deviceInfo: Map<String, String> = emptyMap()): Map<String, String> {
        if (!sendHwid || hwid.isBlank()) return emptyMap()
        require(hwid.all { it.code in 33..126 } && hwid.length <= 256) { "Invalid HWID" }
        return deviceInfo + mapOf(
            "x-hwid" to hwid, "X-Device-ID" to hwid,
            "x-device-os" to "Android",
            "x-client" to userAgent.substringBefore('/'),
            "x-app-version" to userAgent.substringAfter('/', "").substringBefore('/').substringBefore(' '),
            "x-device-locale" to java.util.Locale.getDefault().toLanguageTag(),
        )
    }
}

/** An own server: added to the chosen groups without checking. */
data class StaticEntry(
    val link: String,
    val groups: Set<Group> = setOf(Group.WORLD),     // countries are bound to the code, not to the field number
    val enabled: Boolean = true,
)

data class EngineConfig(
    val nameTemplate: String = "{flag} {cc}{split} | {name} | {source}",
    val homeCountry: String = "RU",
    /** Up to three countries, each gets its own list (a subset of world). Empty fields are ignored. */
    val subsetCountries: List<String> = listOf("GE"),
    val keepPreviousIfEmpty: Boolean = true,
    val basePort: Int = 20000,
    val workers: Int = 24,
    val probeTimeoutSec: Int = 10,
    val fetchTimeoutSec: Int = 30,
    val geoUrls: List<String> = DEFAULT_GEO_URLS,
    val exitUrls: List<String> = DEFAULT_EXIT_URLS,
    val entryCidrUrl: String = DEFAULT_ENTRY_CIDR_URL,
    /** Exclude servers of these protocols (keys from [PROTOCOLS]). Own servers are not filtered. */
    val excludeProtocols: Set<String> = emptySet(),
    /** Routing rule sets (rules are in the v2rayNG format). */
    val ruleSets: List<RuleSet> = emptyList(),
    /** Rule set id for [Group.ROUTED]; empty means routed.txt is not created. */
    val routedRuleSetId: String = "",
    /** Add one least-ping profile to routed.txt when at least two own servers are available. */
    val routedCombinedProfile: Boolean = false,
    /** Rule sets for ordinary lists: list key (ge, world, ru, bridge…) → set id; produces <key>-r.txt. */
    val listRuleSets: Map<String, String> = emptyMap(),
    /** Xray config template for routed profiles; empty means the built-in one. */
    val routedTemplate: String = "",
) {
    fun homeCode(): String = homeCountry.trim().uppercase().takeIf { Group.isValidCountry(it) } ?: "RU"

    /** Country codes for the separate lists: valid, not the home country, no repeats, at most three. */
    fun countryLists(): List<String> = subsetCountries.map { it.trim().uppercase() }
        .filter { Group.isValidCountry(it) && it != homeCode() }.distinct().take(3)
}

/** Result for one server (own entries included). */
data class ServerResult(
    val source: String,
    val name: String,
    val link: String,
    val country: String? = null,
    val exitIp: String? = null,
    val ms: Int? = null,
    val entryIp: String? = null,
    val entryHome: Boolean? = null,
    val error: String? = null,
    val isStatic: Boolean = false,
    /** What the IP-check services reported (can differ when the server routes traffic split by destination). */
    val checkerCountry: String? = null,
    val checkerIp: String? = null,
) {
    /** Kept as a source-compatible alias; this now means entry in the configured home country. */
    @Deprecated("Use entryHome")
    val entryRu: Boolean? get() = entryHome
    /** Sites and "checkers" see different countries: the server uses split routing. */
    val split: Boolean get() = country != null && checkerCountry != null && country != checkerCountry
}

data class RunResult(
    val startedAt: Long,
    val finishedAt: Long,
    val checked: Int,
    val working: Int,
    val groups: Map<Group, List<ServerResult>>,
    val all: List<ServerResult>,
    val filesWritten: Boolean,
    val error: String? = null,
    val homeCountry: String? = null,
)
