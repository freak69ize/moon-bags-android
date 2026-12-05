package com.moonbags.app.data.security

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** API secrets in EncryptedSharedPreferences, backed by the Android Keystore. */
class SecureCredentialStore(context: Context) {
    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs = EncryptedSharedPreferences.create(
        context,
        FILE,
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    fun cmcKey(): String = prefs.getString(CMC_KEY, null).orEmpty().trim()

    fun saveCmcKey(key: String) {
        val clean = key.trim()
        if (clean.isEmpty()) prefs.edit().remove(CMC_KEY).apply()
        else prefs.edit().putString(CMC_KEY, clean).apply()
    }

    private companion object {
        const val FILE = "moonbags.secrets"
        const val CMC_KEY = "cmc_api_key"
    }
}
