package dev.yourstream.ui.core

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.absoluteValue
import kotlin.math.cos
import kotlin.math.sin

/**
 * The minimal manga / Japanese editorial print look: warm newsprint paper (or matte charcoal ink
 * at night), crisp hairline ink borders, restrained manga-red focal accents, clean modern
 * sans-serif typography, and subtle dot-grid placeholders.
 */
object Manga {
    val Paper = Color(0xFFF4EFE4)
    val PaperBright = Color(0xFFFFFCF5)
    val Ink = Color(0xFF141414)
    val Red = Color(0xFFD7263D)

    /** Bangers (SIL OFL): kept for source compatibility and optional accents. */
    val Lettering = FontFamily(Font(R.font.bangers, FontWeight.Normal))

    val paper: ColorScheme = lightColorScheme(
        primary = Ink, onPrimary = Paper, primaryContainer = Color(0xFFE6E0D2), onPrimaryContainer = Ink,
        secondary = Color(0xFF3A362F), onSecondary = Paper,
        // Selected tabs and chips are inverted: ink panels with paper text.
        secondaryContainer = Ink, onSecondaryContainer = Paper,
        tertiary = Red, onTertiary = Color.White,
        background = Paper, onBackground = Ink, surface = Paper, onSurface = Ink,
        surfaceVariant = Color(0xFFE6E0D2), onSurfaceVariant = Color(0xFF4A453C),
        surfaceContainerLowest = PaperBright, surfaceContainerLow = Color(0xFFFAF6EE), surfaceContainer = PaperBright,
        surfaceContainerHigh = Color(0xFFEFE9DC), surfaceContainerHighest = Color(0xFFE6E0D2),
        inverseSurface = Ink, inverseOnSurface = Paper, inversePrimary = Paper,
        outline = Ink, outlineVariant = Color(0xFFD4CEC0), error = Color(0xFFB3261E), onError = Color.White,
    )

    val ink: ColorScheme = darkColorScheme(
        primary = Color(0xFFF2EDE2), onPrimary = Ink, primaryContainer = Color(0xFF2A2A2A), onPrimaryContainer = Color(0xFFF2EDE2),
        secondary = Color(0xFFCFC8BA), onSecondary = Ink,
        secondaryContainer = Color(0xFFF2EDE2), onSecondaryContainer = Ink,
        tertiary = Color(0xFFFF4D5E), onTertiary = Ink,
        background = Color(0xFF111111), onBackground = Color(0xFFF2EDE2), surface = Color(0xFF111111), onSurface = Color(0xFFF2EDE2),
        surfaceVariant = Color(0xFF2A2A2A), onSurfaceVariant = Color(0xFFB8B2A6),
        surfaceContainerLowest = Color(0xFF0C0C0C), surfaceContainerLow = Color(0xFF151515), surfaceContainer = Color(0xFF1A1A1A),
        surfaceContainerHigh = Color(0xFF212121), surfaceContainerHighest = Color(0xFF292929),
        inverseSurface = Color(0xFFF2EDE2), inverseOnSurface = Ink, inversePrimary = Ink,
        outline = Color(0xFFF2EDE2), outlineVariant = Color(0xFF2C2C2C), error = Color(0xFFFF8A80), onError = Ink,
    )

    /** Crisp editorial rectangles with restrained rounding. */
    val shapes = Shapes(
        extraSmall = RoundedCornerShape(4.dp), small = RoundedCornerShape(6.dp), medium = RoundedCornerShape(8.dp),
        large = RoundedCornerShape(10.dp), extraLarge = RoundedCornerShape(14.dp),
    )

    /** Clean modern sans-serif editorial typography with crisp weights and tracking. */
    fun typography(base: Typography): Typography = base.copy(
        displayLarge = base.displayLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        displayMedium = base.displayMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        displaySmall = base.displaySmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.3.sp),
        labelSmall = base.labelSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp),
    )
}

/** True when the manga style is on (components add ink hairline borders, restrained red accents, dot grids). */
val LocalMangaStyle = staticCompositionLocalOf { false }

/**
 * A minimal manga panel: crisp ink hairline border, with an optional hard offset ink shadow when
 * [shadow] > 0. Put it before `clip` so the outline stays crisp. No-op in the classic style.
 */
fun Modifier.inkPanel(shape: Shape? = null, shadow: Dp = 0.dp, border: Dp = 1.dp): Modifier = composed {
    if (!LocalMangaStyle.current) return@composed this
    val ink = MaterialTheme.colorScheme.onSurface
    val s = shape ?: MaterialTheme.shapes.medium
    val strokeColor = ink.copy(
        alpha = when {
            shadow > 0.dp -> 0.9f
            border >= 1.5.dp -> 0.72f
            else -> 0.22f
        },
    )
    // The outline is built once per size, not on every frame of a scroll.
    this.drawWithCache {
        val outline = s.createOutline(size, layoutDirection, this)
        val off = shadow.toPx()
        val stroke = Stroke(border.toPx())
        onDrawWithContent {
            if (off > 0f) translate(off, off) { drawOutline(outline, ink) }
            drawContent()
            drawOutline(outline, strokeColor, style = stroke)
        }
    }
}

/**
 * Screentone: a grid of halftone dots that grow towards one corner, like the shading in a manga.
 * [seed] varies the direction per title so neighbouring placeholders differ.
 */
fun Modifier.screentone(color: Color, seed: Int = 0, spacing: Dp = 8.dp, maxRadius: Dp = 2.6.dp): Modifier = drawWithCache {
    // Dots are computed once per size and drawn as a few batches of round points (one draw call
    // per dot size), not hundreds of circles per frame: posterless cards scroll smoothly.
    val step = spacing.toPx()
    val rMax = maxRadius.toPx()
    val s = seed.mod(4)
    val fromLeft = s % 2 == 0
    val fromTop = (s / 2) % 2 == 0
    val buckets = Array(DOT_SIZES) { ArrayList<Offset>() }
    var y = 0f
    var row = 0
    while (y < size.height + step) {
        var x = if (row % 2 == 0) 0f else step / 2
        while (x < size.width + step) {
            val fx = if (fromLeft) x / size.width else 1 - x / size.width
            val fy = if (fromTop) y / size.height else 1 - y / size.height
            val t = ((fx + fy) / 2f).coerceIn(0.08f, 1f)
            buckets[(t * DOT_SIZES).toInt().coerceIn(0, DOT_SIZES - 1)].add(Offset(x, y))
            x += step
        }
        y += step * 0.87f
        row++
    }
    onDrawBehind {
        buckets.forEachIndexed { i, points ->
            if (points.isNotEmpty()) {
                drawPoints(points, PointMode.Points, color, strokeWidth = 2 * rMax * (i + 1f) / DOT_SIZES, cap = StrokeCap.Round)
            }
        }
    }
}

private const val DOT_SIZES = 6

/** Speed lines radiating from the centre, like an action panel. */
fun Modifier.speedLines(color: Color, lines: Int = 56, seed: Int = 0): Modifier = drawBehind {
    val c = Offset(size.width * 0.62f, size.height * 0.45f)
    val reach = size.width.coerceAtLeast(size.height) * 1.2f
    for (i in 0 until lines) {
        val jitter = (i * 7919 + seed).mod(13) / 13f
        val a = (i + jitter) / lines * (2 * Math.PI).toFloat()
        val inner = size.minDimension * (0.22f + 0.18f * jitter)
        val start = Offset(c.x + cos(a) * inner, c.y + sin(a) * inner)
        val end = Offset(c.x + cos(a) * reach, c.y + sin(a) * reach)
        drawLine(color, start, end, strokeWidth = 1.2f + 2.8f * jitter)
    }
}

/** A missing poster in the minimal manga style: faint dot grid and an understated sans-serif monogram. */
@Composable
fun MangaTitleArt(title: String, modifier: Modifier = Modifier, showInitials: Boolean = true) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val paper = if (dark) Color(0xFF1A1A1A) else Manga.PaperBright
    val ink = if (dark) Color(0xFFF2EDE2) else Manga.Ink
    val seed = remember(title) { title.lowercase().hashCode().absoluteValue }
    Box(modifier.background(paper).screentone(ink.copy(alpha = 0.10f), seed, spacing = 10.dp, maxRadius = 1.1.dp), contentAlignment = Alignment.Center) {
        if (showInitials) Text(
            firstLetter(title), color = ink.copy(alpha = 0.42f), fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center, maxLines = 1,
            style = MaterialTheme.typography.headlineLarge,
        )
    }
}

/** A crisp minimal square accent mark in Manga Red. */
@Composable
fun MangaAccentDot(modifier: Modifier = Modifier, size: Dp = 5.dp) {
    Box(modifier.size(size).background(MaterialTheme.colorScheme.tertiary, RoundedCornerShape(1.dp)))
}

/** A minimal hairline rule under a section title. */
fun Modifier.inkUnderline(color: Color, thickness: Dp = 1.dp, fraction: Float = 1f): Modifier = drawBehind {
    val t = thickness.toPx()
    drawRect(color.copy(alpha = 0.16f), topLeft = Offset(0f, size.height - t), size = Size(size.width * fraction, t))
}

private fun Color.luminance(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue
