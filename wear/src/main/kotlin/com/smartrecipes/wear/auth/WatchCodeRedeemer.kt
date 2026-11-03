package com.smartrecipes.wear.auth

import android.os.Build
import com.smartrecipes.shared.wearauth.WatchRedeemResult
import com.smartrecipes.shared.wearauth.WatchSessionRedeemer
import javax.inject.Inject
import javax.inject.Singleton

/** [CodeRedeemer] de la montre : redeem + verifyOtp + register (design §9.3, §9.4). */
@Singleton
class WatchCodeRedeemer @Inject constructor(
    private val redeemer: WatchSessionRedeemer,
    private val messenger: PlayServicesPhoneMessenger,
) : CodeRedeemer {

    override suspend fun redeem(code: String): RedeemOutcome {
        // Sans id de nœud local, la Data Layer est indisponible : le code ne peut pas être lié.
        val nodeId = messenger.localNodeId() ?: return RedeemOutcome.CodeInvalid
        return when (redeemer.redeem(code, nodeId, deviceName())) {
            WatchRedeemResult.SUCCESS -> RedeemOutcome.Success
            WatchRedeemResult.CODE_INVALID -> RedeemOutcome.CodeInvalid
            WatchRedeemResult.OFFLINE -> RedeemOutcome.WatchOffline
        }
    }

    companion object {
        /** Nom affiché dans « Appareils connectés » (modèle, ≤ 80 caractères, §9.4). */
        fun deviceName(): String = Build.MODEL?.trim()?.takeIf { it.isNotEmpty() }?.take(80) ?: "Montre Wear OS"
    }
}
