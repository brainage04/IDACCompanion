package com.brainage04.idaccompanion.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CutCornerShape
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
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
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

/** Clipped plates and slanted ribbons borrowed from the arcade cabinet UI. */
val PanelShape: Shape = CutCornerShape(topEnd = 12.dp, bottomStart = 12.dp)
val SmallShape: Shape = CutCornerShape(topEnd = 8.dp, bottomStart = 8.dp)

/** A parallelogram with both vertical sides leaning the same way. */
class SlantShape(private val slant: Dp) : Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val s = with(density) { slant.toPx() }.coerceAtMost(size.width / 2f)
        val path = Path().apply {
            moveTo(s, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width - s, size.height)
            lineTo(0f, size.height)
            close()
        }
        return Outline.Generic(path)
    }
}

/** Colours for things Material has no role for: class badges, grades, ribbons and gap states. */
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
    val onPodium: Color,
    val faster: Color,
    val amber: Color,
    val amberBright: Color,
    val onAmber: Color,
    val signalRed: Color,
    val cyan: Color,
    val onCyan: Color,
    val paper: Color,
    val onPaper: Color,
)

val LocalExtras = staticCompositionLocalOf<Extras> { error("IdacTheme not applied") }

/** Arcade display faces: heavy oblique caps for titles, tabular numerals for times and totals. */
@Immutable
class ArcadeType(
    val display: TextStyle,
    val heading: TextStyle,
    val number: TextStyle,
    val numberBig: TextStyle,
    val badge: TextStyle,
    val ribbon: TextStyle,
)

val LocalArcadeType = staticCompositionLocalOf<ArcadeType> { error("IdacTheme not applied") }

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFC400),
    onPrimary = Color(0xFF17120A),
    primaryContainer = Color(0xFF4A3A00),
    onPrimaryContainer = Color(0xFFFFE9A8),
    secondary = Color(0xFF29D3FF),
    onSecondary = Color(0xFF04202C),
    secondaryContainer = Color(0xFF0E3A4F),
    onSecondaryContainer = Color(0xFFC6EFFF),
    tertiary = Color(0xFF4BE38A),
    onTertiary = Color(0xFF052A14),
    tertiaryContainer = Color(0xFF15402A),
    onTertiaryContainer = Color(0xFFC4F0D5),
    error = Color(0xFFFF5A6A),
    background = Color(0xFF0A111E),
    onBackground = Color(0xFFF4F7FB),
    surface = Color(0xFF101A2B),
    onSurface = Color(0xFFF4F7FB),
    surfaceVariant = Color(0xFF1B2B45),
    onSurfaceVariant = Color(0xFF9FB2CC),
    surfaceContainerLowest = Color(0xFF070C16),
    surfaceContainerLow = Color(0xFF0D1626),
    surfaceContainer = Color(0xFF16233A),
    surfaceContainerHigh = Color(0xFF1F2F4A),
    surfaceContainerHighest = Color(0xFF2A3D5C),
    outline = Color(0xFF4A6288),
    outlineVariant = Color(0xFF2B3E5C),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFFA07000),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFE08A),
    onPrimaryContainer = Color(0xFF2A1E00),
    secondary = Color(0xFF006C93),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFC6E7F5),
    onSecondaryContainer = Color(0xFF031E2B),
    tertiary = Color(0xFF1F7A47),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFC8EFD8),
    onTertiaryContainer = Color(0xFF032714),
    error = Color(0xFFB3261E),
    background = Color(0xFFE7EEF6),
    onBackground = Color(0xFF131A24),
    surface = Color(0xFFF7FAFD),
    onSurface = Color(0xFF131A24),
    surfaceVariant = Color(0xFFD9E3F0),
    onSurfaceVariant = Color(0xFF4A5B72),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF2F7FC),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFEDF3FA),
    surfaceContainerHighest = Color(0xFFDFE9F4),
    outline = Color(0xFF9AB0CC),
    outlineVariant = Color(0xFFC9D6E6),
)

private fun extras(dark: Boolean, scheme: ColorScheme) = if (dark) Extras(
    dh = Color(0xFF1E7BFF), onDh = Color(0xFFFFFFFF),
    ar = Color(0xFFFF8A1F), onAr = Color(0xFF1A0D00),
    hc = Color(0xFFE5383B), onHc = Color(0xFFFFFFFF),
    gold = Color(0xFFFFD24A),
    silver = Color(0xFFC9D4E0),
    bronze = Color(0xFFDA9057),
    onPodium = Color(0xFF14110A),
    faster = scheme.tertiary,
    amber = Color(0xFFFFC400),
    amberBright = Color(0xFFFFE24A),
    onAmber = Color(0xFF17120A),
    signalRed = Color(0xFFE5383B),
    cyan = Color(0xFF21C7FF),
    onCyan = Color(0xFF04202C),
    paper = Color(0xFFEFE7D2),
    onPaper = Color(0xFF1A1812),
) else Extras(
    dh = Color(0xFF155FCC), onDh = Color(0xFFFFFFFF),
    ar = Color(0xFFB85E00), onAr = Color(0xFFFFFFFF),
    hc = Color(0xFFC62A2F), onHc = Color(0xFFFFFFFF),
    gold = Color(0xFF8A6400),
    silver = Color(0xFF586573),
    bronze = Color(0xFF8E4A1C),
    onPodium = Color(0xFFFFFFFF),
    faster = scheme.tertiary,
    amber = Color(0xFFF2B600),
    amberBright = Color(0xFFFFD23F),
    onAmber = Color(0xFF1A1200),
    signalRed = Color(0xFFC62A2F),
    cyan = Color(0xFF007FAD),
    onCyan = Color(0xFFFFFFFF),
    paper = Color(0xFFF3EDDC),
    onPaper = Color(0xFF1A1812),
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
    headlineSmall = Base.headlineSmall.copy(fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp),
    titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.Bold),
    bodyLarge = Base.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = Base.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = Base.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = Base.labelLarge.copy(fontWeight = FontWeight.Bold),
)

private fun arcadeType(family: FontFamily) = ArcadeType(
    display = TextStyle(fontFamily = family, fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic, fontSize = 23.sp, lineHeight = 27.sp, letterSpacing = 1.4.sp),
    heading = TextStyle(fontFamily = family, fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic, fontSize = 18.sp, lineHeight = 23.sp, letterSpacing = 0.8.sp),
    number = TextStyle(fontFamily = family, fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic, fontSize = 16.sp, lineHeight = 20.sp, fontFeatureSettings = "tnum"),
    numberBig = TextStyle(fontFamily = family, fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic, fontSize = 26.sp, lineHeight = 30.sp, fontFeatureSettings = "tnum"),
    badge = TextStyle(fontFamily = family, fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic, fontSize = 13.sp, lineHeight = 16.sp, letterSpacing = 0.4.sp),
    ribbon = TextStyle(fontFamily = family, fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic, fontSize = 13.sp, lineHeight = 16.sp, letterSpacing = 1.2.sp),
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
    val family = appFontFamily()
    val typography = remember(family) { AppTypography.withFamily(family) }
    val arcade = remember(family) { arcadeType(family) }
    androidx.compose.runtime.CompositionLocalProvider(
        LocalExtras provides extras(dark, scheme),
        LocalArcadeType provides arcade,
    ) {
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}
