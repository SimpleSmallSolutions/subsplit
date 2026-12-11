package com.samas.subsplit.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class LinksTest {
    private val u = "11111111-2222-3333-4444-555555555555"
    private val vmJson = """{"v":"2","ps":"vm ws","add":"vm.example.com","port":"443","id":"$u","aid":"0","scy":"auto","net":"ws","type":"none","host":"cdn.example.com","path":"/ws","tls":"tls","sni":"cdn.example.com","fp":"chrome"}"""
    private val good = listOf(
        "vless://$u@1.2.3.4:443?type=tcp&security=reality&sni=www.microsoft.com&fp=chrome&pbk=VXIZBTgg-fD7X7WlVvj8Ow7ZF7NsEHIC0v8vY0UQpT8&sid=ca7c269c45e6050b&flow=xtls-rprx-vision#reality%20tcp",
        "vless://$u@ex.com:443?type=xhttp&security=tls&sni=ex.com&fp=chrome&alpn=h2,http/1.1&path=%2Fxh&mode=auto&extra=%7B%22xPaddingBytes%22%3A%22100-1000%22%7D#xhttp",
        "vless://$u@ex.com:443?type=grpc&security=tls&sni=ex.com&serviceName=gsvc&mode=multi#grpc",
        "vless://$u@[2001:db8::1]:8443?type=ws&security=tls&sni=ex.com&path=%2Fws&host=ex.com#v6 ws",
        "vless://$u@ex.com:443/?type=httpupgrade&security=tls&path=%2Fhu&host=ex.com#🇩🇪 München [1]",
        "trojan://p%40ss@tr.example.com:443?sni=tr.example.com&type=tcp#trojan",
        "ss://" + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("chacha20-ietf-poly1305:secret".toByteArray()) + "@ss.example.com:8388#ss",
        "ss://2022-blake3-aes-128-gcm:YWJjZGVmZ2hpamtsbW5vcA%3D%3D@ss2.example.com:8388#ss2022",
        "hysteria2://auth%3Atoken@hy.example.com:443?sni=hy.example.com#hy2",
        "vmess://" + java.util.Base64.getEncoder().encodeToString(vmJson.toByteArray()),
    )
    private val bad = listOf(
        "vless://x@ex.com:443?type=kcp#kcp",
        "hysteria2://a@h.com:443?obfs=salamander&obfs-password=x#obfs",
        "ss://YWVzOnBhc3M@h.com:1?plugin=obfs-local#plug",
        "vless://x@ex.com:443?security=tls&allowInsecure=1#insecure",
    )

    @Test fun roundTrip() {
        for (l in good) {
            val p = Links.parse(l)
            val l2 = Links.outboundToLink(p.outbound, p.name)
            val p2 = Links.parse(l2)
            assertEquals("outbound for $l", p.outbound.toString(), p2.outbound.toString())
            assertEquals(p.name, p2.name)
        }
    }

    @Test fun unsupported() {
        for (l in bad) assertTrue(l, runCatching { Links.parse(l) }.exceptionOrNull() is Unsupported)
    }

    @Test fun cryptLinksGetTheirOwnMessage() {
        // happ://crypt* and v2raytun://crypt* carry an encrypted blob only the issuing app can open:
        // they must get the dedicated message, not the generic "unsupported scheme"
        for (scheme in listOf("happ", "v2raytun")) {
            val e = runCatching { Links.parse("$scheme://crypt4/payload") }.exceptionOrNull()
            assertTrue(scheme, e is Unsupported)
            val msg = e!!.message.orEmpty()
            assertEquals(Msg.t("unsup.crypt", scheme), msg)
            assertTrue("$scheme: $msg", msg != "unsup.crypt")   // the key exists in the language files
        }
        // a non-crypt link on the same schemes still gets the generic scheme message
        val e = runCatching { Links.parse("happ://profile/1") }.exceptionOrNull()
        assertTrue("$e", e is Unsupported)
        assertEquals(Msg.t("unsup.scheme", "happ"), e!!.message)
    }

    @Test fun xhttpExtraTolerant() {
        val base = "vless://$u@ex.com:443?type=xhttp&security=tls&sni=ex.com&path=%2Fx&mode=auto"
        // double encoding
        val dbl = Links.parse("$base&extra=%257B%2522xPaddingBytes%2522%253A%2522100-1000%2522%257D#d")
        assertEquals("100-1000", dbl.outbound.getJSONObject("streamSettings").getJSONObject("xhttpSettings").getJSONObject("extra").getString("xPaddingBytes"))
        assertTrue(dbl.warnings.isEmpty())
        // garbage: the server is kept, extra is dropped with a warning
        val bad = Links.parse("$base&extra=%7Bnot%20json#b")
        assertTrue(!bad.outbound.getJSONObject("streamSettings").getJSONObject("xhttpSettings").has("extra"))
        assertEquals(1, bad.warnings.size)
        // extra=null gives no warnings
        assertTrue(Links.parse("$base&extra=null#n").warnings.isEmpty())
    }

    @Test fun emojiName() {
        assertEquals("🇩🇪 München [1]", Links.parse(good[4]).name)
        assertEquals("🇬🇪", Links.flag("GE"))
    }

    @Test fun cidr() {
        val cs = CidrSet(sequenceOf("10.0.0.0/8", "10.1.0.0/16", "192.168.1.0/24", "2a00:1450::/32", "# comment", ""))
        assertTrue("10.200.3.4" in cs); assertTrue("192.168.1.255" in cs); assertTrue("2a00:1450:4001::1" in cs)
        assertTrue("192.168.2.1" !in cs); assertTrue("11.0.0.1" !in cs)
        assertEquals(4, cs.size)
    }

    /** Cross-check with the Python version: FIXTURES=a file of {link, outbound} pairs from subsplit.py */
    @Test fun matchesPython() {
        val path = System.getProperty("fixtures").orEmpty()
        assumeTrue(path.isNotEmpty())
        var n = 0
        File(path).forEachLine { line ->
            val j = JSONObject(line)
            val k = Links.parse(j.getString("link")).outbound
            assertTrue("differs from Python for #$n", similar(JSONObject(j.getJSONObject("outbound").toString()), k))
            n++
        }
        println("cross-checked with Python: $n links")
    }

    private fun similar(a: Any?, b: Any?): Boolean = when {
        a is JSONObject && b is JSONObject -> a.keySet() == b.keySet() && a.keySet().all { similar(a.get(it), b.get(it)) }
        a is org.json.JSONArray && b is org.json.JSONArray -> a.length() == b.length() && (0 until a.length()).all { similar(a.get(it), b.get(it)) }
        a is Number && b is Number -> a.toLong() == b.toLong()
        else -> a == b
    }
}
