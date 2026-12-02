package com.quabtun.louji.data.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts the AI API key with an Android Keystore AES-256-GCM key before persisting it.
 *
 * The ciphertext and IV live in a dedicated SharedPreferences file. No plaintext key is ever
 * written to DataStore, logs, backups or exported files. A failed encryption leaves the previous
 * ciphertext untouched.
 */
class SecureKeyStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    @Synchronized
    fun saveApiKey(key: String): Result<Unit> = runCatching {
        val plainText = key.trim()
        require(plainText.isNotEmpty()) { "API Key 不能为空" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val committed = prefs.edit()
            .putString(KEY_CIPHER_TEXT, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(KEY_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            .commit()
        check(committed) { "API Key 加密保存失败" }
    }

    @Synchronized
    fun readApiKey(): String? {
        val cipherText = prefs.getString(KEY_CIPHER_TEXT, null) ?: return null
        val ivText = prefs.getString(KEY_IV, null) ?: return null
        return runCatching {
            val key = existingKey() ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                key,
                GCMParameterSpec(GCM_TAG_BITS, Base64.decode(ivText, Base64.NO_WRAP)),
            )
            val decrypted = cipher.doFinal(Base64.decode(cipherText, Base64.NO_WRAP))
            String(decrypted, Charsets.UTF_8).takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    fun hasApiKey(): Boolean = readApiKey() != null

    @Synchronized
    fun clearApiKey() {
        val cleared = prefs.edit()
            .remove(KEY_CIPHER_TEXT)
            .remove(KEY_IV)
            .commit()
        if (!cleared) return
        // Dropping the alias too lets a later save recover if the old key became unusable.
        runCatching {
            KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }.deleteEntry(KEY_ALIAS)
        }
    }

    /** `sk-****3f9a`-style hint. The full key never reaches the UI layer. */
    fun maskedHint(): String {
        val key = readApiKey() ?: return ""
        if (key.length < 8) return "****"
        return "${key.take(3)}****${key.takeLast(4)}"
    }

    private fun existingKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
    }

    private fun getOrCreateKey(): SecretKey {
        existingKey()?.let { return it }
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE,
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "louji_ai_api_key_aes"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
        const val PREFERENCES_NAME = "louji_ai_secure"
        const val KEY_CIPHER_TEXT = "api_key_cipher"
        const val KEY_IV = "api_key_iv"
    }
}
