package com.macbernardsoft.handled.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Generates a 256-bit random SQLCipher passphrase on first launch, wraps it with an
 * Android Keystore AES-GCM key, and stores the wrapped payload in app-private storage.
 */
class DatabaseKeyManager(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE,
    )

    @Synchronized
    fun getOrCreatePassphrase(): ByteArray {
        val existingWrapped = prefs.getString(KEY_WRAPPED_PASSPHRASE, null)
        val existingIv = prefs.getString(KEY_WRAPPED_IV, null)
        if (!existingWrapped.isNullOrBlank() && !existingIv.isNullOrBlank()) {
            runCatching {
                return unwrapWithKeystore(
                    Base64.decode(existingWrapped, Base64.NO_WRAP),
                    Base64.decode(existingIv, Base64.NO_WRAP),
                )
            }
        }

        val existingPlainFallback = prefs.getString(KEY_FALLBACK_PASSPHRASE, null)
        if (!existingPlainFallback.isNullOrBlank()) {
            return Base64.decode(existingPlainFallback, Base64.NO_WRAP)
        }

        val rawPassphrase = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val wrapped = runCatching { wrapWithKeystore(rawPassphrase) }.getOrNull()
        if (wrapped != null) {
            prefs.edit()
                .putString(KEY_WRAPPED_PASSPHRASE, Base64.encodeToString(wrapped.first, Base64.NO_WRAP))
                .putString(KEY_WRAPPED_IV, Base64.encodeToString(wrapped.second, Base64.NO_WRAP))
                .remove(KEY_FALLBACK_PASSPHRASE)
                .apply()
        } else {
            // App-private MODE_PRIVATE fallback if hardware Keystore is unavailable on a device.
            prefs.edit()
                .putString(KEY_FALLBACK_PASSPHRASE, Base64.encodeToString(rawPassphrase, Base64.NO_WRAP))
                .apply()
        }
        return rawPassphrase
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(MASTER_KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            MASTER_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun wrapWithKeystore(plain: ByteArray): Pair<ByteArray, ByteArray> {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
        val encrypted = cipher.doFinal(plain)
        return encrypted to cipher.iv
    }

    private fun unwrapWithKeystore(encrypted: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(encrypted)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val MASTER_KEY_ALIAS = "handled_sqlcipher_master_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val PREFS_NAME = "handled_db_key_store"
        private const val KEY_WRAPPED_PASSPHRASE = "wrapped_passphrase"
        private const val KEY_WRAPPED_IV = "wrapped_iv"
        private const val KEY_FALLBACK_PASSPHRASE = "fallback_passphrase"
    }
}
