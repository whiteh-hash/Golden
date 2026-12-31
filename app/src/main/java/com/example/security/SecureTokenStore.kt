package com.example.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SecureTokenStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveToken(rawToken: String) {
        val trimmed = rawToken.trim()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val encrypted = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        prefs.edit()
            .putString(KEY_TOKEN_DATA, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(KEY_TOKEN_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            .putLong(KEY_UPDATED_AT, System.currentTimeMillis())
            .apply()
    }

    fun getToken(): String? {
        val dataB64 = prefs.getString(KEY_TOKEN_DATA, null) ?: return null
        val ivB64 = prefs.getString(KEY_TOKEN_IV, null) ?: return null
        return runCatching {
            val encrypted = Base64.decode(dataB64, Base64.NO_WRAP)
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8).takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    fun hasToken(): Boolean = prefs.contains(KEY_TOKEN_DATA) && prefs.contains(KEY_TOKEN_IV)

    fun clearToken() {
        prefs.edit()
            .remove(KEY_TOKEN_DATA)
            .remove(KEY_TOKEN_IV)
            .remove(KEY_ACTIVE_MODEL)
            .remove(KEY_LAST_LATENCY)
            .remove(KEY_UPDATED_AT)
            .apply()
    }

    fun maskedTokenPreview(): String {
        val token = getToken() ?: return ""
        if (token.length <= 12) return "••••••••"
        return "${token.take(8)}••••${token.takeLast(4)}"
    }

    fun saveValidationMeta(modelId: String, latencyMs: Long) {
        prefs.edit()
            .putString(KEY_ACTIVE_MODEL, modelId)
            .putLong(KEY_LAST_LATENCY, latencyMs)
            .putLong(KEY_CALL_COUNT, prefs.getLong(KEY_CALL_COUNT, 0L) + 1L)
            .apply()
    }

    fun getActiveModel(): String = prefs.getString(KEY_ACTIVE_MODEL, DEFAULT_MODEL) ?: DEFAULT_MODEL

    fun getLastLatencyMs(): Long = prefs.getLong(KEY_LAST_LATENCY, 0L)

    fun getCallCount(): Long = prefs.getLong(KEY_CALL_COUNT, 0L)

    fun incrementCallCount() {
        prefs.edit().putLong(KEY_CALL_COUNT, getCallCount() + 1L).apply()
    }

    fun setReducedMotion(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REDUCED_MOTION, enabled).apply()
    }

    fun isReducedMotion(): Boolean = prefs.getBoolean(KEY_REDUCED_MOTION, false)

    fun setOnboardingCompleted(completed: Boolean) {
        prefs.edit().putBoolean(KEY_ONBOARDED, completed).apply()
    }

    fun isOnboardingCompleted(): Boolean = prefs.getBoolean(KEY_ONBOARDED, false)

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "capitain_openrouter_aes_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
        private const val PREFS_NAME = "capitain_secure_store"
        private const val KEY_TOKEN_DATA = "token_data"
        private const val KEY_TOKEN_IV = "token_iv"
        private const val KEY_UPDATED_AT = "updated_at"
        private const val KEY_ACTIVE_MODEL = "active_model"
        private const val KEY_LAST_LATENCY = "last_latency"
        private const val KEY_CALL_COUNT = "call_count"
        private const val KEY_REDUCED_MOTION = "reduced_motion"
        private const val KEY_ONBOARDED = "onboarded"
        const val DEFAULT_MODEL = "openrouter/free"

        fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
