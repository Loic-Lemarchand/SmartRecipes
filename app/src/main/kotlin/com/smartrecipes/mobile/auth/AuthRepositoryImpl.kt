package com.smartrecipes.mobile.auth

import com.smartrecipes.mobile.account.TERMS_VERSION
import com.smartrecipes.mobile.fridge.FridgeLegacyStore
import com.smartrecipes.mobile.safety.SafetyRepository
import com.smartrecipes.mobile.wear.WatchAuthCoordinator
import com.smartrecipes.shared.config.SiteLinks
import com.smartrecipes.shared.data.auth.GuestToken
import com.smartrecipes.shared.data.local.dao.PendingWriteDao
import com.smartrecipes.shared.data.local.entity.PendingWriteEntity
import com.smartrecipes.shared.data.remote.FunctionsDataSource
import com.smartrecipes.shared.data.sync.LocalDataWiper
import com.smartrecipes.shared.data.sync.SyncCoordinator
import com.smartrecipes.shared.data.sync.UnsentWritesVault
import com.smartrecipes.shared.data.sync.VaultEntry
import com.smartrecipes.shared.domain.repository.AuthRepository
import com.smartrecipes.shared.domain.repository.PreferencesRepository
import com.smartrecipes.shared.logging.AppLogger
import dagger.Lazy
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.exception.AuthErrorCode
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.auth.status.SessionStatus
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Implémentation de l'authentification téléphone (design §8). Google via Credential Manager
 * (jeton d'identité + nonce fournis par la couche UI), e-mail/mot de passe, réinitialisation.
 * Aucun message destiné à l'utilisateur ne provient d'ici : l'UI mappe les erreurs.
 *
 * Application utilisable sans compte (2026-11-07) : sans session, un INVITÉ (utilisateur anonyme
 * Supabase) est créé ; tout fonctionne, quota d'IA réduit. Se connecter depuis l'invité (compte
 * existant ou nouveau) fusionne ses données dans le compte (`merge-guest`), puis la copie locale est
 * relue du serveur. Se déconnecter ramène à un nouvel invité.
 */
@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val auth: Auth,
    private val watchAuthCoordinator: WatchAuthCoordinator,
    private val preferences: PreferencesRepository,
    private val fridgeLegacy: FridgeLegacyStore,
    private val syncCoordinator: Lazy<SyncCoordinator>,
    private val functions: Lazy<FunctionsDataSource>,
    private val wiper: Lazy<LocalDataWiper>,
    private val safety: Lazy<SafetyRepository>,
    private val localCleaner: Lazy<AccountLocalCleaner>,
    private val pendingDao: Lazy<PendingWriteDao>,
    private val vault: Lazy<UnsentWritesVault>,
    private val signInMethods: Lazy<SignInMethods>
) : AuthRepository {

    private val guestCreation = Mutex()

    /**
     * Connecté ou non, sans les états transitoires : au retour au premier plan, supabase-kt peut
     * passer par `Initializing` (session relue) ou `RefreshFailure` (rafraîchissement impossible hors
     * ligne, la session reste valide localement). Un invité compte comme « connecté » (session).
     */
    override val isSignedIn: Flow<Boolean> = auth.sessionStatus
        .mapNotNull { status ->
            when (status) {
                is SessionStatus.Authenticated -> true
                is SessionStatus.NotAuthenticated -> false
                else -> null
            }
        }
        .distinctUntilChanged()

    override val isGuest: Flow<Boolean> = auth.sessionStatus
        .mapNotNull { status ->
            when (status) {
                is SessionStatus.Authenticated -> GuestToken.isAnonymous(status.session.accessToken)
                is SessionStatus.NotAuthenticated -> true
                else -> null
            }
        }
        .distinctUntilChanged()

    private fun guestNow(): Boolean = GuestToken.isAnonymous(auth.currentAccessTokenOrNull())

    /**
     * Crée un invité seulement quand il n'y a VRAIMENT aucune session. Corrigé le 2026-11-09 (« j'ai
     * perdu toutes mes recettes ») : au démarrage, supabase-kt relit la session enregistrée (et la
     * rafraîchit si besoin) en arrière-plan ; pendant ce temps `currentSessionOrNull()` est nul. L'appel
     * de `MainActivity.onCreate` créait alors un invité qui REMPLAÇAIT le compte connecté (148 invités
     * en 2 jours), puis le garde-fou de changement de compte effaçait ses recettes du téléphone.
     * On attend donc la fin de la relecture ([GuestSessionPolicy]) ; hors ligne (`RefreshFailure`), la
     * session enregistrée est gardée.
     */
    override suspend fun ensureSession() {
        if (!GuestSessionPolicy.needsGuest(auth.sessionStatus, SESSION_LOAD_TIMEOUT_MS)) return
        guestCreation.withLock {
            if (auth.sessionStatus.value !is SessionStatus.NotAuthenticated) return
            try {
                auth.signInAnonymously()
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                // Hors ligne au tout premier lancement : réessayé au prochain retour au premier plan.
                AppLogger.warn("guest_sign_in_failed", e)
            }
        }
    }

    /** [idToken] obtenu via Credential Manager, [rawNonce] = nonce brut dont le SHA-256 a été envoyé à Google. */
    override suspend fun signInWithGoogle(idToken: String) = fromGuest {
        auth.signInWith(IDToken) {
            this.idToken = idToken
            this.provider = Google
        }
    }

    suspend fun signInWithGoogle(idToken: String, rawNonce: String) {
        fromGuest {
            auth.signInWith(IDToken) {
                this.idToken = idToken
                this.provider = Google
                this.nonce = rawNonce
            }
        }
        // Compte e-mail relié d'office, ou mot de passe à proposer (une adresse = un compte).
        signInMethods.get().afterGoogleSignIn()
    }

    override suspend fun signInWithEmail(email: String, password: String) {
        try {
            fromGuest {
                auth.signInWith(Email) {
                    this.email = email
                    this.password = password
                }
            }
        } catch (e: AuthRestException) {
            // Mot de passe refusé : faux, ou compte créé avec Google (aucun mot de passe). Le serveur le dit
            // pour que l'écran l'annonce clairement ; après « Continuer avec Google », l'application proposera
            // d'ajouter un mot de passe.
            if (e.errorCode == AuthErrorCode.InvalidCredentials && signInMethods.get().isGoogleOnlyAccount(email)) {
                signInMethods.get().passwordWantedAfterGoogle = true
                throw GoogleOnlyAccountException()
            }
            throw e
        }
    }

    /**
     * Création d'un compte par e-mail. La confirmation de l'adresse est obligatoire (choix du propriétaire,
     * 2026-12-09) : Supabase renvoie alors l'utilisateur sans session, l'appareil reste invité jusqu'à la
     * connexion qui suit le clic sur le lien (page du site [SiteLinks.EMAIL_CONFIRMED]).
     *
     * Adresse déjà inscrite (par e-mail ou avec Google) : Supabase renvoie un utilisateur sans identité et
     * n'envoie rien ([SignUpOutcome.ALREADY_REGISTERED]) ; l'écran renvoie vers la connexion.
     */
    suspend fun signUpWithEmail(email: String, password: String): SignUpOutcome {
        var outcome = SignUpOutcome.SIGNED_IN
        fromGuest {
            val user = auth.signUpWith(Email, redirectUrl = SiteLinks.EMAIL_CONFIRMED) {
                this.email = email
                this.password = password
            }
            outcome = SignUpOutcome.of(user)
        }
        // Adresse déjà inscrite : avec Google (sans mot de passe) ou par mot de passe, l'écran le dit.
        if (outcome == SignUpOutcome.ALREADY_REGISTERED && signInMethods.get().isGoogleOnlyAccount(email)) {
            outcome = SignUpOutcome.REGISTERED_WITH_GOOGLE
        }
        // Adresse déjà inscrite, ou pas encore confirmée (une connexion Google de même adresse remplace alors
        // le compte non confirmé, sans son mot de passe) : proposer un mot de passe après Google.
        if (outcome != SignUpOutcome.SIGNED_IN) signInMethods.get().passwordWantedAfterGoogle = true
        return outcome
    }

    /**
     * E-mail « Mot de passe oublié » (N15) : le lien mène à la page du site qui enregistre le nouveau
     * mot de passe (flux implicite de supabase-kt : le lien est utilisable depuis n'importe quel navigateur).
     */
    suspend fun resetPassword(email: String) {
        auth.resetPasswordForEmail(email.trim(), redirectUrl = SiteLinks.PASSWORD_RESET)
    }

    /**
     * Connexion depuis un invité (corrigé le 2026-11-08 : recettes et frigo locaux perdus, recettes
     * du compte non relues). Tout se passe sous le verrou de synchronisation, pour qu'aucun sync en
     * arrière-plan n'envoie les écritures de l'invité avec la session du compte (refusées, perdues) :
     * 1. le frigo de l'ancienne version est versé dans les préférences, puis TOUTE la file de l'invité
     *    part. Si elle ne part pas (hors ligne, serveur indisponible), la connexion est refusée
     *    ([GuestDataNotSavedException]) : rien n'est perdu, l'utilisateur réessaie ;
     * 2. connexion, puis `merge-guest` réattribue au compte les données de l'invité (serveur) ;
     * 3. la copie locale, encore au nom de l'invité, est effacée puis relue entière du serveur :
     *    recettes de l'invité ET du compte.
     *
     * Revue du 2026-11-08 :
     * - fusion impossible → retour à l'INVITÉ (session restaurée), ses données intactes sur le
     *   téléphone et le serveur, et [GuestMergeFailedException] : l'utilisateur réessaie. Avant, le
     *   compte restait connecté avec des données d'invité, ensuite effacées par le garde-fou ;
     * - file de l'invité bloquée durablement : refus au premier essai ; si l'utilisateur insiste,
     *   la connexion a lieu et ces écritures sont reprises au nom du compte (sinon il ne pourrait
     *   jamais se connecter).
     *
     * Depuis un COMPTE vers un autre compte (2026-12-07 ; avant, la copie locale du premier restait
     * et sa file partait avec la session du second) : sa file part d'abord avec SA session, puis,
     * une fois la connexion réussie, ce qui reste va dans SON coffre chiffré et ses données locales
     * sont effacées, comme à une déconnexion ; le nouveau compte est ensuite relu du serveur. Mauvais
     * mot de passe : rien n'est touché.
     */
    private suspend fun fromGuest(signIn: suspend () -> Unit) {
        val hadSession = auth.currentSessionOrNull() != null
        val wasGuest = hadSession && guestNow()
        val previousId = auth.currentUserOrNull()?.id?.takeIf { hadSession }
        val guestId = previousId?.takeIf { wasGuest }
        val switched = syncCoordinator.get().whileSwitchingAccount {
            var leftovers = emptyList<PendingWriteEntity>()
            if (previousId != null && !wasGuest) {
                // Envoyées avec la session du compte qu'on quitte : après la connexion, le serveur
                // les refuserait.
                runCatching { fridgeLegacy.migrate() }
                runCatching { withTimeoutOrNull(PUSH_TIMEOUT_MS) { pushAll() } }
            }
            if (wasGuest) {
                runCatching { fridgeLegacy.migrate() }
                withTimeoutOrNull(GUEST_PUSH_TIMEOUT_MS) { runCatching { pushAll() } }
                if (pendingCount() > 0) {
                    if (guestPushRefusals++ == 0) {
                        AppLogger.warn("guest_push_incomplete")
                        throw GuestDataNotSavedException()
                    }
                    leftovers = pendingDao.get().allOrdered()
                    AppLogger.warn("guest_push_carried count=${leftovers.size}")
                }
                if (rejectedCount > 0) AppLogger.warn("guest_push_rejected count=$rejectedCount")
                // Jeton frais : expiré (application restée en arrière-plan), la fusion le refuserait.
                runCatching { auth.refreshCurrentSession() }
            }
            val guestSession = auth.currentSessionOrNull()?.takeIf { wasGuest && guestNow() }
            signIn()
            // Conditions acceptées à la connexion ou à la création du compte (preuve : version et date).
            if (!guestNow()) runCatching { safety.get().acceptLegal(SafetyRepository.TERMS, TERMS_VERSION) }
            val change = AccountSwitchPolicy.classify(previousId, wasGuest, auth.currentUserOrNull()?.id, guestNow())
            if (change == AccountChange.OTHER_ACCOUNT && previousId != null) {
                AppLogger.warn("account_switched_without_signout")
                localCleaner.get().stopActivity()
                vaultUnsent(previousId)
                wiper.get().wipeData()
                preferences.clearLocalCopy()
                return@whileSwitchingAccount change
            }
            if (guestSession == null || guestNow()) return@whileSwitchingAccount null
            val merged = (1..MERGE_ATTEMPTS).any {
                runCatching { functions.get().mergeGuest(guestSession.accessToken) }.getOrDefault(false)
            }
            if (!merged) {
                AppLogger.warn("guest_merge_failed_restored")
                // Sous le verrou des invités : la déconnexion intermédiaire (« NotAuthenticated ») ne
                // doit pas faire créer un nouvel invité qui remplacerait celui qu'on rétablit.
                guestCreation.withLock {
                    attempt("guest_restore_signout_failed") { auth.signOut() }
                    if (auth.currentSessionOrNull() != null) {
                        attempt("guest_restore_clear_failed") { auth.clearSession() }
                    }
                    auth.importSession(guestSession)
                }
                throw GuestMergeFailedException()
            }
            guestPushRefusals = 0
            wiper.get().wipeData()
            val accountId = auth.currentUserOrNull()?.id
            if (leftovers.isNotEmpty() && guestId != null && accountId != null) {
                leftovers.forEach { write ->
                    pendingDao.get().insert(
                        write.copy(
                            seq = 0,
                            rowId = write.rowId.replace(guestId, accountId),
                            payload = write.payload.replace(guestId, accountId),
                            attempts = 0,
                            nextAttemptAt = 0,
                            lastError = null
                        )
                    )
                }
            }
            AppLogger.info("guest_switched carried=${leftovers.size}")
            AccountChange.GUEST_MERGE
        }
        if (switched == AccountChange.OTHER_ACCOUNT) localCleaner.get().clearCaches()
        // Relecture complète du compte (curseurs remis à zéro ci-dessus).
        if (switched != null) runCatching { syncCoordinator.get().sync() }
    }

    /** Refus consécutifs faute d'avoir pu envoyer la file de l'invité (voir [fromGuest]). */
    @Volatile
    private var guestPushRefusals = 0

    /**
     * Cas A (design §9.5) : révocation serveur des montres et `/auth/logout` AVANT la déconnexion
     * locale. Hors ligne, la révocation échoue mais la déconnexion locale a lieu quand même.
     *
     * « Mon frigo » : versé dans le compte et envoyé (push borné, hors ligne il part à la prochaine
     * connexion), puis effacé du téléphone une fois la session fermée ; la connexion suivante le relit.
     * Ensuite, un nouvel invité est créé : l'application reste utilisable sans compte.
     */
    override suspend fun signOut() {
        if (guestNow()) return
        // Durci le 2026-11-08 : chaque étape peut échouer (montre hors de portée, hors ligne) sans
        // empêcher la suite ; la copie locale du compte est TOUJOURS effacée.
        attempt("signout_watch_disconnect_failed") { watchAuthCoordinator.disconnectAllWatches() }
        attempt("signout_fridge_legacy_failed") { fridgeLegacy.migrate() }
        localCleaner.get().stopActivity()
        val userId = auth.currentUserOrNull()?.id
        syncCoordinator.get().whileSwitchingAccount {
            runCatching { withTimeoutOrNull(PUSH_TIMEOUT_MS) { pushAll() } }
            if (userId != null) vaultUnsent(userId)
            try {
                auth.signOut()
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                // Hors ligne, `/logout` échoue et la session restait sur le téléphone : on la
                // ferme localement (le jeton expire de lui-même côté serveur).
                AppLogger.warn("signout_remote_failed type=${e::class.simpleName}")
                attempt("signout_local_clear_failed") { auth.clearSession() }
            }
            wiper.get().wipeData()
            preferences.clearLocalCopy()
        }
        localCleaner.get().clearCaches()
        ensureSession()
    }

    /**
     * Hors ligne : ce qui n'est pas parti va au coffre chiffré de [userId], réinjecté à la prochaine
     * connexion de CE compte (revue du 2026-11-08 : ces modifications étaient perdues).
     */
    private suspend fun vaultUnsent(userId: String) {
        val leftovers = pendingDao.get().allOrdered()
        if (leftovers.isEmpty()) return
        attempt("signout_vault_failed") {
            vault.get().store(
                userId,
                leftovers.map { VaultEntry(it.tableName, it.rowId, it.op.name, it.payload, it.updatedAt, it.seq) }
            )
            AppLogger.info("signout_unsent_saved count=${leftovers.size}")
        }
    }

    private suspend inline fun attempt(code: String, block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            AppLogger.warn("$code type=${e::class.simpleName}")
        }
    }

    /**
     * « Supprimer mon compte » / « Supprimer mes données » (invité), exigé par Google Play et le RGPD :
     * montres déconnectées, puis suppression serveur (photos, puis compte et données en cascade).
     * La copie locale n'est effacée QU'APRÈS le succès serveur ; un échec laisse tout intact.
     * Ensuite, un nouvel invité est créé : l'application reste utilisable.
     */
    suspend fun deleteAccount(): Boolean {
        if (!guestNow()) runCatching { watchAuthCoordinator.disconnectAllWatches() }
        if (!functions.get().deleteAccount()) return false
        localCleaner.get().stopActivity()
        wiper.get().wipe()
        preferences.clearLocalCopy()
        localCleaner.get().clearCaches()
        // Le compte n'existe plus : session locale effacée sans appel au serveur.
        runCatching { auth.clearSession() }
        ensureSession()
        return true
    }

    private companion object {
        const val PUSH_TIMEOUT_MS = 5_000L
        const val GUEST_PUSH_TIMEOUT_MS = 30_000L
        const val MERGE_ATTEMPTS = 3

        // Relecture de la session au démarrage (déchiffrement, rafraîchissement réseau) : large marge.
        const val SESSION_LOAD_TIMEOUT_MS = 20_000L
    }
}

/** Les données de l'invité n'ont pas pu être envoyées : connexion refusée pour ne rien perdre. */
class GuestDataNotSavedException : Exception("guest_data_not_saved")

/** La fusion de l'invité dans le compte a échoué : l'invité est rétabli, rien n'est perdu ; réessayer. */
class GuestMergeFailedException : Exception("guest_merge_failed")
