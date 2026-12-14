package com.smartrecipes.mobile.auth

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.smartrecipes.shared.logging.AppLogger
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.CancellationException

/** Résultat d'une demande de compte Google (design §8, Ex. 31.1). */
sealed interface GoogleSignInOutcome {
    /** [rawNonce] : nonce brut, transmis à Supabase ; Google n'a reçu que son SHA-256. */
    data class Success(val idToken: String, val rawNonce: String) : GoogleSignInOutcome

    /** Fenêtre fermée par l'utilisateur : retour silencieux à l'écran. */
    data object Cancelled : GoogleSignInOutcome

    /** Aucun compte Google sur le téléphone. */
    data object NoAccount : GoogleSignInOutcome

    /** Autre échec (services Google absents, réponse illisible…) : message générique. */
    data object Failed : GoogleSignInOutcome
}

/** Nonce anti-rejeu : 32 octets aléatoires ; Google reçoit l'empreinte, Supabase la valeur brute. */
object GoogleNonce {
    private const val BYTES = 32

    fun random(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(BYTES).also(random::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    /** SHA-256 en hexadécimal minuscule (format attendu par Supabase pour comparer). */
    fun sha256Hex(raw: String): String = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}

/** Traduit une erreur de Credential Manager en résultat affichable. */
internal fun outcomeOf(error: GetCredentialException): GoogleSignInOutcome = when (error) {
    is GetCredentialCancellationException -> GoogleSignInOutcome.Cancelled
    is NoCredentialException -> GoogleSignInOutcome.NoAccount
    else -> GoogleSignInOutcome.Failed
}

/**
 * Bouton « Continuer avec Google » : Credential Manager avec [GetSignInWithGoogleOption]
 * (`serverClientId` = identifiant OAuth **Web**, dont Supabase vérifie l'audience du jeton).
 * [context] doit être une activité (la fenêtre de choix du compte s'y attache).
 */
class GoogleSignInClient(private val webClientId: String) {

    suspend fun signIn(context: Context): GoogleSignInOutcome {
        if (webClientId.isBlank()) return GoogleSignInOutcome.Failed
        val rawNonce = GoogleNonce.random()
        val option = GetSignInWithGoogleOption.Builder(webClientId)
            .setNonce(GoogleNonce.sha256Hex(rawNonce))
            .build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        return try {
            val credential = CredentialManager.create(context).getCredential(context, request).credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                GoogleSignInOutcome.Success(GoogleIdTokenCredential.createFrom(credential.data).idToken, rawNonce)
            } else {
                GoogleSignInOutcome.Failed
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialException) {
            outcomeOf(e)
        } catch (e: GoogleIdTokenParsingException) {
            AppLogger.warn("google_token_parse_failed", e)
            GoogleSignInOutcome.Failed
        }
    }
}
