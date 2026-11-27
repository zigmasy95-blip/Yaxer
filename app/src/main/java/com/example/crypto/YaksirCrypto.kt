package com.example.crypto

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Provides real AES-256-GCM encryption for Yaksir chat messages, media payloads,
 * and PBKDF2-HMAC-SHA256 encrypted cloud/local backups.
 */
object YaksirCrypto {
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val GCM_IV_BYTES = 12
    private const val PBKDF2_ITERATIONS = 12000
    private const val KEY_BITS = 256
    private const val APP_DOMAIN_SECRET = "Yaksir-E2EE-Domain-v1-2026"

    private val secureRandom = SecureRandom()

    data class EncryptedPayload(
        val ciphertextBase64: String,
        val ivBase64: String
    )

    data class EncryptedVaultBackup(
        val encryptedBlob: String,
        val saltBase64: String,
        val ivBase64: String
    )

    fun deriveChatKey(chatId: String, customPassphrase: String? = null): SecretKeySpec {
        val seed = if (!customPassphrase.isNullOrBlank()) {
            "$APP_DOMAIN_SECRET::$chatId::${customPassphrase.trim()}"
        } else {
            "$APP_DOMAIN_SECRET::$chatId"
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(seed.toByteArray(StandardCharsets.UTF_8))
        return SecretKeySpec(digest, "AES")
    }

    fun computeKeyFingerprint(chatId: String, customPassphrase: String? = null): String {
        val keyBytes = deriveChatKey(chatId, customPassphrase).encoded
        val hash = MessageDigest.getInstance("SHA-256").digest(keyBytes)
        return hash.take(6).joinToString("-") { byte ->
            "%02X".format(byte)
        }
    }

    fun encryptText(
        plaintext: String,
        chatId: String,
        customPassphrase: String? = null
    ): EncryptedPayload {
        val key = deriveChatKey(chatId, customPassphrase)
        val iv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val encryptedBytes = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        return EncryptedPayload(
            ciphertextBase64 = Base64.encodeToString(encryptedBytes, Base64.NO_WRAP),
            ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        )
    }

    fun decryptText(
        ciphertextBase64: String,
        ivBase64: String,
        chatId: String,
        customPassphrase: String? = null
    ): String? {
        return try {
            if (ivBase64.isBlank()) return ciphertextBase64
            val key = deriveChatKey(chatId, customPassphrase)
            val iv = Base64.decode(ivBase64, Base64.DEFAULT)
            val cipherBytes = Base64.decode(ciphertextBase64, Base64.DEFAULT)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            val plainBytes = cipher.doFinal(cipherBytes)
            String(plainBytes, StandardCharsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun encryptBackupJson(jsonPayload: String, password: String): EncryptedVaultBackup {
        require(password.length >= 4) { "Backup password must be at least 4 characters" }
        val salt = ByteArray(16).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }
        val key = derivePasswordKey(password, salt)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val encrypted = cipher.doFinal(jsonPayload.toByteArray(StandardCharsets.UTF_8))
        return EncryptedVaultBackup(
            encryptedBlob = Base64.encodeToString(encrypted, Base64.NO_WRAP),
            saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP),
            ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        )
    }

    fun decryptBackupJson(
        encryptedBlob: String,
        saltBase64: String,
        ivBase64: String,
        password: String
    ): String? {
        return try {
            val salt = Base64.decode(saltBase64, Base64.DEFAULT)
            val iv = Base64.decode(ivBase64, Base64.DEFAULT)
            val cipherBytes = Base64.decode(encryptedBlob, Base64.DEFAULT)
            val key = derivePasswordKey(password, salt)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            val plain = cipher.doFinal(cipherBytes)
            String(plain, StandardCharsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun packageFileEnvelope(fileName: String, mimeType: String, base64Preview: String?): String {
        return JSONObject().apply {
            put("fileName", fileName)
            put("mimeType", mimeType)
            if (base64Preview != null) {
                put("data", base64Preview)
            }
        }.toString()
    }

    fun unpackFileEnvelope(json: String): Triple<String, String, String?>? {
        return try {
            val obj = JSONObject(json)
            val fileName = obj.optString("fileName", "file")
            val mimeType = obj.optString("mimeType", "application/octet-stream")
            val data = if (obj.has("data") && !obj.isNull("data")) obj.optString("data") else null
            Triple(fileName, mimeType, data)
        } catch (_: Exception) {
            null
        }
    }

    fun buildBackupBundleJson(
        userId: String,
        displayName: String,
        coinBalance: Long,
        unlockedPacks: List<String>,
        unlockedFeatures: List<String>,
        chatSummaries: List<Pair<String, String>>,
        decryptedMessages: List<Map<String, String>>
    ): String {
        val root = JSONObject()
        root.put("version", 1)
        root.put("app", "Yaksir")
        root.put("exportedAtMillis", System.currentTimeMillis())
        root.put("userId", userId)
        root.put("displayName", displayName)
        root.put("coinBalance", coinBalance)
        root.put("unlockedPacks", JSONArray(unlockedPacks))
        root.put("unlockedFeatures", JSONArray(unlockedFeatures))

        val chatsArr = JSONArray()
        chatSummaries.forEach { (id, title) ->
            chatsArr.put(JSONObject().put("chatId", id).put("title", title))
        }
        root.put("chats", chatsArr)

        val msgsArr = JSONArray()
        decryptedMessages.forEach { msg ->
            val obj = JSONObject()
            msg.forEach { (k, v) -> obj.put(k, v) }
            msgsArr.put(obj)
        }
        root.put("messages", msgsArr)
        return root.toString()
    }

    private fun derivePasswordKey(password: String, salt: ByteArray): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BITS)
        val keyBytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(keyBytes, "AES")
    }
}
