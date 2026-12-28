package com.tpa.snakewars.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.tpa.snakewars.R

/** The same colours as style.css in :core, so the app and the game page look like one thing. */
object Chalkboard {
    val Surround = Color(0xFF0A2A25)
    val Board = Color(0xFF0E3A32)
    val Edge = Color(0xFF3F7D6F)
    val Chalk = Color(0xFFF4F7F2)
    val Dust = Color(0xFFA9C7BE)
    val Lemon = Color(0xFFFFF06B)
    val Coral = Color(0xFFEE4B42)
}

private val Colors = darkColorScheme(
    primary = Chalkboard.Lemon,
    onPrimary = Chalkboard.Surround,
    background = Chalkboard.Surround,
    onBackground = Chalkboard.Chalk,
    surface = Chalkboard.Surround,
    onSurface = Chalkboard.Chalk,
    onSurfaceVariant = Chalkboard.Dust,
    surfaceContainerHigh = Chalkboard.Board,
    outline = Chalkboard.Edge,
    outlineVariant = Chalkboard.Edge,
    error = Chalkboard.Coral,
)

@OptIn(ExperimentalTextApi::class)
private val Fredoka = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold).map {
        Font(R.font.fredoka, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
    },
)

private val Type = Typography().run {
    copy(
        headlineSmall = headlineSmall.copy(fontFamily = Fredoka, fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontFamily = Fredoka, fontWeight = FontWeight.SemiBold),
        bodyLarge = bodyLarge.copy(fontFamily = Fredoka, fontWeight = FontWeight.Medium),
        bodyMedium = bodyMedium.copy(fontFamily = Fredoka, fontWeight = FontWeight.Medium),
        bodySmall = bodySmall.copy(fontFamily = Fredoka, fontWeight = FontWeight.Medium),
        labelLarge = labelLarge.copy(fontFamily = Fredoka, fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun SnakeWarsTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, typography = Type, content = content)
}
