package com.smartrecipes.mobile.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.ui.components.AiSpinner
import com.smartrecipes.mobile.ui.components.AiThinking
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.shared.domain.ai.NutritionEstimate
import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Recipe

fun dietLabel(flag: DietFlag): String = when (flag) {
    DietFlag.VEGETARIAN -> "Végétarien"
    DietFlag.VEGAN -> "Végan"
    DietFlag.GLUTEN_FREE -> "Sans gluten"
    DietFlag.LACTOSE_FREE -> "Sans lactose"
    DietFlag.NUT_FREE -> "Sans fruits à coque"
    DietFlag.PORK_FREE -> "Sans porc"
}

/** Étiquettes de la recette (les filtres de la bibliothèque), en puces. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagsRow(recipe: Recipe, modifier: Modifier = Modifier) {
    if (recipe.tags.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        recipe.tags.take(MAX_TAGS).forEach { Chip(it, colors.surfaceContainerHigh, colors.onSurfaceVariant) }
    }
}

private const val MAX_TAGS = 12

@Composable
private fun Chip(text: String, background: Color, content: Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = content,
        modifier = Modifier
            .background(background, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp)
    )
}

/** Raccourci sur une recette sans photo, en mode IA avancée : générer son illustration. */
@Composable
fun IllustrateShortcut(onIllustrate: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onIllustrate,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        modifier = modifier
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("Illustrer", style = MaterialTheme.typography.labelLarge)
        }
    }
}

/**
 * Voile sur la photo pendant l'envoi, ou pendant que l'IA dessine l'illustration ([ai]) : animation
 * bien visible et messages, l'attente pouvant durer une vingtaine de secondes.
 */
@Composable
fun PhotoBusyOverlay(modifier: Modifier = Modifier, ai: Boolean = false) {
    Box(modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f)), contentAlignment = Alignment.Center) {
        if (ai) {
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
                AiThinking(
                    listOf("L’IA dessine votre recette…", "Elle choisit les couleurs…", "Encore un instant…"),
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                    size = 56.dp
                )
            }
            return@Box
        }
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("Préparation de l’image…", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** Feuille « Photo de la recette » : appareil photo, galerie, illustration IA, retrait. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoSheet(
    hasPhoto: Boolean,
    heavyAi: Boolean,
    onDismiss: () -> Unit,
    onTakePhoto: () -> Unit,
    onPick: () -> Unit,
    onIllustrate: () -> Unit,
    onRemove: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            Text(
                "Photo de la recette",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp)
            )
            SheetRow(Icons.Outlined.CameraAlt, "Prendre une photo", "Le plat terminé, par exemple") {
                onDismiss()
                onTakePhoto()
            }
            SheetRow(Icons.Outlined.AddPhotoAlternate, "Choisir dans la galerie", null) {
                onDismiss()
                onPick()
            }
            if (heavyAi) {
                SheetRow(
                    Icons.Rounded.AutoAwesome,
                    "Générer une illustration",
                    "Dessin simple d’après la recette · IA avancée"
                ) {
                    onDismiss()
                    onIllustrate()
                }
            }
            if (hasPhoto) {
                SheetRow(Icons.Outlined.DeleteOutline, "Retirer la photo", null, danger = true) {
                    onDismiss()
                    onRemove()
                }
            }
        }
    }
}

@Composable
private fun SheetRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val tint = if (danger) colors.error else colors.onSurface
    Surface(onClick = onClick, color = Color.Transparent) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = if (danger) tint else colors.primary)
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall, color = tint)
                subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
            }
        }
    }
}

/** Carte IA avancée de la fiche : nutrition estimée par personne, étiquettes proposées. */
@Composable
fun AiToolsCard(
    nutrition: NutritionUi,
    enriching: Boolean,
    onEstimate: () -> Unit,
    onSuggestTags: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = colors.primary)
                Text("IA avancée", style = MaterialTheme.typography.titleSmall)
            }
            when (nutrition) {
                is NutritionUi.Ready -> NutritionGrid(nutrition.estimate)
                is NutritionUi.Failed ->
                    Text(nutrition.message, style = MaterialTheme.typography.bodySmall, color = colors.error)
                else -> Unit
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (nutrition !is NutritionUi.Ready) {
                    ToolButton(
                        Icons.Outlined.LocalFireDepartment,
                        "Nutrition",
                        loading = nutrition == NutritionUi.Loading,
                        onClick = onEstimate
                    )
                }
                ToolButton(Icons.Rounded.Sell, "Étiquettes", loading = enriching, onClick = onSuggestTags)
            }
        }
    }
}

@Composable
private fun ToolButton(icon: ImageVector, label: String, loading: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = !loading) {
        if (loading) {
            AiSpinner(size = 20.dp)
        } else {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        Text(label, modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun NutritionGrid(estimate: NutritionEstimate) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            "Par personne (estimation pour ${estimate.servings} pers.)",
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "${estimate.kcal}" to "kcal",
                "${estimate.proteinG} g" to "protéines",
                "${estimate.carbsG} g" to "glucides",
                "${estimate.fatG} g" to "lipides"
            ).forEach { (value, label) ->
                Column(
                    Modifier
                        .weight(1f)
                        .background(colors.surfaceContainer, RoundedCornerShape(12.dp))
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(value, style = MaterialTheme.typography.titleSmall)
                    Text(label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
            }
        }
        estimate.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
    }
}
