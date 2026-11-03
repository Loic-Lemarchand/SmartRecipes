package com.smartrecipes.shared.data.auth

import android.content.Context
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager

/**
 * Fournit un [Aead] Tink (AES-256-GCM) dont le jeu de clés est protégé par une clé maîtresse
 * Android Keystore (design §8). Utilisé pour chiffrer la session Supabase et le coffre des
 * écritures non envoyées. `EncryptedSharedPreferences` (déprécié) n'est pas utilisé.
 */
class TinkAeadProvider(
    private val context: Context,
    private val keysetName: String = "smartrecipes_session_keyset",
    private val prefFileName: String = "smartrecipes_session_prefs",
    private val masterKeyUri: String = "android-keystore://smartrecipes_session_master_key",
) {

    /** Crée (ou récupère) l'AEAD. La première création génère un nouveau jeu de clés. */
    fun aead(): Aead {
        AeadConfig.register()
        val keysetHandle = AndroidKeysetManager.Builder()
            .withSharedPref(context, keysetName, prefFileName)
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri(masterKeyUri)
            .build()
            .keysetHandle
        return keysetHandle.getPrimitive(Aead::class.java)
    }
}
