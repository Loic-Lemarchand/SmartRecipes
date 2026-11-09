package com.smartrecipes.mobile.account

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.components.ScreenHeader
import com.smartrecipes.shared.i18n.AppLocale

/**
 * Pages légales (préparation de la publication, 2026-11-07). Les mêmes fichiers sont publiés sur
 * GitHub Pages (`docs/site/`, adresse donnée à Google Play) et intégrés à l'application
 * (`assets/legal/<langue>/`) : lisibles hors ligne, dans la langue de l'application.
 */
enum class LegalPage(val file: String, @StringRes val title: Int, val translated: Boolean = true) {
    PRIVACY("privacy.html", R.string.legal_privacy),
    TERMS("terms.html", R.string.legal_terms),
    LEGAL_NOTICE("legal-notice.html", R.string.legal_notice),
    COMMUNITY_RULES("community-rules.html", R.string.legal_community_rules),
    LICENSES("licenses.html", R.string.legal_licenses, translated = false);

    /** Fichier intégré : `legal/fr/terms.html`, ou `legal/licenses.html` (page bilingue). */
    fun assetUrl(language: String = AppLocale.contentLanguage()): String =
        if (translated) "$ASSETS/$language/$file" else "$ASSETS/$file"

    companion object {
        private const val ASSETS = "file:///android_asset/legal"

        fun fromRoute(name: String?): LegalPage = entries.firstOrNull { it.name == name } ?: PRIVACY
    }
}

/** Lecteur des pages légales : liens internes dans la page, liens externes dans le navigateur. */
@Composable
fun LegalScreen(page: LegalPage, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().statusBarsPadding()) {
        ScreenHeader(title = stringResource(page.title), onBack = onBack)
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    // Pages statiques : ni JavaScript, ni accès réseau depuis la page.
                    settings.javaScriptEnabled = false
                    settings.allowFileAccess = false
                    settings.blockNetworkLoads = true
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val url = request.url
                            if (url.scheme == "file") return false
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url.toString()))) }
                            return true
                        }
                    }
                    loadUrl(page.assetUrl())
                }
            }
        )
    }
}

/**
 * Premier lancement (invité, sans écran de connexion) : information sur les conditions et la
 * politique de confidentialité, une seule fois par version des conditions, sans bloquer l'application.
 */
@Composable
fun FirstLaunchLegalNotice(onOpen: (LegalPage) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(NOTICE_PREFS, Context.MODE_PRIVATE) }
    var shown by remember { mutableStateOf(prefs.getInt(NOTICE_KEY, 0) < TERMS_VERSION) }
    if (!shown) return
    fun close() {
        prefs.edit().putInt(NOTICE_KEY, TERMS_VERSION).apply()
        shown = false
    }
    AlertDialog(
        onDismissRequest = ::close,
        title = { Text(stringResource(R.string.legal_notice_welcome_title)) },
        text = {
            Column {
                Text(stringResource(R.string.legal_notice_welcome))
                Row {
                    TextButton(onClick = {
                        close()
                        onOpen(LegalPage.TERMS)
                    }) { Text(stringResource(R.string.legal_terms)) }
                    TextButton(onClick = {
                        close()
                        onOpen(LegalPage.PRIVACY)
                    }) { Text(stringResource(R.string.legal_privacy)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = ::close) { Text(stringResource(R.string.legal_notice_ok)) } }
    )
}

/** Version des conditions d'utilisation : à augmenter quand elles changent (nouvelle information). */
const val TERMS_VERSION = 1
private const val NOTICE_PREFS = "legal"
private const val NOTICE_KEY = "notice_seen_version"
