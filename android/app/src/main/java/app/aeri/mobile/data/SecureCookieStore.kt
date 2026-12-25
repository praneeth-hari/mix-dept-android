package app.aeri.mobile.data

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
 * Stores YouTube Music session cookies encrypted with an Android Keystore-backed
 * AES-256-GCM key, avoiding deprecated EncryptedSharedPreferences.
 */
class SecureCookieStore(context: Context) {
    private val securePrefs = context.getSharedPreferences(SECURE_PREFS_NAME, Context.MODE_PRIVATE)
    private val legacyPrefs = context.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "aeri_ytm_cookie_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val IV_LENGTH_BYTES = 12
        private const val SECURE_PREFS_NAME = "aeri_secure_prefs"
        private const val LEGACY_PREFS_NAME = "aeri_prefs"
        private const val KEY_ENCRYPTED_COOKIE = "ytm_cookie_enc"
        private const val KEY_ENCRYPTED_AI_KEY = "ai_api_key_enc"
        private const val KEY_LEGACY_COOKIE = "ytm_cookie"
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey?.let {
            return it
        }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    fun getCookie(): String? {
        // Migrate legacy plaintext cookie if present.
        val legacy = legacyPrefs.getString(KEY_LEGACY_COOKIE, null)
        if (!legacy.isNullOrBlank()) {
            saveCookie(legacy)
            legacyPrefs.edit().remove(KEY_LEGACY_COOKIE).apply()
            return legacy
        }

        val encoded = securePrefs.getString(KEY_ENCRYPTED_COOKIE, null) ?: return null
        return try {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size <= IV_LENGTH_BYTES) return null
            val iv = combined.copyOfRange(0, IV_LENGTH_BYTES)
            val ciphertext = combined.copyOfRange(IV_LENGTH_BYTES, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            // Key invalidated or corrupted payload: clear safely so user can re-authenticate.
            clear()
            null
        }
    }

    fun saveCookie(cookie: String) {
        if (cookie.isBlank()) {
            clear()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(cookie.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        val encoded = Base64.encodeToString(combined, Base64.NO_WRAP)
        securePrefs.edit().putString(KEY_ENCRYPTED_COOKIE, encoded).apply()
        legacyPrefs.edit().remove(KEY_LEGACY_COOKIE).apply()
    }

    fun clear() {
        securePrefs.edit().remove(KEY_ENCRYPTED_COOKIE).apply()
        legacyPrefs.edit().remove(KEY_LEGACY_COOKIE).apply()
    }

    fun getAiApiKey(): String? {
        val encoded = securePrefs.getString(KEY_ENCRYPTED_AI_KEY, null) ?: return null
        return try {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size <= IV_LENGTH_BYTES) return null
            val iv = combined.copyOfRange(0, IV_LENGTH_BYTES)
            val ciphertext = combined.copyOfRange(IV_LENGTH_BYTES, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun saveAiApiKey(apiKey: String) {
        if (apiKey.isBlank()) {
            securePrefs.edit().remove(KEY_ENCRYPTED_AI_KEY).apply()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(apiKey.trim().toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        val encoded = Base64.encodeToString(combined, Base64.NO_WRAP)
        securePrefs.edit().putString(KEY_ENCRYPTED_AI_KEY, encoded).apply()
    }
}
