package com.spitech.abbie

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.text.TextUtils
import android.util.Base64
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores the user's optional screen PIN/password only as AES-GCM ciphertext.
 * The AES key is generated and retained by Android Keystore; the credential is
 * never sent to the Spi_tech backend and is excluded from Android backup.
 */
object LockCredentialStore {
    private const val PREFS = "abbie_local_unlock"
    private const val CIPHER_TEXT = "credential_ciphertext"
    private const val IV = "credential_iv"
    private const val UNLOCK_PENDING = "unlock_pending"
    private const val LAST_RESULT = "unlock_last_result"
    private const val KEY_ALIAS = "abbie_screen_unlock_aes_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    fun save(context: Context, credential: String) {
        require(credential.length in 4..64) { "Use a PIN or password between 4 and 64 characters." }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(credential.toByteArray(Charsets.UTF_8))
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(CIPHER_TEXT, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .remove(UNLOCK_PENDING)
            .putString(LAST_RESULT, "Unlock credential saved on this phone.")
            .apply()
    }

    fun hasCredential(context: Context): Boolean =
        !context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CIPHER_TEXT, null).isNullOrBlank()

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(CIPHER_TEXT).remove(IV).remove(UNLOCK_PENDING)
            .putString(LAST_RESULT, "Saved unlock credential cleared.")
            .apply()
        try {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (store.containsAlias(KEY_ALIAS)) store.deleteEntry(KEY_ALIAS)
        } catch (_: Exception) { }
    }

    fun requestUnlock(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(UNLOCK_PENDING, true).apply()
    }

    /** Consumes the one-shot request so a saved PIN is never entered on every lock. */
    fun takePendingCredential(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(UNLOCK_PENDING, false)) return null
        prefs.edit().remove(UNLOCK_PENDING).apply()
        return try {
            val encrypted = Base64.decode(prefs.getString(CIPHER_TEXT, null) ?: return null, Base64.NO_WRAP)
            val iv = Base64.decode(prefs.getString(IV, null) ?: return null, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        } catch (_: Exception) {
            prefs.edit().putString(LAST_RESULT, "Could not decrypt the saved credential. Please save it again.").apply()
            null
        }
    }

    fun setLastResult(context: Context, result: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(LAST_RESULT, result).apply()
    }

    fun lastResult(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(LAST_RESULT, "No automatic unlock attempt yet.").orEmpty()

    fun isAccessibilityEnabled(context: Context): Boolean {
        val expected = ComponentName(context, LockScreenAccessibilityService::class.java)
        val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabled)
        while (splitter.hasNext()) {
            if (ComponentName.unflattenFromString(splitter.next()) == expected) return true
        }
        return false
    }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }
}
