package com.samas.subsplit.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {
    private val cfg = JSONObject()
        .put("serverPort", 18080)
        .put("sources", JSONArray("""["https://example.com/sub"]"""))

    @Test fun plainRoundTrip() {
        val text = Backup.pack(cfg, null)
        assertTrue(!Backup.isEncrypted(text))
        assertEquals(cfg.toString(), Backup.unpack(text, null).toString())
    }

    @Test fun encryptedRoundTrip() {
        val text = Backup.pack(cfg, "s3cret")
        assertTrue(Backup.isEncrypted(text))
        assertEquals(cfg.toString(), Backup.unpack(text, "s3cret").toString())
    }

    @Test fun wrongPassword() {
        val text = Backup.pack(cfg, "s3cret")
        assertTrue(runCatching { Backup.unpack(text, "nope") }.exceptionOrNull() is Backup.WrongPassword)
    }

    @Test fun needPassword() {
        val text = Backup.pack(cfg, "s3cret")
        assertTrue(runCatching { Backup.unpack(text, null) }.exceptionOrNull() is Backup.NeedPassword)
    }

    @Test fun tamperedDataIsRejected() {
        // GCM authenticates the ciphertext: one flipped byte must fail the tag, not yield garbage
        val text = Backup.pack(cfg, "s3cret")
        val j = JSONObject(text)
        val data = Links.b64d(j.getString("data"))
        data[0] = (data[0].toInt() xor 0xFF).toByte()
        j.put("data", Links.b64e(data))
        assertTrue(runCatching { Backup.unpack(j.toString(), "s3cret") }.exceptionOrNull() is Backup.WrongPassword)
    }

    @Test fun absurdIterCountIsRejectedBeforeKdf() {
        // a crafted file with a huge iteration count must not hang the restore
        val text = Backup.pack(cfg, "s3cret")
        val j = JSONObject(text)
        j.put("iter", 999_999_999)
        assertTrue(runCatching { Backup.unpack(j.toString(), "s3cret") }.exceptionOrNull() is IllegalArgumentException)
        j.put("iter", 1)
        assertTrue(runCatching { Backup.unpack(j.toString(), "s3cret") }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun notABackup() {
        assertTrue(runCatching { Backup.unpack("""{"a":1}""", null) }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching { Backup.unpack("not json", null) }.exceptionOrNull() is IllegalArgumentException)
    }
}