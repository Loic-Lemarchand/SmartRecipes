package com.smartrecipes.wear

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme

/** Palette « Basil & Saffron » de la montre (fond noir, basilic clair, safran pour les minuteurs). */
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
    surfaceContainer = Color(0xFF1A211C),
    surfaceContainerHigh = Color(0xFF222B25),
    onSurface = Color(0xFFEEF2EC),
    onSurfaceVariant = Color(0xFFA3AEA6),
    outline = Color(0xFF46514A),
    outlineVariant = Color(0xFF2E3831),
    background = Color(0xFF000000),
    onBackground = Color(0xFFEEF2EC)
)

@Composable
fun SmartRecipesWearTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = WearColors, content = content)
}
