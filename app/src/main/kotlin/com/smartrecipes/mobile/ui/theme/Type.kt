// FontVariation (graisse d'une police variable) est encore marqué expérimental dans Compose.
@file:OptIn(ExperimentalTextApi::class)

package com.smartrecipes.mobile.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.smartrecipes.mobile.R

// Polices variables embarquées (OFL, voir assets/licenses) : Bricolage Grotesque pour les titres,
// DM Sans pour le texte. Une instance par graisse utilisée.

private fun bricolage(weight: FontWeight) = Font(
    R.font.bricolage_grotesque,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight))
)

private fun dmSans(weight: FontWeight) = Font(
    R.font.dm_sans,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight))
)

val DisplayFamily = FontFamily(bricolage(FontWeight.Medium), bricolage(FontWeight.Bold))

val BodyFamily = FontFamily(dmSans(FontWeight.Normal), dmSans(FontWeight.Medium), dmSans(FontWeight.Bold))

private fun display(size: Int, line: Int, weight: FontWeight = FontWeight.Bold, tracking: Double = 0.0) = TextStyle(
    fontFamily = DisplayFamily,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tracking.em
)

private fun body(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = BodyFamily,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp
)

val AppTypography = Typography(
    displaySmall = display(36, 40, tracking = -0.02),
    headlineLarge = display(32, 38, tracking = -0.016),
    headlineMedium = display(28, 34, tracking = -0.014),
    headlineSmall = display(24, 30, tracking = -0.012),
    titleLarge = display(20, 26),
    titleMedium = display(17, 22, FontWeight.Medium),
    titleSmall = body(15, 20, FontWeight.Bold),
    bodyLarge = body(16, 24),
    bodyMedium = body(15, 22),
    bodySmall = body(13, 18),
    labelLarge = body(15, 20, FontWeight.Bold),
    labelMedium = body(13, 18, FontWeight.Medium),
    labelSmall = body(12, 16, FontWeight.Medium)
)
