package dev.yourstream.ui.screens.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import dev.yourstream.ui.core.LocalMangaStyle
import dev.yourstream.ui.core.LocalReducedMotion
import dev.yourstream.ui.core.Manga
import dev.yourstream.ui.core.focusHighlight
import kotlin.math.roundToInt

/**
 * The manga style's floating dock navigation bar: a bright-paper (or dark ink-container) rounded
 * dock with a thick ink outline, a hard offset ink shadow, a sliding solid-ink active block with
 * inverted icon and label, and a Manga Red top notch anchored above the active tab.
 *
 * [compact]: folds tab names away and tightens the dock's height and side margins while keeping
 * every tab at least 48 dp tall (and at least 48.5 dp wide even on a 320 dp screen). Reduced
 * motion disables all animations.
 */
@Composable
fun FloatingInkDock(
    current: TopLevel?,
    onSelect: (TopLevel) -> Unit,
    labels: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val ink = colors.onSurface
    val paper = colors.surface
    val container = if (dark) colors.surfaceContainer else Manga.PaperBright
    val accent = if (LocalMangaStyle.current) colors.tertiary else if (dark) Color(0xFFFF4D5E) else Manga.Red
    val reduced = LocalReducedMotion.current
    val f by animateFloatAsState(
        if (compact) 0f else 1f,
        if (reduced) snap() else tween(LABEL_MS, easing = DockEasing),
        label = "ink-dock-labels",
    )
    val selected = MAIN_TABS.indexOf(current?.tab)
    val shape = RoundedCornerShape(14.dp)
    val innerShape = RoundedCornerShape(10.dp)
    val innerPadding = 5.dp

    Box(
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(NavigationBarDefaults.windowInsets)
            .padding(horizontal = lerp(58.dp, 20.dp, f), vertical = 12.dp)
            .testTag("nav:bar"),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(
            Modifier
                .widthIn(max = 400.dp)
                .fillMaxWidth()
                .height(lerp(COMPACT_HEIGHT, 64.dp, f))
                .drawWithCache {
                    val strokePx = 2.5.dp.toPx()
                    val halfStroke = strokePx / 2f
                    val shadowPx = 4.dp.toPx()
                    val radiusPx = 14.dp.toPx()
                    val outerCorner = CornerRadius(radiusPx, radiusPx)
                    val borderCorner = CornerRadius((radiusPx - halfStroke).coerceAtLeast(0f))
                    val borderTopLeft = Offset(halfStroke, halfStroke)
                    val borderSize = Size(size.width - strokePx, size.height - strokePx)
                    val strokeStyle = Stroke(strokePx)
                    onDrawWithContent {
                        translate(left = shadowPx, top = shadowPx) {
                            drawRoundRect(color = ink, cornerRadius = outerCorner)
                        }
                        drawRoundRect(color = container, cornerRadius = outerCorner)
                        drawContent()
                        drawRoundRect(
                            color = ink,
                            topLeft = borderTopLeft,
                            size = borderSize,
                            cornerRadius = borderCorner,
                            style = strokeStyle,
                        )
                    }
                }
                .testTag(if (compact) "nav:compact" else "nav:expanded"),
        ) {
            val trackWidth = (maxWidth - innerPadding * 2).coerceAtLeast(0.dp)
            val tabWidth = trackWidth / MAIN_TABS.size
            Box(Modifier.fillMaxSize().clip(shape)) {
                if (selected >= 0) {
                    val x by animateDpAsState(
                        tabWidth * selected,
                        if (reduced) snap() else spring(dampingRatio = 0.8f, stiffness = 380f),
                        label = "ink-dock-indicator",
                    )
                    Box(Modifier.fillMaxSize().padding(horizontal = innerPadding)) {
                        Box(
                            Modifier
                                .graphicsLayer { translationX = x.toPx() }
                                .width(tabWidth)
                                .fillMaxHeight(),
                        ) {
                            Box(
                                Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 1.dp)
                                    .width((tabWidth * 0.44f).coerceIn(24.dp, 44.dp))
                                    .height(5.dp)
                                    .background(accent, RoundedCornerShape(bottomStart = 3.dp, bottomEnd = 3.dp))
                                    .testTag("nav:ink-notch"),
                            )
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .padding(vertical = innerPadding)
                                    .clip(innerShape)
                                    .background(ink)
                                    .testTag("nav:capsule"),
                            )
                        }
                    }
                }
                Row(
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .selectableGroup()
                        .testTag("nav:ink-dock"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MAIN_TABS.forEachIndexed { i, t ->
                        InkDockTab(
                            t = t,
                            selected = i == selected,
                            labelFraction = if (labels) f else 0f,
                            dark = dark,
                            ink = ink,
                            paper = paper,
                            shape = innerShape,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        ) { onSelect(t) }
                    }
                }
            }
        }
    }
}

@Composable
private fun InkDockTab(
    t: TopLevel,
    selected: Boolean,
    labelFraction: Float,
    dark: Boolean,
    ink: Color,
    paper: Color,
    shape: Shape,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val reduced = LocalReducedMotion.current
    val pressFill by animateColorAsState(
        if (!selected && pressed) ink.copy(alpha = 0.12f) else Color.Transparent,
        if (reduced) snap() else tween(140),
        label = "ink-tab-press",
    )
    val content by animateColorAsState(
        if (selected) paper else ink.copy(alpha = if (dark) 0.76f else 0.84f),
        if (reduced) snap() else tween(140),
        label = "ink-tab-content",
    )
    val name = stringResource(t.label)
    val showsName = labelFraction > 0.5f
    Box(
        modifier
            .clip(shape)
            .background(pressFill)
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.Tab,
                interactionSource = interaction,
                indication = null,
            )
            .focusHighlight()
            .testTag("nav:${t.name}"),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            // Without its name on screen, the icon carries it for screen readers.
            Icon(
                t.icon,
                contentDescription = if (showsName) null else name,
                tint = content,
                modifier = Modifier.size(lerp(25.dp, 22.dp, labelFraction)),
            )
            if (labelFraction > 0f) {
                Text(
                    name,
                    color = content,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = if (selected) FontWeight.Black else FontWeight.SemiBold,
                    modifier = Modifier
                        .padding(top = (2 * labelFraction).dp)
                        .foldHeight(labelFraction)
                        .graphicsLayer { alpha = labelFraction }
                        .then(if (showsName) Modifier else Modifier.clearAndSetSemantics { }),
                )
            }
        }
    }
}

/** Lays the content out at [fraction] of its height (the name's line folds away with the label). */
private fun Modifier.foldHeight(fraction: Float) = layout { measurable, constraints ->
    val p = measurable.measure(constraints)
    val h = (p.height * fraction).roundToInt()
    layout(p.width, h) { p.place(0, h - p.height) }
}

private val DockEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private const val LABEL_MS = 300

/** 48 dp tabs plus the 5 dp inner margin: the touch-target minimum holds while compact too. */
private val COMPACT_HEIGHT = 58.dp
