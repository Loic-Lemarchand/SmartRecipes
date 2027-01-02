package com.smartrecipes.shared.config

/** Adresses du site public de Faitout (Cloudflare Pages, `web/site`). */
object SiteLinks {
    const val SITE = "https://smartrecipes.pages.dev"

    /**
     * Page « Nouveau mot de passe » ouverte depuis l'e-mail « Mot de passe oublié » (N15). Doit rester
     * dans les adresses de redirection autorisées d'Auth (tout ce qui est sous `SITE/app/`).
     */
    const val PASSWORD_RESET = "$SITE/app/reset"

    /** Page « Adresse confirmée » ouverte depuis l'e-mail de validation d'un nouveau compte. */
    const val EMAIL_CONFIRMED = "$SITE/app/confirmed"
}
