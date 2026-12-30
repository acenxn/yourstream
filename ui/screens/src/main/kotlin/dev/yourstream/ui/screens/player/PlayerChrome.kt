package dev.yourstream.ui.screens.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yourstream.ui.core.LocalMangaStyle
import dev.yourstream.ui.core.focusHighlight
import dev.yourstream.ui.screens.R
import dev.yourstream.ui.screens.settings.AppSettings
import kotlinx.coroutines.delay

/**
 * Shared Liquid Glass Split-Islands player chrome used by both Telegram/library playback and
 * add-on/torrent streams. Always dark-translucent over video regardless of system Light/Dark mode.
 */
internal val GlassIslandFill = Brush.verticalGradient(listOf(Color(0xD61A1C22), Color(0xBD101115)))
internal val GlassIslandFallback = Color(0xCC131418)
internal val GlassSeekFill = Color(0xA6131418)
internal val GlassHaloFill = Color.White.copy(alpha = 0.22f)
internal val GlassSheetColor = Color(0xEB141519)

@Composable
internal fun glassRimBrush(): Brush = if (LocalMangaStyle.current) {
    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.52f), Color.White.copy(alpha = 0.42f)))
} else {
    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.08f)))
}

internal fun originDotColor(origin: StreamOrigin): Color = when (origin) {
    StreamOrigin.TELEGRAM -> Color(0xFF2AABEE)
    StreamOrigin.LOCAL -> Color(0xFF94A3B8)
    StreamOrigin.ADDON -> Color(0xFFE2E8F0)
    StreamOrigin.TORRENT -> Color(0xFF4ADE80)
}

/** The drawn height of a compact action inside a bottom glass island; touch target stays ≥ 48 dp. */
internal val PillHeight = 44.dp
internal val PillTouch = 48.dp

/** Translucent smoked dark-glass container with a luminous top-lit hairline rim. */
@Composable
fun GlassIsland(
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    content: @Composable () -> Unit,
) {
    val manga = LocalMangaStyle.current
    Surface(
        modifier = modifier,
        shape = shape,
        color = Color.Transparent,
        contentColor = Color.White,
        border = BorderStroke(if (manga) 1.dp else 0.75.dp, glassRimBrush()),
    ) {
        Box(
            modifier = Modifier.background(GlassIslandFill, shape),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}

/**
 * A stacked icon+label action inside one of the bottom floating glass islands.
 * Active state renders a crisp white inner capsule with dark icon & label.
 */
@Composable
fun IslandAction(
    icon: ImageVector?,
    label: String,
    tag: String,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val haptics = dev.yourstream.ui.core.rememberHaptics()
    val fg = if (active) Color.Black else Color.White
    val labelColor = if (active) Color.Black else Color.White.copy(alpha = 0.86f)
    Box(
        modifier = Modifier
            .heightIn(min = PillTouch)
            .clip(CircleShape)
            .background(if (active) Color.White else Color.Transparent, CircleShape)
            .focusHighlight(CircleShape)
            .clickable(role = Role.Button) {
                haptics.perform(dev.yourstream.ui.core.Haptic.TAP)
                onClick()
            }
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            icon?.let { Icon(it, contentDescription = null, modifier = Modifier.size(19.dp), tint = fg) }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                color = labelColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Frosted dark-glass capsule displaying the current position, remaining, or total duration. */
@Composable
fun TimePill(
    text: String,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val clickableModifier = if (onClick != null) {
        modifier
            .heightIn(min = 36.dp)
            .clip(CircleShape)
            .focusHighlight(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
    } else {
        modifier
    }
    GlassIsland(
        modifier = clickableModifier
            .semantics(mergeDescendants = true) {}
            .testTag(tag),
        shape = CircleShape,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
        )
    }
}

/** The lock button inside the top utility glass island: hides every control and ignores touches. */
@Composable
fun LockButton(onLock: () -> Unit) {
    val haptics = dev.yourstream.ui.core.rememberHaptics()
    IconButton(
        onClick = { haptics.perform(dev.yourstream.ui.core.Haptic.THRESHOLD); onLock() },
        modifier = Modifier.size(48.dp).focusHighlight(CircleShape).testTag("player-lock"),
    ) {
        Icon(Icons.Filled.Lock, stringResource(R.string.player_lock), tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

/**
 * Locked: nothing on screen and no gestures, so a pocket or a child cannot pause, seek or leave.
 * A tap shows the unlock button for a few seconds ("Tap to unlock"); tapping it unlocks.
 */
@Composable
fun LockedOverlay(onUnlock: () -> Unit) {
    var shown by remember { mutableStateOf(true) }
    var taps by remember { mutableIntStateOf(0) }
    LaunchedEffect(shown, taps) { if (shown) { delay(3_000); shown = false } }
    Box(
        Modifier.fillMaxSize()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { shown = true; taps++ }
            .testTag("player-locked"),
        contentAlignment = Alignment.Center,
    ) {
        if (shown) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Surface(
                    shape = CircleShape, color = Color.White, contentColor = Color.Black,
                    modifier = Modifier.size(72.dp).focusHighlight(CircleShape).clickable(role = Role.Button, onClick = onUnlock).testTag("player-unlock"),
                ) {
                    Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.Lock, stringResource(R.string.player_unlock), Modifier.size(32.dp)) }
                }
                GlassIsland(Modifier.padding(top = 12.dp)) {
                    Text(
                        stringResource(R.string.player_tap_to_unlock),
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                    )
                }
            }
        }
    }
}

/**
 * Subtitles → Style: size, colour, bold, outline or dark box, and distance from the bottom. Kept
 * in the app's settings (the next video looks the same) and applied to the video right away.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubtitleStyle(settings: AppSettings, onChange: (AppSettings) -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp).testTag("subtitle-style"),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StyleChips(stringResource(R.string.player_style_size), AppSettings.SUBTITLE_SCALES.map { it to "${(it * 100).toInt()}%" }, settings.subtitleScale, "style-size") {
            onChange(settings.copy(subtitleScale = it))
        }
        StyleChips(stringResource(R.string.player_style_color), AppSettings.SUBTITLE_COLORS.zip(listOf(
            R.string.player_color_white, R.string.player_color_yellow, R.string.player_color_cyan, R.string.player_color_green,
        )).map { (c, n) -> c to stringResource(n) }, settings.subtitleColor, "style-color") { onChange(settings.copy(subtitleColor = it)) }
        StyleChips(stringResource(R.string.player_style_offset), AppSettings.SUBTITLE_OFFSETS.zip(listOf(
            R.string.player_offset_low, R.string.player_offset_normal, R.string.player_offset_raised, R.string.player_offset_high,
        )).map { (o, n) -> o to stringResource(n) }, settings.subtitleOffset, "style-offset") { onChange(settings.copy(subtitleOffset = it)) }
        StyleToggle(stringResource(R.string.player_style_bold), settings.subtitleBold, "style-bold") { onChange(settings.copy(subtitleBold = it)) }
        StyleToggle(stringResource(R.string.player_style_box), settings.subtitleBox, "style-box") { onChange(settings.copy(subtitleBox = it)) }
        TextButton(onClick = {
            onChange(settings.copy(subtitleScale = 1f, subtitleColor = AppSettings.SUBTITLE_COLORS.first(), subtitleOffset = 0.08f, subtitleBold = false, subtitleBox = false))
        }, modifier = Modifier.focusHighlight().testTag("style-reset")) {
            Text(stringResource(R.string.player_style_reset), color = Color.White)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> StyleChips(title: String, options: List<Pair<T, String>>, selected: T, tag: String, onSelect: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = Color.White.copy(alpha = 0.85f))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (v, label) ->
                val isSelected = v == selected
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelect(v) },
                    label = { Text(label) },
                    leadingIcon = if (isSelected) ({ Icon(Icons.Filled.Check, null, Modifier.size(18.dp)) }) else null,
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = Color.White.copy(alpha = 0.08f),
                        labelColor = Color.White,
                        selectedContainerColor = Color.White,
                        selectedLabelColor = Color.Black,
                        selectedLeadingIconColor = Color.Black,
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = isSelected,
                        borderColor = Color.White.copy(alpha = 0.22f),
                        selectedBorderColor = Color.White,
                    ),
                    modifier = Modifier.focusHighlight(MaterialTheme.shapes.small).testTag("$tag:$label"),
                )
            }
        }
    }
}

@Composable
private fun StyleToggle(title: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = Color.White, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = Color.White,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = Color.White.copy(alpha = 0.7f),
                uncheckedTrackColor = Color.White.copy(alpha = 0.16f),
                uncheckedBorderColor = Color.White.copy(alpha = 0.28f),
            ),
        )
    }
}

/**
 * Swipe-to-seek (Nuvio's): how far a swipe across the whole width moves, by the video's length:
 * 60 s under 30 minutes, 90 s up to an hour, 120 s beyond (pure; tested).
 */
fun swipeSeekSpanMs(durationMs: Long): Long = when {
    durationMs < 30 * 60_000L -> 60_000L
    durationMs < 60 * 60_000L -> 90_000L
    else -> 120_000L
}

/** Where a swipe of [fraction] of the width (negative: left) lands, within the video (pure; tested). */
fun swipeSeekTarget(startMs: Long, durationMs: Long, fraction: Float): Long =
    (startMs + (swipeSeekSpanMs(durationMs) * fraction).toLong()).coerceIn(0L, durationMs.coerceAtLeast(0L))
