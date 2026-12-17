package dev.mainstein.openshelf.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.mainstein.openshelf.R

/** "Paper": warm paper ground, ink text, terracotta accent, deep teal second accent. */
object Paper {
    val ground = Color(0xFFF6F1E7)
    val surface = Color(0xFFFFFDF8)
    val ink = Color(0xFF1E1B16)
    val muted = Color(0xFF6B6152)
    val clay = Color(0xFFB4532A)
    val teal = Color(0xFF2F5D62)
    val line = Color(0xFFE4DACA)

    val nightGround = Color(0xFF15120E)
    val nightSurface = Color(0xFF211C16)
    val nightInk = Color(0xFFEFE6D8)
    val nightMuted = Color(0xFFB3A794)
    val nightClay = Color(0xFFE3875C)
    val nightTeal = Color(0xFF86B9BE)
    val nightLine = Color(0xFF3A3128)
}

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun fraunces(weight: Int) = Font(
    R.font.fraunces, weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.Setting("opsz", 48f)),
)

val Display = FontFamily(fraunces(600), fraunces(700))

private val light = lightColorScheme(
    primary = Paper.clay, onPrimary = Paper.surface, primaryContainer = Color(0xFFF3D9C8), onPrimaryContainer = Color(0xFF4A1E0A),
    secondary = Paper.teal, onSecondary = Paper.surface, secondaryContainer = Color(0xFFD3E4E3), onSecondaryContainer = Color(0xFF0F2A2D),
    background = Paper.ground, onBackground = Paper.ink, surface = Paper.ground, onSurface = Paper.ink,
    surfaceVariant = Color(0xFFEDE5D6), onSurfaceVariant = Paper.muted, outline = Color(0xFF9C907E), outlineVariant = Paper.line,
    surfaceContainerLowest = Paper.surface, surfaceContainerLow = Color(0xFFFBF7EF), surfaceContainer = Color(0xFFF2EBDD),
    surfaceContainerHigh = Color(0xFFEDE5D6), surfaceContainerHighest = Color(0xFFE7DECD),
    tertiary = Color(0xFF8A6A2B), error = Color(0xFFB3261E),
)

private val dark = darkColorScheme(
    primary = Paper.nightClay, onPrimary = Color(0xFF2B1005), primaryContainer = Color(0xFF5E2A12), onPrimaryContainer = Color(0xFFFFDBCB),
    secondary = Paper.nightTeal, onSecondary = Color(0xFF0B2427), secondaryContainer = Color(0xFF1F4245), onSecondaryContainer = Color(0xFFCDE7E9),
    background = Paper.nightGround, onBackground = Paper.nightInk, surface = Paper.nightGround, onSurface = Paper.nightInk,
    surfaceVariant = Color(0xFF2C251E), onSurfaceVariant = Paper.nightMuted, outline = Color(0xFF857A6A), outlineVariant = Paper.nightLine,
    surfaceContainerLowest = Color(0xFF100D0A), surfaceContainerLow = Color(0xFF1B1712), surfaceContainer = Paper.nightSurface,
    surfaceContainerHigh = Color(0xFF2A241D), surfaceContainerHighest = Color(0xFF342D25),
    tertiary = Color(0xFFD8B46A),
)

@Composable
fun ShelfTheme(mode: String = "system", content: @Composable () -> Unit) {
    val isDark = when (mode) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    val base = Typography()
    val type = base.copy(
        displaySmall = base.displaySmall.copy(fontFamily = Display, fontWeight = FontWeight.SemiBold),
        headlineLarge = base.headlineLarge.copy(fontFamily = Display, fontWeight = FontWeight.SemiBold),
        headlineMedium = base.headlineMedium.copy(fontFamily = Display, fontWeight = FontWeight.SemiBold),
        headlineSmall = base.headlineSmall.copy(fontFamily = Display, fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontFamily = Display, fontWeight = FontWeight.SemiBold),
        titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp),
    )
    MaterialTheme(colorScheme = if (isDark) dark else light, typography = type, content = content)
}
