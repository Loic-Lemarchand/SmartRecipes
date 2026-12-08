package com.smartrecipes.mobile.detail

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.rounded.AddShoppingCart
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.ui.components.AiSpinner
import com.smartrecipes.mobile.ui.components.AiThinking
import com.smartrecipes.mobile.ui.components.ScreenPadding
import com.smartrecipes.mobile.ui.components.asString
import com.smartrecipes.shared.domain.ai.NutritionEstimate
import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.model.Recipe

@StringRes
fun dietLabel(flag: DietFlag): Int = when (flag) {
    DietFlag.VEGETARIAN -> R.string.diet_vegetarian
    DietFlag.VEGAN -> R.string.diet_vegan
    DietFlag.GLUTEN_FREE -> R.string.diet_gluten_free
    DietFlag.LACTOSE_FREE -> R.string.diet_lactose_free
    DietFlag.NUT_FREE -> R.string.diet_nut_free
    DietFlag.PORK_FREE -> R.string.diet_pork_free
}

/** Étiquettes de la recette (les filtres de la bibliothèque), en puces ; [onTag] : puce touchée. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagsRow(recipe: Recipe, modifier: Modifier = Modifier, onTag: ((String) -> Unit)? = null) {
    if (recipe.tags.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        recipe.tags.take(MAX_TAGS).forEach { tag ->
            Chip(tag, colors.surfaceContainerHigh, colors.onSurfaceVariant, onClick = onTag?.let { { it(tag) } })
        }
    }
}

private const val MAX_TAGS = 12

@Composable
private fun Chip(text: String, background: Color, content: Color, onClick: (() -> Unit)? = null) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = content,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .background(background, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp)
    )
}

/**
 * Raccourci sur une recette sans photo : photo libre de droits. L'illustration par l'IA a été
 * retirée le 2026-12-03 (rendu jugé laid).
 */
@Composable
fun CoverShortcuts(onFreePhoto: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ShortcutChip(Icons.Outlined.ImageSearch, stringResource(R.string.photo_free_short), onFreePhoto)
    }
}

@Composable
private fun ShortcutChip(icon: ImageVector, label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.labelLarge)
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
                    listOf(
                        stringResource(R.string.photo_ai_drawing_1),
                        stringResource(R.string.photo_ai_drawing_2),
                        stringResource(R.string.photo_ai_drawing_3)
                    ),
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
                Text(stringResource(R.string.photo_preparing), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/**
 * Feuille « Photo de la recette » : appareil photo, galerie, photo libre de droits, illustration IA,
 * retrait.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoSheet(
    hasPhoto: Boolean,
    onDismiss: () -> Unit,
    onTakePhoto: () -> Unit,
    onPick: () -> Unit,
    onFreePhoto: () -> Unit,
    onRemove: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            Text(
                stringResource(R.string.photo_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp)
            )
            SheetRow(
                Icons.Outlined.CameraAlt,
                stringResource(R.string.photo_take),
                stringResource(R.string.photo_take_detail)
            ) {
                onDismiss()
                onTakePhoto()
            }
            SheetRow(Icons.Outlined.AddPhotoAlternate, stringResource(R.string.photo_pick), null) {
                onDismiss()
                onPick()
            }
            SheetRow(
                Icons.Outlined.ImageSearch,
                stringResource(R.string.photo_free),
                stringResource(R.string.photo_free_detail)
            ) {
                onDismiss()
                onFreePhoto()
            }
            if (hasPhoto) {
                SheetRow(Icons.Outlined.DeleteOutline, stringResource(R.string.photo_remove), null, danger = true) {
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

/**
 * Recette découpée sur le téléphone, sans IA (import gratuit, 2026-11-09) : à vérifier, ou à
 * faire relire par l'IA (un import du quota du jour).
 */
@Composable
fun LocalAnalysisCard(improving: Boolean, onImprove: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.detail_local_title), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.detail_local_body),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
            ToolButton(
                Icons.Rounded.AutoAwesome,
                stringResource(R.string.detail_local_improve),
                loading = improving,
                onClick = onImprove
            )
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
                Text(stringResource(R.string.ai_tools_title), style = MaterialTheme.typography.titleSmall)
            }
            when (nutrition) {
                is NutritionUi.Ready -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    NutritionGrid(nutrition.estimate)
                    Text(
                        stringResource(R.string.ai_nutrition_label),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
                is NutritionUi.Failed ->
                    Text(nutrition.message.asString(), style = MaterialTheme.typography.bodySmall, color = colors.error)
                else -> Unit
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (nutrition !is NutritionUi.Ready) {
                    ToolButton(
                        Icons.Outlined.LocalFireDepartment,
                        stringResource(R.string.ai_nutrition),
                        loading = nutrition == NutritionUi.Loading,
                        onClick = onEstimate
                    )
                }
                ToolButton(
                    Icons.Rounded.Sell,
                    stringResource(R.string.ai_tags),
                    loading = enriching,
                    onClick = onSuggestTags
                )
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
            pluralStringResource(R.plurals.ai_nutrition_per_person, estimate.servings, estimate.servings),
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "${estimate.kcal}" to stringResource(R.string.ai_kcal),
                stringResource(R.string.ai_grams, estimate.proteinG) to stringResource(R.string.ai_protein),
                stringResource(R.string.ai_grams, estimate.carbsG) to stringResource(R.string.ai_carbs),
                stringResource(R.string.ai_grams, estimate.fatG) to stringResource(R.string.ai_fat)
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

/**
 * « Ajouter aux courses » sous les ingrédients : les ingrédients cochés (déjà à la maison) ne sont
 * pas ajoutés ; les quantités suivent le nombre de personnes affiché.
 */
@Composable
fun AddToShoppingButton(haveCount: Int, adding: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = onClick, enabled = !adding, modifier = Modifier.fillMaxWidth()) {
            if (adding) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons.Rounded.AddShoppingCart, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Text(stringResource(R.string.detail_shopping_add), modifier = Modifier.padding(start = 8.dp))
        }
        Text(
            stringResource(
                if (haveCount > 0) R.string.detail_shopping_hint_checked else R.string.detail_shopping_hint
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
