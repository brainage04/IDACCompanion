package com.brainage04.idaccompanion.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brainage04.idaccompanion.resources.Res
import com.brainage04.idaccompanion.resources.noto_sans_jp_bold
import com.brainage04.idaccompanion.resources.noto_sans_jp_medium
import com.brainage04.idaccompanion.resources.noto_sans_jp_regular
import org.jetbrains.compose.resources.Font

/** Layout tokens. Every gutter, gap and row height in the app comes from here, so columns share edges. */
object Space {
    val gutter = 16.dp
    val gap = 12.dp
    val tight = 8.dp
    val hairline = 4.dp
    val section = 24.dp
    val rowMinHeight = 72.dp
    val control = 48.dp
    val field = 56.dp
}

/** Motion tokens: fades under 200 ms, ease-out on entry. */
object Motion {
    const val FADE_MS = 160
    const val SWAP_MS = 200
}

/** Colours for things Material has no role for: class badges and gap states. */
@Immutable
class Extras(
    val dh: Color,
    val onDh: Color,
    val ar: Color,
    val onAr: Color,
    val hc: Color,
    val onHc: Color,
    val gold: Color,
    val silver: Color,
    val bronze: Color,
    val faster: Color,
)

val LocalExtras = staticCompositionLocalOf<Extras> { error("IdacTheme not applied") }

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFF6A4D),
    onPrimary = Color(0xFF2A0A02),
    primaryContainer = Color(0xFF4A1C12),
    onPrimaryContainer = Color(0xFFFFCABD),
    secondary = Color(0xFF6FB7E9),
    onSecondary = Color(0xFF06263B),
    secondaryContainer = Color(0xFF16384F),
    onSecondaryContainer = Color(0xFFC6E6FA),
    tertiary = Color(0xFF7FD6A2),
    onTertiary = Color(0xFF05301B),
    tertiaryContainer = Color(0xFF17402B),
    onTertiaryContainer = Color(0xFFC4F0D5),
    error = Color(0xFFFF8A80),
    background = Color(0xFF0D0F12),
    onBackground = Color(0xFFE8EAED),
    surface = Color(0xFF121519),
    onSurface = Color(0xFFE8EAED),
    surfaceVariant = Color(0xFF21272E),
    onSurfaceVariant = Color(0xFFA3ACB7),
    surfaceContainerLowest = Color(0xFF0A0C0E),
    surfaceContainerLow = Color(0xFF161A1F),
    surfaceContainer = Color(0xFF1A1F25),
    surfaceContainerHigh = Color(0xFF21272E),
    surfaceContainerHighest = Color(0xFF2A313A),
    outline = Color(0xFF5E6873),
    outlineVariant = Color(0xFF2B323A),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFFB83A20),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDBD2),
    onPrimaryContainer = Color(0xFF3F0E03),
    secondary = Color(0xFF1F6A9A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCCE5F7),
    onSecondaryContainer = Color(0xFF031F33),
    tertiary = Color(0xFF1F7A47),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFC8EFD8),
    onTertiaryContainer = Color(0xFF032714),
    error = Color(0xFFB3261E),
    background = Color(0xFFF7F5F3),
    onBackground = Color(0xFF1B1D20),
    surface = Color(0xFFFBF9F7),
    onSurface = Color(0xFF1B1D20),
    surfaceVariant = Color(0xFFE9E5E1),
    onSurfaceVariant = Color(0xFF555B63),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF3F0ED),
    surfaceContainer = Color(0xFFEEEAE6),
    surfaceContainerHigh = Color(0xFFE8E4DF),
    surfaceContainerHighest = Color(0xFFE1DDD8),
    outline = Color(0xFF8A9199),
    outlineVariant = Color(0xFFD6D1CB),
)

private fun extras(dark: Boolean, scheme: ColorScheme) = Extras(
    dh = scheme.primaryContainer, onDh = scheme.onPrimaryContainer,
    ar = scheme.secondaryContainer, onAr = scheme.onSecondaryContainer,
    hc = scheme.tertiaryContainer, onHc = scheme.onTertiaryContainer,
    gold = if (dark) Color(0xFFE9C46A) else Color(0xFF9A6B00),
    silver = if (dark) Color(0xFFB8C2CC) else Color(0xFF5F6B76),
    bronze = if (dark) Color(0xFFD08A5B) else Color(0xFF8E4A1C),
    faster = scheme.tertiary,
)

private val Base = Typography()

private fun Typography.withFamily(family: FontFamily) = Typography(
    displayLarge = displayLarge.copy(fontFamily = family),
    displayMedium = displayMedium.copy(fontFamily = family),
    displaySmall = displaySmall.copy(fontFamily = family),
    headlineLarge = headlineLarge.copy(fontFamily = family),
    headlineMedium = headlineMedium.copy(fontFamily = family),
    headlineSmall = headlineSmall.copy(fontFamily = family),
    titleLarge = titleLarge.copy(fontFamily = family),
    titleMedium = titleMedium.copy(fontFamily = family),
    titleSmall = titleSmall.copy(fontFamily = family),
    bodyLarge = bodyLarge.copy(fontFamily = family),
    bodyMedium = bodyMedium.copy(fontFamily = family),
    bodySmall = bodySmall.copy(fontFamily = family),
    labelLarge = labelLarge.copy(fontFamily = family),
    labelMedium = labelMedium.copy(fontFamily = family),
    labelSmall = labelSmall.copy(fontFamily = family),
)

private val AppTypography = Typography(
    headlineSmall = Base.headlineSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 30.sp),
    titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = Base.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = Base.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = Base.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = Base.labelLarge.copy(fontWeight = FontWeight.Medium),
)

/** Same glyph outlines on every platform. Noto Sans CJK JP subset (Latin, kana and the kanji the data uses), weights 400, 500 and 700. */
@Composable
private fun appFontFamily() = FontFamily(
    Font(Res.font.noto_sans_jp_regular, FontWeight.Normal),
    Font(Res.font.noto_sans_jp_medium, FontWeight.Medium),
    Font(Res.font.noto_sans_jp_bold, FontWeight.Bold),
)

/** Times and counts line up in columns. */
val NumericStyle = TextStyle(fontFeatureSettings = "tnum")

@Composable
fun isDarkTheme(darkTheme: Boolean? = null): Boolean = darkTheme ?: isSystemInDarkTheme()

@Composable
fun IdacTheme(darkTheme: Boolean? = null, content: @Composable () -> Unit) {
    val dark = isDarkTheme(darkTheme)
    val scheme = if (dark) DarkColors else LightColors
    androidx.compose.runtime.CompositionLocalProvider(LocalExtras provides extras(dark, scheme)) {
        val family = appFontFamily()
        val typography = remember(family) { AppTypography.withFamily(family) }
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}
