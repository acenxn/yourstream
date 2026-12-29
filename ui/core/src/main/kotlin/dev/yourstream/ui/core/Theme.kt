package dev.yourstream.ui.core

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Brand palette: monochrome. Black, white and greys only; the one exception is errors, which keep
 * a muted red so a failure is noticed at a glance (the message says what it is too).
 */
object Brand {
    val Black = Color(0xFF0D0D0D)
    val White = Color(0xFFFAFAFA)

    val dark: ColorScheme = darkColorScheme(
        primary = Color(0xFFF5F5F5), onPrimary = Color(0xFF111111), primaryContainer = Color(0xFF303030), onPrimaryContainer = Color(0xFFF5F7F8),
        secondary = Color(0xFFB8BEC5), onSecondary = Color(0xFF111111), secondaryContainer = Color(0xFF262626), onSecondaryContainer = Color(0xFFF5F7F8),
        tertiary = Color(0xFFD6D6D6), onTertiary = Color(0xFF111111),
        background = Black, onBackground = Color(0xFFF5F7F8), surface = Black, onSurface = Color(0xFFF5F7F8),
        surfaceVariant = Color(0xFF222222), onSurfaceVariant = Color(0xFF969CA3),
        surfaceContainerLowest = Color(0xFF080808), surfaceContainerLow = Color(0xFF141414), surfaceContainer = Color(0xFF1A1A1A),
        surfaceContainerHigh = Color(0xFF222222), surfaceContainerHighest = Color(0xFF2A2A2A),
        inverseSurface = Color(0xFFF5F7F8), inverseOnSurface = Color(0xFF141414), inversePrimary = Color(0xFF303030),
        outline = Color(0xFF3A4040), outlineVariant = Color(0xFF252A2A), error = Color(0xFFE36A8A), onError = Color(0xFFFCE5EC),
    )

    val light: ColorScheme = lightColorScheme(
        primary = Color(0xFF111111), onPrimary = White, primaryContainer = Color(0xFFE0E0E0), onPrimaryContainer = Color(0xFF111111),
        secondary = Color(0xFF4A4A4A), onSecondary = White, secondaryContainer = Color(0xFFE6E6E6), onSecondaryContainer = Color(0xFF1A1A1A),
        tertiary = Color(0xFF333333), onTertiary = White,
        background = White, onBackground = Color(0xFF141414), surface = White, onSurface = Color(0xFF141414),
        surfaceVariant = Color(0xFFE7EAEE), onSurfaceVariant = Color(0xFF5C626A),
        surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF5F6F8), surfaceContainer = Color(0xFFF0F2F4),
        surfaceContainerHigh = Color(0xFFE7EAEE), surfaceContainerHighest = Color(0xFFDFE3E8),
        inverseSurface = Color(0xFF1E1E1E), inverseOnSurface = Color(0xFFF0F0F0), inversePrimary = Color(0xFFE0E0E0),
        outline = Color(0xFF8A9199), outlineVariant = Color(0xFFD6DBE0), error = Color(0xFF9A2B2B), onError = White,
    )
}

/** Sizes that change with the layout (one place, so every component scales together). */
@Immutable
data class Dimens(
    val gutter: Dp,
    val posterWidth: Dp,
    val wideCardWidth: Dp,
    val heroHeight: Dp,
    val rowGap: Dp,
    val cardGap: Dp,
    /** Focus scale for cards: TV lifts the focused card, touch layouts do not. */
    val focusScale: Float,
)

val LocalDimens = staticCompositionLocalOf { dimensFor(WindowLayout.COMPACT) }

fun dimensFor(layout: WindowLayout): Dimens = when (layout) {
    WindowLayout.COMPACT -> Dimens(16.dp, 116.dp, 248.dp, 280.dp, 20.dp, 12.dp, 1f)
    WindowLayout.MEDIUM -> Dimens(24.dp, 140.dp, 300.dp, 340.dp, 24.dp, 14.dp, 1f)
    WindowLayout.EXPANDED -> Dimens(32.dp, 160.dp, 336.dp, 400.dp, 28.dp, 16.dp, 1.03f)
    WindowLayout.TV -> Dimens(48.dp, 168.dp, 320.dp, 360.dp, 28.dp, 20.dp, 1.08f)
}

private fun scale(t: TextStyle, by: Float) = t.copy(fontSize = t.fontSize * by, lineHeight = if (t.lineHeight == TextUnit.Unspecified) t.lineHeight else t.lineHeight * by)

/** Material type scale with heavier titles; TV is ~15 % larger (10-foot viewing). */
fun typographyFor(layout: WindowLayout, manga: Boolean = false): Typography {
    val base = Typography()
    val plain = base.copy(
        displaySmall = base.displaySmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = base.labelSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp),
    )
    val t = if (manga) Manga.typography(plain) else plain
    if (!layout.isTv) return t
    val k = 1.15f
    return Typography(
        displayLarge = scale(t.displayLarge, k), displayMedium = scale(t.displayMedium, k), displaySmall = scale(t.displaySmall, k),
        headlineLarge = scale(t.headlineLarge, k), headlineMedium = scale(t.headlineMedium, k), headlineSmall = scale(t.headlineSmall, k),
        titleLarge = scale(t.titleLarge, k), titleMedium = scale(t.titleMedium, k), titleSmall = scale(t.titleSmall, k),
        bodyLarge = scale(t.bodyLarge, k), bodyMedium = scale(t.bodyMedium, k), bodySmall = scale(t.bodySmall, k),
        labelLarge = scale(t.labelLarge, k), labelMedium = scale(t.labelMedium, k), labelSmall = scale(t.labelSmall, k),
    )
}

val BrandShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(24.dp),
)

/** A dark scheme on pure black, for OLED screens: the page and its plain surfaces turn #000; cards keep their lift. */
fun ColorScheme.amoled(): ColorScheme = copy(
    background = Color.Black, surface = Color.Black, surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0A0A0A), surfaceContainer = Color(0xFF101010),
)

/**
 * The app theme. TV is always dark (living rooms; focus reads best on dark surfaces); other
 * layouts follow the system setting. [manga]: the manga / comic-store style ([Manga]): paper and
 * ink palettes, comic lettering, panel shapes; components add ink borders and screentones.
 * [amoled]: dark schemes on pure black. [posterScale]: poster cards larger or smaller than the
 * layout's own size (Settings → Layout).
 */
@Composable
fun YourStreamTheme(
    layout: WindowLayout, darkTheme: Boolean = isSystemInDarkTheme(), manga: Boolean = false,
    amoled: Boolean = false, posterScale: Float = 1f, content: @Composable () -> Unit,
) {
    val dark = layout.isTv || darkTheme
    val base = when {
        manga && dark -> Manga.ink
        manga -> Manga.paper
        dark -> Brand.dark
        else -> Brand.light
    }
    val scheme = if (dark && amoled) base.amoled() else base
    val dimens = dimensFor(layout).let { d -> if (posterScale == 1f) d else d.copy(posterWidth = d.posterWidth * posterScale) }
    CompositionLocalProvider(LocalWindowLayout provides layout, LocalDimens provides dimens, LocalMangaStyle provides manga) {
        MaterialTheme(colorScheme = scheme, typography = typographyFor(layout, manga), shapes = if (manga) Manga.shapes else BrandShapes, content = content)
    }
}
