package com.smartrecipes.mobile.share

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.smartrecipes.mobile.MainActivity
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.files.RecipeFileInbox
import com.smartrecipes.mobile.files.RecipeFiles
import com.smartrecipes.mobile.importing.ImageSizing
import com.smartrecipes.mobile.importing.ImportImageStore
import com.smartrecipes.mobile.importing.ImportUiState
import com.smartrecipes.mobile.importing.ShareRouter
import com.smartrecipes.mobile.importing.ShareTarget
import com.smartrecipes.mobile.kitchen.Kitchen
import com.smartrecipes.mobile.kitchen.previewTitle
import com.smartrecipes.mobile.ui.components.CookingPot
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.SecondaryButton
import com.smartrecipes.mobile.ui.components.asString
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme
import com.smartrecipes.shared.data.export.RecipeArchiveException
import com.smartrecipes.shared.domain.model.CookingSource
import com.smartrecipes.shared.domain.repository.AuthRepository
import com.smartrecipes.shared.i18n.UiText
import com.smartrecipes.shared.logging.AppLogger
import dagger.hilt.android.AndroidEntryPoint
import io.github.jan.supabase.auth.Auth
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Contenu d'un partage Android, avant routage (testable sans Android). */
object ShareIntents {
    /**
     * [streams] : `EXTRA_STREAM` (images, ou un fichier de recettes) ; [viewed] : le fichier ouvert
     * (`ACTION_VIEW`, « Ouvrir avec SmartRecipes »).
     */
    fun target(
        action: String?,
        type: String?,
        text: String?,
        subject: String?,
        streams: List<String>,
        viewed: String? = null
    ): ShareTarget = when {
        action == Intent.ACTION_VIEW -> viewed?.let { ShareTarget.RecipeFile(it) } ?: ShareTarget.Unsupported
        action == Intent.ACTION_SEND_MULTIPLE -> ShareRouter.routeImages(streams)
        action != Intent.ACTION_SEND -> ShareTarget.Unsupported
        type?.startsWith("image/") == true -> ShareRouter.routeImages(streams)
        type?.startsWith("video/") == true ->
            streams.firstOrNull()?.let { ShareTarget.Video(it) } ?: ShareTarget.Unsupported
        // Un fichier qui n'est ni du texte ni une image : peut-être un fichier de recettes (vérifié à la lecture).
        streams.isNotEmpty() && type?.startsWith("text/") != true -> ShareTarget.RecipeFile(streams.first())
        else -> {
            // Certaines applications mettent le titre dans le sujet et le lien seul dans le texte.
            val routed = ShareRouter.routeText(text)
            if (routed == ShareTarget.Unsupported && !subject.isNullOrBlank()) {
                ShareRouter.routeText(listOfNotNull(subject, text).joinToString("\n"))
            } else {
                routed
            }
        }
    }
}

/** État de la carte affichée pendant la réception d'un partage. */
sealed interface ShareUi {
    data object Working : ShareUi
    data class Started(val title: UiText) : ShareUi
    data object NotSignedIn : ShareUi
    data class Unsupported(val message: UiText) : ShareUi
}

/**
 * « Partager → SmartRecipes » (design §10.1) : un lien, un texte ou des captures d'écran partagés
 * depuis n'importe quelle application partent directement en cuisson. Une carte confirme, puis
 * l'utilisateur revient à l'application d'origine ; la recette l'attend dans la bibliothèque et
 * une notification annonce qu'elle est prête.
 */
@AndroidEntryPoint
class ShareReceiverActivity : ComponentActivity() {

    // Langue choisie dans l'application (avant Android 13 ; ensuite, le système s'en charge).
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.smartrecipes.shared.i18n.AppLanguageSettings.wrap(newBase))
    }

    @Inject lateinit var kitchen: Kitchen

    @Inject lateinit var images: ImportImageStore

    @Inject lateinit var auth: Auth

    @Inject lateinit var recipeFiles: RecipeFiles

    @Inject lateinit var recipeFileInbox: RecipeFileInbox

    @Inject lateinit var authRepository: AuthRepository

    private val ui = MutableStateFlow<ShareUi>(ShareUi.Working)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SmartRecipesTheme {
                val state by ui.asStateFlow().collectAsStateWithLifecycle()
                ShareCard(state = state, onOpenApp = ::openApp, onClose = ::finish)
            }
        }
        if (savedInstanceState == null) {
            lifecycleScope.launch {
                ui.value = handle(intent)
                if (ui.value is ShareUi.Started) {
                    delay(AUTO_CLOSE_MILLIS)
                    finish()
                }
            }
        }
    }

    private suspend fun handle(intent: Intent): ShareUi {
        runCatching { auth.awaitInitialization() }
        // Application sans compte : un invité est créé si besoin (hors ligne au premier lancement : échec).
        authRepository.ensureSession()
        if (auth.currentUserOrNull() == null) return ShareUi.NotSignedIn

        val streams = buildList {
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let { add(it.toString()) }
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                ?.forEach { add(it.toString()) }
        }.distinct()
        val target = ShareIntents.target(
            intent.action,
            intent.type,
            intent.getStringExtra(Intent.EXTRA_TEXT),
            intent.getStringExtra(Intent.EXTRA_SUBJECT),
            streams,
            viewed = intent.data?.toString()
        )
        val job = when (target) {
            // Lu ici : le droit de lecture du fichier ne dure que le temps de cette activité.
            is ShareTarget.RecipeFile -> return openRecipeFile(Uri.parse(target.uri))
            is ShareTarget.Url -> kitchen.start(CookingSource.LINK, target.url)
            is ShareTarget.Text -> kitchen.start(CookingSource.TEXT, target.text.take(ImportUiState.MAX_TEXT))
            is ShareTarget.Images -> {
                // Les droits de lecture des images partagées ne durent que le temps de cette activité.
                val paths = target.uris.take(ImageSizing.MAX_IMAGES).mapNotNull { images.add(Uri.parse(it)) }
                if (paths.isEmpty()) return ShareUi.Unsupported(UiText.of(R.string.share_images_unreadable))
                kitchen.start(CookingSource.IMAGES, paths.joinToString("\n"))
            }
            is ShareTarget.Video -> {
                // Lue ici aussi (droit de lecture limité à cette activité) : images clés, puis import photo.
                val paths = images.addVideoFrames(Uri.parse(target.uri))
                if (paths.isEmpty()) return ShareUi.Unsupported(UiText.of(R.string.share_video_unreadable))
                kitchen.start(CookingSource.IMAGES, paths.joinToString("\n"))
            }
            ShareTarget.Unsupported ->
                return ShareUi.Unsupported(UiText.of(R.string.share_nothing))
        }
        AppLogger.info("share_cooking_started source=${job.source}")
        return ShareUi.Started(job.previewTitle())
    }

    /** Fichier de recettes : lu, puis l'application s'ouvre sur son aperçu. */
    private suspend fun openRecipeFile(uri: Uri): ShareUi = try {
        recipeFileInbox.put(recipeFiles.read(uri), open = true)
        openApp()
        ShareUi.Working
    } catch (e: RecipeArchiveException) {
        ShareUi.Unsupported(RecipeFiles.message(e.problem))
    }

    private fun openApp() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    private companion object {
        const val AUTO_CLOSE_MILLIS = 2_500L
    }
}

@Composable
private fun ShareCard(state: ShareUi, onOpenApp: () -> Unit, onClose: () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.32f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClose
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        AnimatedVisibility(visible = shown, enter = slideInVertically { it } + fadeIn()) {
            Surface(
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().clickable(enabled = false) {}
            ) {
                Column(
                    Modifier.navigationBarsPadding().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (state) {
                        ShareUi.Working -> {
                            CircularProgressIndicator()
                            Text(stringResource(R.string.share_preparing), style = MaterialTheme.typography.titleMedium)
                        }
                        is ShareUi.Started -> {
                            CookingPot(size = 88.dp)
                            Text(stringResource(R.string.share_cooking), style = MaterialTheme.typography.titleLarge)
                            Text(
                                state.title.asString() + "\n" + stringResource(R.string.share_notified),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                SecondaryButton("OK", onClick = onClose, modifier = Modifier.weight(1f))
                                PrimaryButton(
                                    stringResource(R.string.open),
                                    onClick = onOpenApp,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        ShareUi.NotSignedIn -> {
                            Text(
                                stringResource(R.string.share_sign_in_first),
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                stringResource(R.string.share_sign_in_detail),
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center
                            )
                            PrimaryButton(
                                stringResource(R.string.share_open_app),
                                onClick = onOpenApp,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        is ShareUi.Unsupported -> {
                            Text(
                                stringResource(R.string.share_import_failed),
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                state.message.asString(),
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center
                            )
                            SecondaryButton(
                                stringResource(R.string.close),
                                onClick = onClose,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}
