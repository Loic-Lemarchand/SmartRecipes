package com.smartrecipes.mobile.account

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.auth.AuthRepositoryImpl
import com.smartrecipes.shared.config.FeatureFlags
import com.smartrecipes.shared.data.export.GdprExporter
import com.smartrecipes.shared.data.remote.StorageDataSource
import com.smartrecipes.shared.domain.repository.CollectionRepository
import com.smartrecipes.shared.domain.repository.PreferencesRepository
import com.smartrecipes.shared.domain.repository.RecipeRepository
import com.smartrecipes.shared.domain.repository.ShoppingRepository
import com.smartrecipes.shared.logging.AppLogger
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** État de « Mes données » : export prêt à partager, suppression en cours ou échouée. */
data class AccountDataUiState(
    val exporting: Boolean = false,
    val exportFile: File? = null,
    val exportFailed: Boolean = false,
    val confirmingDelete: Boolean = false,
    val deleting: Boolean = false,
    val deleteFailed: Boolean = false,
    val deleted: Boolean = false
)

/**
 * « Mes données » (RGPD, exigence Google Play) : export JSON de tout le contenu de l'utilisateur
 * (recettes, collections, courses, préférences et frigo) et suppression définitive du compte, ou des
 * données d'un invité. Photos : chemin + lien signé (valable 1 h), jamais le binaire.
 */
@HiltViewModel
class AccountDataViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val recipes: RecipeRepository,
    private val collections: CollectionRepository,
    private val shopping: ShoppingRepository,
    private val preferences: PreferencesRepository,
    private val storage: StorageDataSource,
    private val exporter: GdprExporter,
    private val auth: AuthRepositoryImpl
) : ViewModel() {

    private val _state = MutableStateFlow(AccountDataUiState())
    val state: StateFlow<AccountDataUiState> = _state.asStateFlow()

    fun export() {
        if (_state.value.exporting) return
        _state.update { it.copy(exporting = true, exportFailed = false, exportFile = null) }
        viewModelScope.launch {
            val file = try {
                buildExportFile()
            } catch (e: CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                AppLogger.warn("data_export_failed", e)
                null
            }
            _state.update { it.copy(exporting = false, exportFile = file, exportFailed = file == null) }
        }
    }

    fun exportShown() = _state.update { it.copy(exportFile = null) }

    private suspend fun buildExportFile(): File {
        val allRecipes = recipes.observeAll().first()
        val lists = shopping.observeLists().first()
        val items = lists.flatMap { shopping.observeItems(it.id).first() }
        val paths = allRecipes.flatMap { listOfNotNull(it.imagePath, it.thumbPath) }.distinct()
        // Liens signés résolus d'avance (l'export est pur) ; hors ligne, chemin seul.
        val signed = paths.associateWith { path -> runCatching { storage.signedUrl(path) }.getOrDefault("") }
        val export = exporter.buildExport(
            exportedAtIso = Instant.now().toString(),
            recipes = allRecipes,
            collections = collections.observeAll().first(),
            shoppingLists = lists,
            preferences = preferences.observePreferences().first(),
            signedUrlFor = { signed[it].orEmpty() },
            shoppingItems = items
        )
        return withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, EXPORTS).apply { mkdirs() }
            File(dir, EXPORT_NAME).apply { writeText(exporter.encode(export)) }
        }
    }

    fun askDelete(open: Boolean) = _state.update { it.copy(confirmingDelete = open, deleteFailed = false) }

    fun delete() {
        if (_state.value.deleting) return
        _state.update { it.copy(deleting = true, deleteFailed = false) }
        viewModelScope.launch {
            val ok = runCatching { auth.deleteAccount() }.getOrDefault(false)
            _state.update {
                it.copy(deleting = false, deleteFailed = !ok, deleted = ok, confirmingDelete = !ok)
            }
        }
    }

    fun deletedShown() = _state.update { it.copy(deleted = false) }

    companion object {
        private const val EXPORTS = "exports"
        private const val EXPORT_NAME = "faitout-mes-donnees.json"
        private const val AUTHORITY_SUFFIX = ".files"

        fun shareIntent(context: Context, file: File): Intent {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}$AUTHORITY_SUFFIX", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri(file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            return Intent.createChooser(send, context.getString(R.string.data_export_chooser))
        }
    }
}

/** Carte « Mes données » : exporter, supprimer (compte, ou données de l'invité). */
@Composable
fun AccountDataCard(
    guest: Boolean,
    state: AccountDataUiState,
    onExport: () -> Unit,
    onAskDelete: () -> Unit,
    onExportShown: () -> Unit
) {
    val context = LocalContext.current
    LaunchedEffect(state.exportFile) {
        state.exportFile?.let {
            runCatching { context.startActivity(AccountDataViewModel.shareIntent(context, it)) }
            onExportShown()
        }
    }
    SettingsCard {
        AccountRow(
            Icons.Outlined.Download,
            stringResource(if (state.exporting) R.string.data_exporting else R.string.data_export),
            stringResource(if (state.exportFailed) R.string.data_export_failed else R.string.data_export_detail),
            onClick = onExport
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        AccountRow(
            Icons.Outlined.DeleteForever,
            stringResource(if (guest) R.string.data_delete_guest else R.string.data_delete_account),
            stringResource(if (guest) R.string.data_delete_guest_detail else R.string.data_delete_account_detail),
            onClick = onAskDelete,
            tint = MaterialTheme.colorScheme.error,
            showChevron = false
        )
    }
}

/** Confirmation : le mot à saisir est traduit (« SUPPRIMER », « DELETE »). */
@Composable
fun DeleteDataDialog(guest: Boolean, state: AccountDataUiState, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val word = stringResource(R.string.data_delete_word)
    var typed by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { if (!state.deleting) onDismiss() },
        title = { Text(stringResource(if (guest) R.string.data_delete_guest else R.string.data_delete_account)) },
        text = {
            Column {
                Text(stringResource(if (guest) R.string.data_delete_guest_warning else R.string.data_delete_warning))
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.data_delete_type, word)) },
                    modifier = Modifier.fillMaxWidth()
                )
                if (state.deleteFailed) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.data_delete_failed),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = !state.deleting && typed.trim().equals(word, ignoreCase = true)
            ) {
                Text(
                    stringResource(if (state.deleting) R.string.data_deleting else R.string.data_delete_confirm),
                    color = MaterialTheme.colorScheme.error
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !state.deleting) { Text(stringResource(R.string.cancel)) }
        }
    )
}

/** Carte « Informations légales » : pages intégrées, lisibles hors ligne. */
@Composable
fun LegalCard(onOpen: (LegalPage) -> Unit) {
    SettingsCard {
        // Communauté coupée (FeatureFlags.COMMUNITY_IN_APP) : pas de règles de la communauté à lire.
        val pages = LegalPage.entries.filter { it != LegalPage.COMMUNITY_RULES || FeatureFlags.COMMUNITY_IN_APP }
        pages.forEachIndexed { index, page ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            AccountRow(
                icon = when (page) {
                    LegalPage.PRIVACY -> Icons.Outlined.PrivacyTip
                    LegalPage.TERMS -> Icons.Outlined.Description
                    LegalPage.LEGAL_NOTICE -> Icons.Outlined.Gavel
                    LegalPage.COMMUNITY_RULES -> Icons.Outlined.Groups
                    LegalPage.LICENSES -> Icons.Outlined.Info
                },
                title = stringResource(page.title),
                subtitle = stringResource(
                    when (page) {
                        LegalPage.PRIVACY -> R.string.legal_privacy_detail
                        LegalPage.TERMS -> R.string.legal_terms_detail
                        LegalPage.LEGAL_NOTICE -> R.string.legal_notice_detail
                        LegalPage.COMMUNITY_RULES -> R.string.legal_community_rules_detail
                        LegalPage.LICENSES -> R.string.legal_licenses_detail
                    }
                ),
                onClick = { onOpen(page) }
            )
        }
    }
}

@Composable
internal fun SettingsCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column { content() }
    }
}
