package com.smartrecipes.mobile.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.smartrecipes.mobile.R
import com.smartrecipes.mobile.photos.RecipeImageLoader
import com.smartrecipes.mobile.ui.theme.SmartRecipesTheme
import com.smartrecipes.mobile.ui.theme.Tint
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlin.math.absoluteValue

/** Marge horizontale commune des écrans. */
val ScreenPadding = 20.dp

/**
 * Bouton rond de 44 dp (cible tactile) avec une seule icône. Sans bordure ([bordered] faux), il est
 * posé sur une photo : fond « verre » de la marque et légère ombre, pour rester lisible (2026-12-13).
 */
@Composable
fun CircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color? = null,
    contentColor: Color? = null,
    bordered: Boolean = true
) {
    val interaction = remember { MutableInteractionSource() }
    val brand = SmartRecipesTheme.brand
    Surface(
        onClick = onClick,
        modifier = modifier.size(44.dp).scaledBy(pressScale(interaction)),
        interactionSource = interaction,
        shape = CircleShape,
        color = containerColor ?: if (bordered) MaterialTheme.colorScheme.surfaceContainerLowest else brand.glass,
        contentColor = contentColor ?: if (bordered) MaterialTheme.colorScheme.onSurface else brand.onGlass,
        shadowElevation = if (bordered) 0.dp else 4.dp,
        border = if (bordered) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(22.dp))
        }
    }
}

/** En-tête d'écran : retour facultatif, sur-titre, titre, actions à droite. */
@Composable
fun ScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    large: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = ScreenPadding, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        onBack?.let {
            CircleIconButton(
                Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.back),
                onClick = it
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // Grand en-tête d'onglet (refonte 2026-12-13) : sur-titre basilic, titre en grand, comme l'accueil.
            subtitle?.let {
                Text(
                    it,
                    style = if (large) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodySmall,
                    color = if (large) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                title,
                style = if (large) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() }
            )
        }
        actions()
    }
}

/** Teinte stable d'une recette sans photo, dérivée de son identifiant. */
@Composable
fun tintFor(seed: String): Tint {
    val tints = SmartRecipesTheme.brand.tints
    return tints[seed.hashCode().absoluteValue % tints.size]
}

/**
 * Vignette d'une recette : sa photo ([imagePath], bucket privé, mise en cache) si elle en a une,
 * sinon fond teinté et pictogramme (aussi affichés pendant le chargement).
 */
@Composable
fun RecipeThumb(
    seed: String,
    modifier: Modifier = Modifier,
    iconSize: Dp = 40.dp,
    cornerRadius: Dp = 18.dp,
    imagePath: String? = null
) {
    val tint = tintFor(seed)
    val image = rememberRecipeImage(imagePath)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(tint.background),
        contentAlignment = Alignment.Center
    ) {
        if (image != null) {
            Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(
                Icons.Rounded.Restaurant,
                contentDescription = null,
                tint = tint.content,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface RecipeImageEntryPoint {
    fun recipeImageLoader(): RecipeImageLoader
}

/** Image d'une recette chargée hors du fil principal ; null sans chemin, en aperçu ou en attendant. */
@Composable
fun rememberRecipeImage(path: String?): ImageBitmap? {
    if (path == null || LocalInspectionMode.current) return null
    val context = LocalContext.current
    val loader = remember {
        EntryPointAccessors.fromApplication(context.applicationContext, RecipeImageEntryPoint::class.java)
            .recipeImageLoader()
    }
    val image by produceState(loader.cached(path), path) { value = loader.load(path) }
    return image
}

/** Petite tuile « libellé / valeur » (temps, difficulté, portions), avec une icône facultative. */
@Composable
fun MetaTile(label: String, value: String, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        icon?.let {
            Icon(
                it,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 4.dp).size(18.dp)
            )
        }
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(value, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Libellé de section en petites capitales. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        modifier = modifier,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/** Bouton principal pleine largeur, 56 dp, avec état de chargement. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null
) {
    val interaction = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        modifier = modifier.height(56.dp).scaledBy(pressScale(interaction)),
        shape = CircleShape,
        interactionSource = interaction,
        contentPadding = PaddingValues(horizontal = 20.dp)
    ) {
        when {
            loading -> CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary
            )
            icon != null -> Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        }
        if (loading || icon != null) Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** Bouton secondaire assorti à [PrimaryButton]. */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val interaction = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(56.dp).scaledBy(pressScale(interaction)),
        shape = CircleShape,
        interactionSource = interaction,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        contentPadding = PaddingValues(horizontal = 20.dp)
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** État vide centré : pastille avec icône, titre, message, actions. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit = {}
) {
    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Pastille entourée d'un halo à deux teintes de marque (refonte 2026-12-13).
        val brand = SmartRecipesTheme.brand
        Box(
            modifier = Modifier
                .size(136.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(brand.glowStart, brand.glowEnd))),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(88.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(40.dp)
                )
            }
        }
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(4.dp))
        actions()
    }
}

/** « 35 min », « 1 h », « 1 h 15 » (format de la langue courante). */
@Composable
fun formatDuration(minutes: Int): String = when {
    minutes < 60 -> stringResource(R.string.duration_minutes, minutes)
    minutes % 60 == 0 -> stringResource(R.string.duration_hours, minutes / 60)
    else -> stringResource(R.string.duration_hours_minutes, minutes / 60, minutes % 60)
}
