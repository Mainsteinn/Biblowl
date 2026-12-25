package dev.mainstein.biblowl.ui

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
import dev.mainstein.biblowl.R

/** "Paper": warm paper ground, ink text, terracotta accent, deep teal second accent. */
object Paper {
    val ground = Color(0xFFF4F6FA)
    val surface = Color(0xFFFFFFFF)
    val ink = Color(0xFF14202E)
    val muted = Color(0xFF5B6778)
    val clay = Color(0xFF1F3A5F)
    val teal = Color(0xFF4F86C6)
    val line = Color(0xFFDCE3EC)

    val nightGround = Color(0xFF0F1620)
    val nightSurface = Color(0xFF18212D)
    val nightInk = Color(0xFFE6ECF3)
    val nightMuted = Color(0xFF9AA8B9)
    val nightClay = Color(0xFF8FB6EC)
    val nightTeal = Color(0xFF6FA3EC)
    val nightLine = Color(0xFF2A3644)
}

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun fraunces(weight: Int) = Font(
    R.font.fraunces, weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.Setting("opsz", 48f)),
)

val Display = FontFamily(fraunces(600), fraunces(700))

private val light = lightColorScheme(
    primary = Paper.clay, onPrimary = Color.White, primaryContainer = Color(0xFFD6E2F2), onPrimaryContainer = Color(0xFF0B1E35),
    secondary = Paper.teal, onSecondary = Color.White, secondaryContainer = Color(0xFFDCE9F8), onSecondaryContainer = Color(0xFF0E2A4A),
    background = Paper.ground, onBackground = Paper.ink, surface = Paper.ground, onSurface = Paper.ink,
    surfaceVariant = Color(0xFFE7ECF3), onSurfaceVariant = Paper.muted, outline = Color(0xFF8794A6), outlineVariant = Paper.line,
    surfaceContainerLowest = Paper.surface, surfaceContainerLow = Color(0xFFF9FAFC), surfaceContainer = Color(0xFFEDF1F7),
    surfaceContainerHigh = Color(0xFFE7ECF3), surfaceContainerHighest = Color(0xFFDFE6EF),
    tertiary = Color(0xFF8A6A2B), error = Color(0xFFB3261E),
)

private val dark = darkColorScheme(
    primary = Paper.nightClay, onPrimary = Color(0xFF0B1E35), primaryContainer = Color(0xFF1F3A5F), onPrimaryContainer = Color(0xFFD6E2F2),
    secondary = Paper.nightTeal, onSecondary = Color(0xFF0B1E35), secondaryContainer = Color(0xFF1E3550), onSecondaryContainer = Color(0xFFDCE9F8),
    background = Paper.nightGround, onBackground = Paper.nightInk, surface = Paper.nightGround, onSurface = Paper.nightInk,
    surfaceVariant = Color(0xFF222D3A), onSurfaceVariant = Paper.nightMuted, outline = Color(0xFF7A889A), outlineVariant = Paper.nightLine,
    surfaceContainerLowest = Color(0xFF0A0F16), surfaceContainerLow = Color(0xFF131B25), surfaceContainer = Paper.nightSurface,
    surfaceContainerHigh = Color(0xFF202B38), surfaceContainerHighest = Color(0xFF2A3644),
    tertiary = Color(0xFFD8B46A),
)

@Composable
fun ShelfTheme(mode: String = "system", dynamic: Boolean = false, content: @Composable () -> Unit) {
    val isDark = when (mode) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    val context = androidx.compose.ui.platform.LocalContext.current
    val wallpaper = dynamic && android.os.Build.VERSION.SDK_INT >= 31
    val scheme = when {
        wallpaper && isDark -> androidx.compose.material3.dynamicDarkColorScheme(context)
        wallpaper -> androidx.compose.material3.dynamicLightColorScheme(context)
        isDark -> dark
        else -> light
    }
    val base = Typography()
    val type = base.copy(
        displaySmall = base.displaySmall.copy(fontFamily = Display, fontWeight = FontWeight.SemiBold),
        headlineLarge = base.headlineLarge.copy(fontFamily = Display, fontWeight = FontWeight.SemiBold),
        headlineMedium = base.headlineMedium.copy(fontFamily = Display, fontWeight = FontWeight.SemiBold),
        headlineSmall = base.headlineSmall.copy(fontFamily = Display, fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontFamily = Display, fontWeight = FontWeight.SemiBold),
        titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp),
    )
    MaterialTheme(colorScheme = scheme, typography = type, content = content)
}
