package dev.yourstream.ui.core

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlin.math.absoluteValue

/**
 * Artwork for a title. [url] may hold several sources, one per line ([artworkSources]): the
 * poster from matched metadata, then the video's Telegram thumbnail. Each is tried in turn (web
 * images once more after a dropped connection); while loading, and when all fail, a placeholder
 * from the real title shows its first letter. In portrait slots a Telegram thumbnail is only
 * used when it is portrait itself, so channel logos never stand in for posters. Decorative: the
 * card carries the description.
 */
@Composable
fun Artwork(
    url: String?,
    title: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    /** False where the title is already drawn over the art (wide cards, hero background). */
    showInitials: Boolean = true,
    /** A poster-shaped (portrait) slot: Telegram thumbnails must be posters too. Wide cards draw their title over the art. */
    portrait: Boolean = showInitials,
    /**
     * The grey placeholder behind the image. False for transparent images (title logos, company
     * logos): the placeholder would show through them as a box.
     */
    placeholder: Boolean = true,
) {
    Box(modifier) {
        val sources = remember(url, portrait) { artworkSources(url, portrait) }
        var index by remember(sources) { mutableIntStateOf(0) }
        var retried by remember(sources) { mutableStateOf(false) }
        if (placeholder) {
            if (LocalMangaStyle.current) MangaTitleArt(title, Modifier.fillMaxSize(), showInitials) else TitleArt(title, Modifier.fillMaxSize(), showInitials)
        }
        sources.getOrNull(index)?.let { src ->
            AsyncImage(
                model = if (retried) "$src#retry" else src, contentDescription = null, contentScale = contentScale, modifier = Modifier.fillMaxSize(),
                onError = {
                    if (!retried && src.startsWith("https://")) retried = true
                    else { retried = false; index++ }
                },
            )
        }
    }
}

/** A typographic placeholder: two-tone gradient picked from the title, with its initials. */
@Composable
fun TitleArt(title: String, modifier: Modifier = Modifier, showInitials: Boolean = true) {
    val (a, b) = remember(title) { TitleColors.of(title) }
    Box(modifier.background(Brush.linearGradient(listOf(a, b))), contentAlignment = Alignment.Center) {
        if (showInitials) Text(
            firstLetter(title), color = Color.White.copy(alpha = 0.9f), fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.displayMedium, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Clip,
            modifier = Modifier.padding(8.dp),
        )
    }
}

/** The first letter of the title's first significant word ("The Dark Knight" → "D", "Leo" → "L"): what a missing poster shows. */
fun firstLetter(title: String): String = initials(title).take(1)

/** Initials of the first two significant words ("The Dark Knight" → "DK"). */
fun initials(title: String): String {
    val words = title.split(' ', '.', '-', ':', '_').filter { it.isNotBlank() && it.lowercase() !in setOf("the", "a", "an", "of", "and") }
    return words.take(2).mapNotNull { w -> w.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar() }.joinToString("").ifEmpty { title.take(1).uppercase() }
}

object TitleColors {
    /** Grey gradients of different lightness (monochrome theme), so neighbouring cards still differ. */
    private val palette = listOf(
        Color(0xFF4A4A4A) to Color(0xFF161616), Color(0xFF3A3A3A) to Color(0xFF101010), Color(0xFF5A5A5A) to Color(0xFF1C1C1C),
        Color(0xFF2E2E2E) to Color(0xFF0C0C0C), Color(0xFF666666) to Color(0xFF222222), Color(0xFF424242) to Color(0xFF1A1A1A),
        Color(0xFF545454) to Color(0xFF121212), Color(0xFF363636) to Color(0xFF141414),
    )

    /** Stable per title (the same title always gets the same colours). */
    fun of(title: String): Pair<Color, Color> = palette[title.lowercase().hashCode().absoluteValue % palette.size]
}

/** Darkens the bottom of artwork so text over it stays readable (contrast ≥ 4.5:1 on white text). */
val BottomScrim: Brush = Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Black.copy(alpha = 0.25f), 1f to Color.Black.copy(alpha = 0.85f))

/**
 * A thin, continuous watch-progress line (no gap or stop dot, unlike the M3 default), so a partly
 * watched title reads as one bar at a glance.
 */
@Composable
fun ProgressLine(
    progress: Float,
    modifier: Modifier = Modifier,
    trackColor: Color = Color.White.copy(alpha = 0.25f),
    color: Color = if (LocalMangaStyle.current) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
) {
    val manga = LocalMangaStyle.current
    androidx.compose.material3.LinearProgressIndicator(
        progress = { progress.coerceIn(0f, 1f) },
        modifier = modifier
            .height(if (manga) 3.dp else 3.5.dp)
            .then(if (manga) Modifier else Modifier.then(Modifier.graphicsLayer { clip = true; shape = androidx.compose.foundation.shape.CircleShape })),
        // Manga: progress is the one red accent on the page.
        color = color,
        trackColor = trackColor,
        strokeCap = if (manga) androidx.compose.ui.graphics.StrokeCap.Butt else androidx.compose.ui.graphics.StrokeCap.Round,
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}
