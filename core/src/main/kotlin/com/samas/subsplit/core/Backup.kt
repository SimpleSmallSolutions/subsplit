package com.samas.subsplit.core

import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Settings backup file. Without a password it is plain JSON; with one it is AES-256-GCM, the key
 * derived from the password with PBKDF2-HMAC-SHA256 (210,000 iterations, 16-byte salt).
 *
 * Format: {"subsplit_backup":1, "encrypted":false, "config":{...}}
 *      or {"subsplit_backup":1, "encrypted":true, "kdf":"PBKDF2WithHmacSHA256", "iter":N,
 *           "salt":b64, "iv":b64, "data":b64(ciphertext+tag)}
 */
object Backup {
    private const val ITER = 210_000
    /** The count comes from the file: a crafted backup with a huge one would hang the restore. */
    private val ITER_RANGE = 100_000..5_000_000
    private val rnd = SecureRandom()

    class WrongPassword : Exception(Msg.t("backup.wrong_password"))
    class NeedPassword : Exception(Msg.t("backup.need_password"))

    private fun key(password: CharArray, salt: ByteArray, iter: Int): SecretKeySpec {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val k = f.generateSecret(PBEKeySpec(password, salt, iter, 256)).encoded
        return SecretKeySpec(k, "AES")
    }

    fun pack(config: JSONObject, password: String?): String {
        val head = JSONObject().put("subsplit_backup", 1).put("created", System.currentTimeMillis())
        if (password.isNullOrEmpty()) return head.put("encrypted", false).put("config", config).toString(1)
        val salt = ByteArray(16).also(rnd::nextBytes)
        val iv = ByteArray(12).also(rnd::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(password.toCharArray(), salt, ITER), GCMParameterSpec(128, iv))
        c.updateAAD("subsplit_backup:1".toByteArray())
        val data = c.doFinal(config.toString().toByteArray(Charsets.UTF_8))
        return head.put("encrypted", true).put("kdf", "PBKDF2WithHmacSHA256").put("iter", ITER)
            .put("salt", Links.b64e(salt)).put("iv", Links.b64e(iv)).put("data", Links.b64e(data)).toString(1)
    }

    fun isEncrypted(text: String): Boolean = runCatching { JSONObject(text).optBoolean("encrypted") }.getOrDefault(false)

    fun unpack(text: String, password: String?): JSONObject {
        val j = try { JSONObject(text) } catch (e: Exception) { throw IllegalArgumentException(Msg.t("backup.not_backup")) }
        if (j.optInt("subsplit_backup") != 1) throw IllegalArgumentException(Msg.t("backup.not_backup"))
        if (!j.optBoolean("encrypted")) return j.getJSONObject("config")
        if (password.isNullOrEmpty()) throw NeedPassword()
        val iter = j.optInt("iter", ITER)
        if (iter !in ITER_RANGE) throw IllegalArgumentException(Msg.t("backup.not_backup"))
        try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(password.toCharArray(), Links.b64d(j.getString("salt")), iter),
                GCMParameterSpec(128, Links.b64d(j.getString("iv"))))
            c.updateAAD("subsplit_backup:1".toByteArray())
            return JSONObject(String(c.doFinal(Links.b64d(j.getString("data"))), Charsets.UTF_8))
        } catch (e: javax.crypto.AEADBadTagException) {
            throw WrongPassword()
        }
    }
}
