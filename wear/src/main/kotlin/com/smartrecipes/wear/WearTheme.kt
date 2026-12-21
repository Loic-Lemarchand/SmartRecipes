package com.smartrecipes.wear

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme

/**
 * Palette de la montre : les couleurs de marque du téléphone (basilic, safran, tomate) sur fond noir,
 * avec les surfaces « papier » chaudes de sa refonte (2026-12-21).
 */
private val WearColors = ColorScheme(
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
    surfaceContainerLow = Color(0xFF1A1915),
    surfaceContainer = Color(0xFF25231E),
    surfaceContainerHigh = Color(0xFF312E29),
    onSurface = Color(0xFFF1EDE6),
    onSurfaceVariant = Color(0xFFC2BBAE),
    outline = Color(0xFF6B665C),
    outlineVariant = Color(0xFF3B3832),
    background = Color(0xFF000000),
    onBackground = Color(0xFFF1EDE6)
)

@Composable
fun SmartRecipesWearTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = WearColors, content = content)
}
