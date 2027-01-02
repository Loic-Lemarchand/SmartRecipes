package com.smartrecipes.mobile.premium

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.smartrecipes.shared.config.FeatureFlags
import com.smartrecipes.shared.data.auth.GuestToken
import com.smartrecipes.shared.logging.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.status.SessionStatus
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Ce qui arrive après la feuille d'achat de Google Play. */
sealed interface PurchaseEvent {
    /** Payé et vérifié par le serveur : le droit est ouvert. */
    data object Granted : PurchaseEvent

    /** Paiement en attente (espèces, virement) : le droit s'ouvrira à sa réception. */
    data object Pending : PurchaseEvent

    data object Cancelled : PurchaseEvent

    /** Payé, mais le serveur n'a pas pu le vérifier : nouvel essai au prochain démarrage. */
    data object VerifyLater : PurchaseEvent

    /** Achat refusé par le serveur (rattaché à un autre compte Faitout…). */
    data object Refused : PurchaseEvent

    /** Google Play absent, compte Google manquant, erreur de la boutique. */
    data object StoreError : PurchaseEvent
}

/**
 * Client Google Play Billing (bibliothèque 9.x, offre-payante.md §2) : formules, feuille d'achat,
 * vérification par le serveur de chaque achat. Rien ne se fait tant que [FeatureFlags.PREMIUM_BILLING]
 * est faux. L'accusé de réception est fait par le serveur (`verify-purchase`), pas ici.
 */
@Singleton
class PlayBilling @Inject constructor(
    @ApplicationContext context: Context,
    private val repository: PremiumRepository,
    private val auth: Auth
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectLock = Mutex()
    private val syncLock = Mutex()

    private val _events = MutableSharedFlow<PurchaseEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<PurchaseEvent> = _events.asSharedFlow()

    private val listener = PurchasesUpdatedListener { result, purchases ->
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK ->
                scope.launch { purchases.orEmpty().forEach { _events.emit(handle(it)) } }
            BillingClient.BillingResponseCode.USER_CANCELED -> _events.tryEmit(PurchaseEvent.Cancelled)
            // Déjà abonné (autre appareil) : on revérifie ce que Google connaît.
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> scope.launch { syncPurchases() }
            else -> {
                AppLogger.warn("billing_purchase_failed code=${result.responseCode}")
                _events.tryEmit(PurchaseEvent.StoreError)
            }
        }
    }

    private val client: BillingClient = BillingClient.newBuilder(context)
        .setListener(listener)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    init {
        if (FeatureFlags.PREMIUM_BILLING) {
            // Le droit suit le compte : relu à chaque connexion, effacé à la déconnexion.
            scope.launch {
                auth.sessionStatus
                    .map { (it as? SessionStatus.Authenticated)?.session?.user?.id }
                    .distinctUntilChanged()
                    .collect { userId ->
                        repository.clear()
                        if (userId != null) syncPurchases()
                    }
            }
        }
    }

    @Volatile
    private var details: ProductDetails? = null

    /** Formules à afficher (prix dans la devise de l'utilisateur) ; vide si la boutique ne répond pas. */
    suspend fun plans(): List<PremiumPlans.Plan> {
        if (!FeatureFlags.PREMIUM_BILLING || !connect()) return emptyList()
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(PremiumPlans.PRODUCT_ID)
                        .setProductType(BillingClient.ProductType.SUBS)
                        .build()
                )
            )
            .build()
        val product = suspendCancellableCoroutine { cont ->
            client.queryProductDetailsAsync(params) { result, found ->
                val list = if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    found.productDetailsList
                } else {
                    AppLogger.warn("billing_details_failed code=${result.responseCode}")
                    emptyList()
                }
                cont.resume(list.firstOrNull { it.productId == PremiumPlans.PRODUCT_ID })
            }
        }
        details = product
        val offers = product?.subscriptionOfferDetails.orEmpty().map { offer ->
            PremiumPlans.Offer(
                basePlanId = offer.basePlanId,
                offerId = offer.offerId,
                offerToken = offer.offerToken,
                phases = offer.pricingPhases.pricingPhaseList.map {
                    PremiumPlans.Phase(it.priceAmountMicros, it.formattedPrice, it.billingPeriod)
                }
            )
        }
        return PremiumPlans.plans(offers)
    }

    /** Ouvre la feuille d'achat de Google Play pour [plan]. Faux si impossible (boutique absente). */
    fun launch(activity: Activity, plan: PremiumPlans.Plan): Boolean {
        val product = details ?: return false
        val userId = auth.currentUserOrNull()?.id ?: return false
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(
                    BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(product)
                        .setOfferToken(plan.offerToken)
                        .build()
                )
            )
            // Rattache l'achat au compte Faitout : le serveur refuse un jeton présenté par un autre compte.
            .setObfuscatedAccountId(PremiumPlans.obfuscatedAccountId(userId))
            .build()
        val result = client.launchBillingFlow(activity, params)
        return result.responseCode == BillingClient.BillingResponseCode.OK
    }

    /**
     * Au démarrage et après connexion : fait revérifier par le serveur chaque abonnement que Google
     * Play connaît sur ce téléphone (renouvellement, nouvel appareil, achat resté sans réponse).
     */
    suspend fun syncPurchases() {
        if (!FeatureFlags.PREMIUM_BILLING) return
        // Un invité n'achète pas (le serveur refuserait) : il faut un compte.
        val session = auth.currentSessionOrNull() ?: return
        if (GuestToken.isAnonymous(session.accessToken)) return
        // Démarrage : connexion et retour au premier plan arrivent ensemble ; un seul passage suffit.
        if (!syncLock.tryLock()) return
        try {
            syncNow()
        } finally {
            syncLock.unlock()
        }
    }

    private suspend fun syncNow() {
        repository.refresh()
        if (!connect()) return
        val params = QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()
        val purchases = suspendCancellableCoroutine { cont ->
            client.queryPurchasesAsync(params) { result, list ->
                cont.resume(if (result.responseCode == BillingClient.BillingResponseCode.OK) list else emptyList())
            }
        }
        purchases.forEach { handle(it) }
    }

    private suspend fun handle(purchase: Purchase): PurchaseEvent {
        if (purchase.purchaseState == Purchase.PurchaseState.PENDING) return PurchaseEvent.Pending
        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) return PurchaseEvent.StoreError
        @Suppress("DEPRECATION")
        val productId = purchase.products.firstOrNull() ?: PremiumPlans.PRODUCT_ID
        return when (val outcome = repository.verify(productId, purchase.purchaseToken)) {
            is VerifyOutcome.Done -> if (outcome.status.premium) PurchaseEvent.Granted else PurchaseEvent.Pending
            is VerifyOutcome.Refused -> PurchaseEvent.Refused
            VerifyOutcome.Retry -> PurchaseEvent.VerifyLater
        }
    }

    /** Connexion au service Google Play (une seule à la fois) ; faux si indisponible. */
    private suspend fun connect(): Boolean = connectLock.withLock {
        if (client.isReady) return@withLock true
        suspendCancellableCoroutine { cont ->
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    val ok = result.responseCode == BillingClient.BillingResponseCode.OK
                    if (!ok) AppLogger.warn("billing_setup_failed code=${result.responseCode}")
                    if (cont.isActive) cont.resume(ok)
                }

                override fun onBillingServiceDisconnected() {
                    // Reconnexion automatique (enableAutoServiceReconnection).
                    if (cont.isActive) cont.resume(false)
                }
            })
        }
    }
}
