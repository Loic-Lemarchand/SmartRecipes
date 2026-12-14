package com.smartrecipes.mobile.detail

import androidx.compose.foundation.clickable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.UriHandler
import java.net.URI

/** Adresse web ouvrable (http ou https) ; sinon null (texte saisi à la main, lien d'application…). */
internal fun webUrl(url: String?): String? {
    val clean = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val scheme = runCatching { URI(clean).scheme?.lowercase() }.getOrNull()
    return clean.takeIf { scheme == "http" || scheme == "https" }
}

/** Nom affiché d'une source sans nom : le domaine (« marmiton.org »). */
internal fun sourceHost(url: String?): String? =
    webUrl(url)?.let { runCatching { URI(it).host }.getOrNull() }?.removePrefix("www.")?.takeIf { it.isNotBlank() }

/** Source de la recette cliquable quand c'est une page web (N12, audit N1). */
internal fun Modifier.sourceLink(url: String?, label: String, uriHandler: UriHandler): Modifier {
    val target = webUrl(url) ?: return this
    return clickable(onClickLabel = label) { runCatching { uriHandler.openUri(target) } }
}
