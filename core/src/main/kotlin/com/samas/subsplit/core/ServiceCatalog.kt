package com.samas.subsplit.core

/**
 * Ready-made service categories for routing rules. The geosite/geoip tags were checked against the
 * Chocolate4U/Iran-v2ray-rules geo files, which all Subsplit routing is designed for. Loyalsoldier and
 * runetfreedom have everything except the categories marked [Service.c4uOnly] (malware, phishing, cryptominers).
 */
object ServiceCatalog {
    const val GEO_SOURCE = "Chocolate4U/Iran-v2ray-rules"
    const val GEO_SOURCE_URL = "https://github.com/Chocolate4U/Iran-v2ray-rules"

    data class Service(
        val key: String, private val name: String, private val groupKey: String,
        val domain: List<String> = emptyList(), val ip: List<String> = emptyList(),
        val protocol: List<String> = emptyList(), val network: String = "", val port: String = "",
        /** The tags exist only in the Chocolate4U geo files. */
        val c4uOnly: Boolean = false,
    ) {
        /** Brand names stay as written; descriptive titles are translated through `svc.<key>`. */
        val title: String get() = Msg.opt("svc.$key") ?: name
        val group: String get() = Msg.t("svcgroup.$groupKey")
        /** A non-address condition (protocol, port): it cannot share a rule with domains, or the two would be AND-ed. */
        val solo: Boolean get() = protocol.isNotEmpty() || network.isNotEmpty() || port.isNotEmpty()
        fun toRule(tag: String = Rules.PROXY) = RuleItem(remarks = title, domain = domain, ip = ip, protocol = protocol,
            network = network, port = port, outboundTag = tag)
    }

    private fun g(vararg t: String) = t.map { "geosite:$it" }
    private fun s(group: String, key: String, title: String, vararg tags: String, ip: List<String> = emptyList(), c4u: Boolean = false) =
        Service(key, title, group, g(*tags), ip, c4uOnly = c4u)

    private const val PROTECT = "protect"; private const val AI = "ai"; private const val MEDIA = "media"
    private const val SOCIAL = "social"; private const val SERVICES = "services"
    private const val GAMES = "games"; private const val CRYPTO = "crypto"; private const val RU = "ru"; private const val NET = "net"

    val all: List<Service> = listOf(
        s(PROTECT, "ads", "Ads", "category-ads-all"),
        s(PROTECT, "malware", "Malware, phishing, miners", "malware", "phishing", "cryptominers", ip = listOf("geoip:malware", "geoip:phishing"), c4u = true),
        s(PROTECT, "telemetry", "Telemetry (general)", "category-telemetry"),
        Service("ms-telemetry", "Microsoft telemetry", PROTECT, domain = listOf("domain:telemetry.microsoft.com", "domain:events.data.microsoft.com",
            "domain:vortex.data.microsoft.com", "domain:settings-win.data.microsoft.com", "domain:watson.microsoft.com",
            "domain:watson.telemetry.microsoft.com", "domain:browser.events.data.msn.com")),
        s(PROTECT, "trackers", "Torrent trackers", "category-public-tracker"),
        Service("bittorrent", "BitTorrent protocol", PROTECT, protocol = listOf("bittorrent")),

        s(AI, "ai", "All AI services", "category-ai-!cn"),
        s(AI, "claude", "Claude (Anthropic)", "anthropic"),
        s(AI, "openai", "OpenAI / ChatGPT", "openai"),
        s(AI, "gemini", "Google Gemini", "google-gemini"),
        s(AI, "grok", "Grok (xAI)", "xai"),
        s(AI, "perplexity", "Perplexity", "perplexity"),
        s(AI, "deepseek", "DeepSeek", "deepseek"),
        s(AI, "copilot", "GitHub Copilot", "github-copilot"),
        s(AI, "cursor", "Cursor", "cursor"),
        s(AI, "huggingface", "Hugging Face", "huggingface"),

        s(MEDIA, "youtube", "YouTube", "youtube"),
        s(MEDIA, "netflix", "Netflix", "netflix"),
        s(MEDIA, "twitch", "Twitch", "twitch"),
        s(MEDIA, "disney", "Disney+", "disney"),
        s(MEDIA, "hbo", "HBO / Max", "hbo"),
        s(MEDIA, "primevideo", "Prime Video", "primevideo"),
        s(MEDIA, "spotify", "Spotify", "spotify"),
        s(MEDIA, "soundcloud", "SoundCloud", "soundcloud"),
        s(MEDIA, "apple-music", "Apple Music", "apple-music"),
        s(MEDIA, "kinopoisk", "Kinopoisk", "kinopoisk"),
        s(MEDIA, "rutube", "Rutube", "rutube"),

        s(SOCIAL, "telegram", "Telegram", "telegram", ip = listOf("geoip:telegram")),
        s(SOCIAL, "discord", "Discord", "discord"),
        s(SOCIAL, "whatsapp", "WhatsApp", "whatsapp"),
        s(SOCIAL, "signal", "Signal", "signal"),
        s(SOCIAL, "meta", "Meta: Facebook, Instagram, Threads", "meta"),
        s(SOCIAL, "twitter", "X (Twitter)", "twitter", ip = listOf("geoip:twitter")),
        s(SOCIAL, "tiktok", "TikTok", "tiktok"),
        s(SOCIAL, "reddit", "Reddit", "reddit"),
        s(SOCIAL, "linkedin", "LinkedIn", "linkedin"),
        s(SOCIAL, "viber", "Viber", "viber"),
        s(SOCIAL, "slack", "Slack", "slack"),
        s(SOCIAL, "zoom", "Zoom", "zoom"),
        s(SOCIAL, "vk", "VK", "vk"),
        s(SOCIAL, "ok", "Odnoklassniki", "ok"),

        s(SERVICES, "google", "Google", "google"),
        s(SERVICES, "microsoft", "Microsoft", "microsoft"),
        s(SERVICES, "apple", "Apple", "apple"),
        s(SERVICES, "amazon", "Amazon", "amazon"),
        s(SERVICES, "cloudflare", "Cloudflare", "cloudflare"),
        s(SERVICES, "github", "GitHub", "github"),
        s(SERVICES, "gitlab", "GitLab", "gitlab"),
        s(SERVICES, "docker", "Docker", "docker"),
        s(SERVICES, "jetbrains", "JetBrains", "jetbrains"),
        s(SERVICES, "notion", "Notion", "notion"),
        s(SERVICES, "dropbox", "Dropbox", "dropbox"),
        s(SERVICES, "wikipedia", "Wikipedia", "wikimedia"),
        s(SERVICES, "paypal", "PayPal", "paypal"),

        s(GAMES, "games", "All games", "category-games"),
        s(GAMES, "steam", "Steam", "steam"),
        s(GAMES, "epic", "Epic Games", "epicgames"),
        s(GAMES, "blizzard", "Blizzard", "blizzard"),
        s(GAMES, "riot", "Riot Games", "riot"),
        s(GAMES, "ea", "EA", "ea"),
        s(GAMES, "playstation", "PlayStation", "playstation"),
        s(GAMES, "xbox", "Xbox", "xbox"),
        s(GAMES, "nintendo", "Nintendo", "nintendo"),
        s(GAMES, "roblox", "Roblox", "roblox"),

        s(CRYPTO, "crypto", "All crypto services", "category-cryptocurrency"),
        s(CRYPTO, "binance", "Binance", "binance"),
        s(CRYPTO, "okx", "OKX", "okx"),
        s(CRYPTO, "bybit", "Bybit", "bybit"),
        s(CRYPTO, "kraken", "Kraken", "kraken"),
        s(CRYPTO, "kucoin", "KuCoin", "kucoin"),

        s(RU, "ru", "Russian sites and networks", "category-ru", ip = listOf("geoip:ru")),
        s(RU, "gov-ru", "Russian government sites", "category-gov-ru"),
        s(RU, "bank-ru", "Russian banks", "category-bank-ru"),
        s(RU, "yandex", "Yandex", "yandex"),
        s(RU, "mailru", "Mail.ru", "mailru"),
        s(RU, "ozon", "Ozon", "ozon"),
        s(RU, "wildberries", "Wildberries", "wildberries"),
        s(RU, "avito", "Avito", "avito"),
        s(RU, "sber", "Sber", "sberbank"),
        s(RU, "tbank", "T-Bank", "tbank-ru"),

        s(NET, "private", "Local network (LAN)", "private", ip = listOf("geoip:private")),
        s(NET, "ip-check", "IP and geolocation checks", "category-ip-geo-detect"),
        s(NET, "speedtest", "Speedtest", "category-speedtest"),
        s(NET, "vpn", "VPN services", "category-vpnservices"),
        s(NET, "tor", "Tor", "tor"),
        s(NET, "ntp", "NTP (time)", "category-ntp"),
        s(NET, "porn", "Adult sites (18+)", "category-porn"),
        Service("quic", "QUIC (UDP 443)", NET, network = "udp", port = "443"),
    )

    val groups: List<String> get() = all.map { it.group }.distinct()

    /**
     * Rules from the chosen services: address-based ones (domains, IPs) are merged into one rule,
     * each conditional one (protocol, port) becomes a rule of its own.
     */
    fun toRules(sel: List<Service>, tag: String = Rules.PROXY): List<RuleItem> {
        val addr = sel.filter { !it.solo }
        val merged = if (addr.isEmpty()) emptyList() else listOf(RuleItem(
            remarks = addr.joinToString(", ") { it.title }.let { if (it.length > 60) it.take(57) + "…" else it },
            domain = addr.flatMap { it.domain }.distinct(), ip = addr.flatMap { it.ip }.distinct(), outboundTag = tag))
        return merged + sel.filter { it.solo }.map { it.toRule(tag) }
    }
}
