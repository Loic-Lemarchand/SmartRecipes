package com.smartrecipes.mobile.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Palette « Basil & Saffron » : basilic pour les actions, safran pour l'accent chaud (import,
// minuteurs), tomate pour les favoris et les erreurs. Contrastes texte ≥ 4,5:1.

internal val LightColors = lightColorScheme(
    primary = Color(0xFF2E6B47),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCEBDF),
    onPrimaryContainer = Color(0xFF123822),
    secondary = Color(0xFF8A5A12),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF7E6C6),
    onSecondaryContainer = Color(0xFF4A3209),
    tertiary = Color(0xFFC2412D),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF6D9CF),
    onTertiaryContainer = Color(0xFF5C1A0B),
    error = Color(0xFFC2412D),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF6D9CF),
    onErrorContainer = Color(0xFF5C1A0B),
    background = Color(0xFFFBFBF8),
    onBackground = Color(0xFF17201A),
    surface = Color(0xFFFBFBF8),
    onSurface = Color(0xFF17201A),
    surfaceVariant = Color(0xFFF1F2EC),
    onSurfaceVariant = Color(0xFF5B655E),
    outline = Color(0xFFB9C0B7),
    outlineVariant = Color(0xFFE2E5DE),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF6F7F2),
    surfaceContainer = Color(0xFFF1F2EC),
    surfaceContainerHigh = Color(0xFFECEDE7),
    surfaceContainerHighest = Color(0xFFE6E8E1)
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFF7FC59A),
    onPrimary = Color(0xFF0E2A19),
    primaryContainer = Color(0xFF1F3A2A),
    onPrimaryContainer = Color(0xFFCDEBD6),
    secondary = Color(0xFFE8A33D),
    onSecondary = Color(0xFF2B1C04),
    secondaryContainer = Color(0xFF4A3209),
    onSecondaryContainer = Color(0xFFF7E6C6),
    tertiary = Color(0xFFE9785A),
    onTertiary = Color(0xFF3A0F04),
    tertiaryContainer = Color(0xFF5C1A0B),
    onTertiaryContainer = Color(0xFFF6D9CF),
    error = Color(0xFFF2896F),
    onError = Color(0xFF3A0F04),
    errorContainer = Color(0xFF5C1A0B),
    onErrorContainer = Color(0xFFF6D9CF),
    background = Color(0xFF111613),
    onBackground = Color(0xFFEEF2EC),
    surface = Color(0xFF111613),
    onSurface = Color(0xFFEEF2EC),
    surfaceVariant = Color(0xFF222B25),
    onSurfaceVariant = Color(0xFFA3AEA6),
    outline = Color(0xFF46514A),
    outlineVariant = Color(0xFF2E3831),
    surfaceContainerLowest = Color(0xFF0C100D),
    surfaceContainerLow = Color(0xFF161C18),
    surfaceContainer = Color(0xFF1A211C),
    surfaceContainerHigh = Color(0xFF222B25),
    surfaceContainerHighest = Color(0xFF2A332D)
)

/** Fond teinté d'une vignette de recette sans photo, et la couleur de son pictogramme. */
@Immutable
data class Tint(val background: Color, val content: Color)

/** Couleurs de marque hors du schéma Material 3. */
@Immutable
data class BrandColors(
    /** Safran : bouton « Importer », minuteurs. */
    val accent: Color,
    val onAccent: Color,
    /** Vignettes sans photo : tomate, basilic, safran, avoine. */
    val tints: List<Tint>
)

internal val LightBrand = BrandColors(
    accent = Color(0xFFE8A33D),
    onAccent = Color(0xFF17201A),
    tints = listOf(
        Tint(Color(0xFFF6D9CF), Color(0xFF8C3A22)),
        Tint(Color(0xFFDCEBDF), Color(0xFF2E6B47)),
        Tint(Color(0xFFF7E6C6), Color(0xFF8A5A12)),
        Tint(Color(0xFFE9E1D3), Color(0xFF6B5636))
    )
)

internal val DarkBrand = BrandColors(
    accent = Color(0xFFE8A33D),
    onAccent = Color(0xFF17201A),
    tints = listOf(
        Tint(Color(0xFF3A2620), Color(0xFFF2B6A3)),
        Tint(Color(0xFF1F3A2A), Color(0xFFA7DDB9)),
        Tint(Color(0xFF3A2D14), Color(0xFFF2CB8A)),
        Tint(Color(0xFF302A21), Color(0xFFD9C7A8))
    )
)

val LocalBrandColors = staticCompositionLocalOf { LightBrand }
