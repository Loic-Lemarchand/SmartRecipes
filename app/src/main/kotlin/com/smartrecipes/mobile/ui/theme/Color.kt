package com.smartrecipes.mobile.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Palette « Basil & Saffron » : basilic pour les actions, safran pour l'accent chaud (import,
// minuteurs), tomate pour les favoris et les erreurs. Contrastes texte ≥ 4,5:1.
// Refonte de l'interface (2026-12-13) : fonds « papier » crème et gris chauds (encre 1C1B17) au lieu
// des gris verdâtres, pour une ambiance de cuisine plus chaleureuse ; mêmes teintes de marque.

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
    background = Color(0xFFFAF7F2),
    onBackground = Color(0xFF1C1B17),
    surface = Color(0xFFFAF7F2),
    onSurface = Color(0xFF1C1B17),
    surfaceVariant = Color(0xFFF0ECE4),
    onSurfaceVariant = Color(0xFF615C52),
    outline = Color(0xFFBDB6A8),
    outlineVariant = Color(0xFFE6E0D5),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF6F2EB),
    surfaceContainer = Color(0xFFF0ECE4),
    surfaceContainerHigh = Color(0xFFEAE5DC),
    surfaceContainerHighest = Color(0xFFE4DED3)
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
    background = Color(0xFF13120F),
    onBackground = Color(0xFFF1EDE6),
    surface = Color(0xFF13120F),
    onSurface = Color(0xFFF1EDE6),
    surfaceVariant = Color(0xFF26241F),
    onSurfaceVariant = Color(0xFFB3AC9F),
    outline = Color(0xFF4C4841),
    outlineVariant = Color(0xFF302D28),
    surfaceContainerLowest = Color(0xFF0E0D0B),
    surfaceContainerLow = Color(0xFF1A1915),
    surfaceContainer = Color(0xFF201E1A),
    surfaceContainerHigh = Color(0xFF282621),
    surfaceContainerHighest = Color(0xFF312E29)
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
    val tints: List<Tint>,
    /** Pastilles posées sur une photo (durée d'une carte, boutons de la fiche) : fond et texte. */
    val glass: Color,
    val onGlass: Color,
    /** Halo de l'en-tête d'accueil : deux teintes très douces fondues l'une dans l'autre. */
    val glowStart: Color,
    val glowEnd: Color
)

internal val LightBrand = BrandColors(
    accent = Color(0xFFE8A33D),
    onAccent = Color(0xFF17201A),
    tints = listOf(
        Tint(Color(0xFFF6D9CF), Color(0xFF8C3A22)),
        Tint(Color(0xFFDCEBDF), Color(0xFF2E6B47)),
        Tint(Color(0xFFF7E6C6), Color(0xFF8A5A12)),
        Tint(Color(0xFFE9E1D3), Color(0xFF6B5636))
    ),
    glass = Color(0xEBFFFFFF),
    onGlass = Color(0xFF1C1B17),
    glowStart = Color(0xFFE3EFE4),
    glowEnd = Color(0xFFF9EBD2)
)

internal val DarkBrand = BrandColors(
    accent = Color(0xFFE8A33D),
    onAccent = Color(0xFF17201A),
    tints = listOf(
        Tint(Color(0xFF3A2620), Color(0xFFF2B6A3)),
        Tint(Color(0xFF1F3A2A), Color(0xFFA7DDB9)),
        Tint(Color(0xFF3A2D14), Color(0xFFF2CB8A)),
        Tint(Color(0xFF302A21), Color(0xFFD9C7A8))
    ),
    glass = Color(0xD91C1B17),
    onGlass = Color(0xFFF1EDE6),
    glowStart = Color(0xFF1B2A20),
    glowEnd = Color(0xFF2E2414)
)

val LocalBrandColors = staticCompositionLocalOf { LightBrand }
