package dev.yourstream.ui.screens.home

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yourstream.catalog.api.CatalogType
import dev.yourstream.ui.core.Artwork
import dev.yourstream.ui.core.LocalReducedMotion
import dev.yourstream.ui.core.LocalWindowLayout
import dev.yourstream.ui.core.WindowLayout
import dev.yourstream.ui.core.focusHighlight
import dev.yourstream.ui.core.inkPanel
import dev.yourstream.ui.screens.R
import dev.yourstream.ui.screens.navigation.OpenTarget
import kotlinx.coroutines.delay

/**
 * Home's hero carousel, laid out like Nuvio's: full-width artwork fading into the page, the title
 * in large type, "Movie · Romance · 2h 11m · 2026", a rating and language badge, "View Details",
 * and dots for the slides. Swipe between slides; they also move on every [ADVANCE_MS] while
 * nobody touches them (not with reduced motion). Phones show the poster, wider screens the
 * backdrop when there is one.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HeroCarousel(
    slides: List<HeroSlide>,
    onOpen: (OpenTarget) -> Unit,
    modifier: Modifier = Modifier,
    primaryFocus: FocusRequester? = null,
) {
    if (slides.isEmpty()) return
    val pager = rememberPagerState { slides.size }
    val reduced = LocalReducedMotion.current
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    var focused by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val haptics = dev.yourstream.ui.core.rememberHaptics()
    // A tick when a swipe lands on another slide (the auto-advance stays silent).
    var swiped by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(dragged) { if (dragged) swiped = true }
    LaunchedEffect(pager.settledPage) { if (swiped) { haptics.perform(dev.yourstream.ui.core.Haptic.SELECT); swiped = false } }
    // Keyed on the settled page: currentPage changes halfway through a move, and restarting
    // there cancelled the animation and left two slides half on screen.
    LaunchedEffect(pager.settledPage, dragged, focused, reduced, slides.size) {
        if (reduced || dragged || focused || slides.size < 2) return@LaunchedEffect
        delay(ADVANCE_MS)
        pager.animateScrollToPage((pager.settledPage + 1) % slides.size)
    }
    val compact = LocalWindowLayout.current == WindowLayout.COMPACT
    val height = heroHeight()
    Column(modifier.fillMaxWidth().onFocusChanged { focused = it.hasFocus }.testTag("hero-carousel")) {
        val manga = dev.yourstream.ui.core.LocalMangaStyle.current
        HorizontalPager(pager, Modifier.fillMaxWidth().height(height), key = { slides[it].key }) { page ->
            val focusMod = if (page == pager.currentPage && primaryFocus != null) Modifier.focusRequester(primaryFocus) else Modifier
            if (manga) MangaSlide(slides[page], compact, onOpen, focusMod) else Slide(slides[page], compact, onOpen, focusMod)
        }
        if (manga) MangaDots(slides.size, pager.currentPage, Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp))
        else Dots(slides.size, pager.currentPage, Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp))
    }
}

/** The carousel's height, the same while it loads ([HeroCarouselPlaceholder]) and once it shows. */
@Composable
private fun heroHeight(): androidx.compose.ui.unit.Dp {
    val compact = LocalWindowLayout.current == WindowLayout.COMPACT
    val manga = dev.yourstream.ui.core.LocalMangaStyle.current
    val screen = LocalConfiguration.current.screenHeightDp.dp
    return when {
        compact && manga -> (screen * 0.66f).coerceIn(420.dp, 680.dp)
        compact -> (screen * 0.56f).coerceIn(380.dp, 540.dp)
        else -> (screen * 0.6f).coerceIn(360.dp, 620.dp)
    }
}

/** The carousel's space while its catalogs load: the page does not jump or swap heroes. */
@Composable
fun HeroCarouselPlaceholder(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().testTag("hero-loading")) {
        Box(Modifier.fillMaxWidth().height(heroHeight()).background(Brush.verticalGradient(
            0f to MaterialTheme.colorScheme.surfaceContainer, 1f to MaterialTheme.colorScheme.background,
        )))
        // Where the dots go.
        Box(Modifier.height(20.dp))
    }
}

@Composable
private fun Slide(s: HeroSlide, compact: Boolean, onOpen: (OpenTarget) -> Unit, actionModifier: Modifier = Modifier) {
    val background = MaterialTheme.colorScheme.background
    Box(
        Modifier.fillMaxSize()
            .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp))
            .testTag("hero-slide:${s.key}"),
    ) {
        // With the title's logo drawn over it, artwork without the title printed on it.
        val art = if (compact) s.textlessPosterUrl ?: (if (s.logoUrl != null) s.backdropUrl else null) ?: s.posterUrl ?: s.backdropUrl
        else s.backdropUrl ?: s.textlessPosterUrl ?: s.posterUrl
        Artwork(art, s.title, Modifier.fillMaxSize(), showInitials = false)
        // Subtle top scrim so status bar icons remain legible over bright hero art.
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha = 0.36f),
            0.16f to Color.Transparent,
        )))
        // Fades into the page so the title reads on any artwork (Nuvio multi-stop scrim).
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to background.copy(alpha = 0.02f),
            0.35f to background.copy(alpha = 0.12f),
            0.62f to background.copy(alpha = 0.42f),
            0.86f to background.copy(alpha = 0.88f),
            1f to background,
        )))
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (s.logoUrl != null) {
                Artwork(s.logoUrl, s.title, Modifier.fillMaxWidth(0.8f).height(104.dp).semantics { heading(); contentDescription = s.title }.testTag("hero-logo"),
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit, showInitials = false, placeholder = false)
            } else {
                Text(s.title, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
            }
            val type = stringResource(if (s.type == CatalogType.SERIES) R.string.hero_series else R.string.hero_movie)
            Text(
                listOfNotNull(type, s.genre, s.runtimeMinutes?.let(::runtimeLabel), s.year?.toString()).joinToString("  •  "),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("hero-meta"),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                s.rating?.takeIf { it > 0 }?.let { r ->
                    Text("★ %.1f".format(java.util.Locale.ROOT, r), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = Color.Black,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFFF5C518)).padding(horizontal = 8.dp, vertical = 3.dp).testTag("hero-rating"))
                }
                s.languages.take(2).takeIf { it.isNotEmpty() }?.let { l ->
                    Text(l.joinToString(" · ") { it.uppercase() }, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.border(1.dp, MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp))
                }
            }
            Button(
                onClick = { onOpen(s.open) }, shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.onBackground,
                    contentColor = MaterialTheme.colorScheme.background,
                ),
                modifier = actionModifier.heightIn(min = 48.dp).width(208.dp).focusHighlight(CircleShape).testTag("hero-details"),
            ) { Text(stringResource(R.string.hero_view_details), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        }
    }
}

/**
 * The manga look (Settings → Appearance → Manga): each slide an inked comic panel with speed
 * lines behind the title, a red "FEATURED" caption, the title (or its logo) in the manga
 * lettering, the rating in an ink box, and a white action button, like Home's manga hero.
 */
@Composable
private fun MangaSlide(s: HeroSlide, compact: Boolean, onOpen: (OpenTarget) -> Unit, actionModifier: Modifier = Modifier) {
    val g = dev.yourstream.ui.core.LocalDimens.current.gutter
    val panel = MaterialTheme.shapes.large
    Box(Modifier.fillMaxSize().padding(horizontal = g, vertical = 8.dp).testTag("hero-slide:${s.key}")) {
        Box(Modifier.fillMaxSize().inkPanel(panel, border = 1.5.dp).clip(panel).testTag("hero-manga-panel")) {
            val art = if (compact) s.textlessPosterUrl ?: (if (s.logoUrl != null) s.backdropUrl else null) ?: s.posterUrl ?: s.backdropUrl
            else s.backdropUrl ?: s.textlessPosterUrl ?: s.posterUrl
            Artwork(art, s.title, Modifier.fillMaxSize(), showInitials = false)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.08f), 0.45f to Color.Black.copy(alpha = 0.25f), 1f to Color.Black.copy(alpha = 0.88f),
            )))
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(if (compact) 18.dp else 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(5.dp).background(MaterialTheme.colorScheme.tertiary, CircleShape))
                    Text(stringResource(R.string.hero_featured).uppercase(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                        color = Color.White.copy(alpha = 0.9f), modifier = Modifier.testTag("hero-manga-eyebrow"))
                }
                if (s.logoUrl != null) {
                    Artwork(s.logoUrl, s.title, Modifier.fillMaxWidth(0.75f).height(96.dp).semantics { heading(); contentDescription = s.title }.testTag("hero-logo"),
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit, showInitials = false, placeholder = false)
                } else {
                    Text(s.title.uppercase(), style = if (compact) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displaySmall,
                        color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                }
                val type = stringResource(if (s.type == CatalogType.SERIES) R.string.hero_series else R.string.hero_movie)
                Text(listOfNotNull(type, s.genre, s.runtimeMinutes?.let(::runtimeLabel), s.year?.toString()).joinToString("  ·  "),
                    style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("hero-meta"))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    s.rating?.takeIf { it > 0 }?.let { r ->
                        Text("★ %.1f".format(java.util.Locale.ROOT, r), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = Color.White,
                            modifier = Modifier.background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                                .border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp).testTag("hero-rating"))
                    }
                    s.languages.take(2).takeIf { it.isNotEmpty() }?.let { l ->
                        Text(l.joinToString(" · ") { it.uppercase() }, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = Color.White,
                            modifier = Modifier.background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                                .border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp))
                    }
                }
                Button(
                    onClick = { onOpen(s.open) }, shape = MaterialTheme.shapes.small,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary, contentColor = Color.White),
                    modifier = actionModifier.padding(top = 4.dp).heightIn(min = 48.dp)
                        .focusHighlight(MaterialTheme.shapes.small).testTag("hero-details"),
                ) { Text(stringResource(R.string.hero_view_details).uppercase(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

/** Minimal dash indicators: wider active dash, muted dots for the others. */
@Composable
private fun MangaDots(count: Int, current: Int, modifier: Modifier) {
    if (count < 2) return
    Row(modifier.testTag("hero-dots"), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            Box(Modifier.animateContentSize().size(width = if (i == current) 20.dp else 5.dp, height = 3.dp)
                .clip(CircleShape)
                .background(if (i == current) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.28f)))
        }
    }
}

/** One dot per slide; the current one a wider pill. */
@Composable
private fun Dots(count: Int, current: Int, modifier: Modifier) {
    if (count < 2) return
    Row(modifier.testTag("hero-dots"), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            Box(Modifier.animateContentSize().height(8.dp).width(if (i == current) 28.dp else 8.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.onBackground.copy(alpha = if (i == current) 1f else 0.45f)))
        }
    }
}

/** 131 → "2h 11m"; 45 → "45m". */
internal fun runtimeLabel(minutes: Int): String = if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"

private const val ADVANCE_MS = 6_000L
