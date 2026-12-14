package com.smartrecipes.mobile.files

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.components.PrimaryButton
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.SecondaryButton

/** Type d'enregistrement neutre : un type ZIP ferait ajouter « .zip » au nom par certains stockages. */
private const val SAVE_MIME_TYPE = "application/octet-stream"

/**
 * Fichier exporté : « Partager… » (feuille de partage du système) ou « Enregistrer sur le
 * téléphone » (sélecteur de dossier). [onSave] reçoit l'emplacement choisi.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportSheet(file: ExportedFile, onSave: (android.net.Uri) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(SAVE_MIME_TYPE)) { uri ->
        if (uri != null) onSave(uri)
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            Modifier
                .navigationBarsPadding()
                .padding(horizontal = ScreenPadding)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                pluralStringResource(R.plurals.export_ready, file.count, file.count),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                file.name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                stringResource(R.string.export_detail),
                style = MaterialTheme.typography.bodyMedium
            )
            if (file.missingPhotos > 0) {
                Text(
                    if (file.missingPhotos == 1) {
                        pluralStringResource(R.plurals.export_missing_photos, 1, 1)
                    } else {
                        pluralStringResource(R.plurals.export_missing_photos, file.missingPhotos, file.missingPhotos)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            PrimaryButton(
                stringResource(R.string.share_dots),
                icon = Icons.Rounded.Share,
                onClick = {
                    try {
                        context.startActivity(RecipeFiles.shareIntent(context, file))
                    } catch (_: ActivityNotFoundException) {
                        // Aucune application de partage : rester sur la feuille (« Enregistrer » reste possible).
                        return@PrimaryButton
                    }
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth()
            )
            SecondaryButton(
                stringResource(R.string.export_save_phone),
                onClick = {
                    try {
                        saver.launch(file.name)
                    } catch (_: ActivityNotFoundException) {
                        onDismiss()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
