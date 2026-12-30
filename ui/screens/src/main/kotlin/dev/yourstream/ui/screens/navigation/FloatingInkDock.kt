package dev.yourstream.ui.screens.navigation

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import dev.yourstream.ui.core.LocalMangaStyle
import dev.yourstream.ui.core.LocalReducedMotion
import dev.yourstream.ui.core.Manga
import dev.yourstream.ui.core.focusHighlight
import dev.yourstream.ui.screens.navigation.jelly.JellyMotion
import dev.yourstream.ui.screens.navigation.jelly.drawJellyBlock
import dev.yourstream.ui.screens.navigation.jelly.jellyBlockPath

/**
 * The manga style's floating dock navigation bar with Nuvio's adaptive scroll folding and
 * spring-driven jelly capsule physics: a bright-paper (or dark ink-container) rounded dock with a
 * thick ink outline, a hard offset ink shadow, a draggable solid-ink active block with inverted
 * icon and label, and a Manga Red top notch anchored above the active tab.
 *
 * [compact]: folds tab names away (48 → 64 dp height, 58 → 28 dp side margins) while keeping
 * every Layer 4 tab touch target at least 48 dp tall. Reduced motion snaps springs immediately.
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
    val shape = RoundedCornerShape(OUTER_CORNER)
    val innerShape = RoundedCornerShape(INNER_CORNER)

    val f by animateFloatAsState(
        targetValue = if (compact) 0f else 1f,
        animationSpec = if (reduced) snap() else tween(LABEL_MS, easing = DockEasing),
        label = "ink-dock-labels",
    )

    val layoutDirection = LocalLayoutDirection.current
    val isRtl = layoutDirection == LayoutDirection.Rtl
    val selected = MAIN_TABS.indexOf(current?.tab)
    val visualSelected = visualNavIndex(selected, MAIN_TABS.size, isRtl)
    val motion = remember(MAIN_TABS.size, isRtl) { JellyMotion(visualSelected, MAIN_TABS.size) }
    val currentSelected by rememberUpdatedState(visualSelected)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentIsRtl by rememberUpdatedState(isRtl)
    val density = LocalDensity.current
    val effectiveLabel = if (labels) f else 0f

    LaunchedEffect(visualSelected, MAIN_TABS.size, reduced) {
        if (reduced) motion.snap(visualSelected) else motion.select(visualSelected)
    }
    LaunchedEffect(motion.running, reduced) {
        if (reduced || !motion.running) return@LaunchedEffect
        var previous = withFrameNanos { it }
        while (motion.running) {
            withFrameNanos { now ->
                motion.advance((now - previous) / 1_000_000_000.0)
                previous = now
            }
        }
    }

    Box(
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(NavigationBarDefaults.windowInsets)
            .padding(start = lerp(58.dp, 28.dp, f), end = lerp(58.dp, 28.dp, f), top = 8.dp, bottom = 8.dp)
            .testTag("nav:bar"),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(
            Modifier
                .widthIn(max = 400.dp)
                .fillMaxWidth()
                .height(lerp(COMPACT_HEIGHT, 64.dp, f))
                .onSizeChanged {
                    motion.resize(it.width / density.density, it.height / density.density, MAIN_TABS.size)
                }
                .pointerInput(motion, density, MAIN_TABS.size, isRtl, reduced) {
                    if (!reduced) {
                        detectJellyTabGestures(
                            motion = motion,
                            density = density.density,
                            count = MAIN_TABS.size,
                            selectedVisualIndex = { currentSelected },
                            isRtl = { currentIsRtl },
                            onSelectTab = { logicalIndex -> MAIN_TABS.getOrNull(logicalIndex)?.let(currentOnSelect) },
                        )
                    }
                }
                .testTag(if (compact) "nav:compact" else "nav:expanded"),
        ) {
            val tabWidth = (maxWidth - BAR_INSET * 2) / MAIN_TABS.size
            val notchWidth = (tabWidth * 0.44f).coerceIn(24.dp, 44.dp)

            // Outer press scale layer.
            Box(
                Modifier.matchParentSize()
                    .graphicsLayer {
                        val frame = motion.frame
                        scaleX = frame.trackScale
                        scaleY = frame.trackScale
                    },
            ) {
                // Rubber-band vertical pull / slight horizontal squeeze layer.
                Box(
                    Modifier.matchParentSize()
                        .graphicsLayer {
                            val frame = motion.frame
                            transformOrigin = TransformOrigin(
                                if (size.width > 0) frame.originX * density.density / size.width else 0.5f,
                                0.5f,
                            )
                            scaleX = frame.trackScaleX
                            translationY = frame.trackOffsetY * density.density
                        },
                ) {
                    // Subtle panel horizontal drag offset layer.
                    Box(
                        Modifier.matchParentSize()
                            .graphicsLayer { translationX = motion.frame.panelOffset * density.density },
                    ) {
                        // Layer 1: Hard offset ink shadow, container fill, inner content, and ink border.
                        Box(
                            Modifier.matchParentSize()
                                .drawWithCache {
                                    val strokePx = 2.dp.toPx()
                                    val halfStroke = strokePx / 2f
                                    val shadowPx = 3.dp.toPx()
                                    val radiusPx = OUTER_CORNER.toPx()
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
                                },
                        ) {
                            Box(Modifier.matchParentSize().clip(shape)) {
                                // Layer 2: Inactive tab visuals clipped outside the moving jelly block.
                                Box(
                                    Modifier.matchParentSize().drawWithContent {
                                        if (selected >= 0) {
                                            clipPath(jellyBlockPath(motion.frame, MAIN_TABS.size, INNER_CORNER, BAR_INSET), ClipOp.Difference) {
                                                this@drawWithContent.drawContent()
                                            }
                                        } else {
                                            drawContent()
                                        }
                                    },
                                ) {
                                    InkDockVisualRow(
                                        label = effectiveLabel,
                                        active = false,
                                        dark = dark,
                                        ink = ink,
                                        paper = paper,
                                        contentScale = 1f,
                                        modifier = Modifier.matchParentSize(),
                                    )
                                }

                                // Layer 3: Active solid-ink block, Manga Red notch, and inverted paper visuals.
                                if (selected >= 0) {
                                    Box(Modifier.matchParentSize().padding(BAR_INSET)) {
                                        Box(Modifier.width(tabWidth).fillMaxHeight().testTag("nav:capsule"))
                                    }
                                    Box(
                                        Modifier
                                            .align(Alignment.TopStart)
                                            .padding(top = 1.dp)
                                            .graphicsLayer {
                                                translationX = BAR_INSET.toPx() +
                                                    (motion.frame.position + 0.5f) * tabWidth.toPx() -
                                                    notchWidth.toPx() / 2f
                                            }
                                            .width(notchWidth)
                                            .height(4.dp)
                                            .background(accent, RoundedCornerShape(bottomStart = 3.dp, bottomEnd = 3.dp))
                                            .testTag("nav:ink-notch"),
                                    )
                                    Box(
                                        Modifier.matchParentSize()
                                            .clearAndSetSemantics {}
                                            .drawWithContent {
                                                drawJellyBlock(
                                                    frame = motion.frame,
                                                    count = MAIN_TABS.size,
                                                    surfaceColor = ink,
                                                    cornerRadiusDp = INNER_CORNER,
                                                    insetDp = BAR_INSET,
                                                ) { drawContent() }
                                            },
                                    ) {
                                        InkDockVisualRow(
                                            label = effectiveLabel,
                                            active = true,
                                            dark = dark,
                                            ink = ink,
                                            paper = paper,
                                            contentScale = motion.frame.contentScale,
                                            modifier = Modifier.matchParentSize(),
                                        )
                                    }
                                }

                                // Layer 4: Full-height interactive & accessible tab hit targets (>= 48 dp even when compact).
                                Row(
                                    Modifier.matchParentSize()
                                        .padding(horizontal = BAR_INSET)
                                        .selectableGroup()
                                        .testTag("nav:ink-dock"),
                                ) {
                                    MAIN_TABS.forEachIndexed { i, t ->
                                        val visualIdx = visualNavIndex(i, MAIN_TABS.size, isRtl)
                                        val name = stringResource(t.label)
                                        val showsName = effectiveLabel > 0.5f
                                        Box(
                                            Modifier.weight(1f).fillMaxHeight()
                                                .clip(innerShape)
                                                .selectable(
                                                    selected = i == selected,
                                                    role = Role.Tab,
                                                    interactionSource = null,
                                                    indication = null,
                                                    onClick = {
                                                        if (reduced) motion.snap(visualIdx) else motion.select(visualIdx)
                                                        onSelect(t)
                                                    },
                                                )
                                                .focusHighlight()
                                                .semantics {
                                                    if (showsName) text = AnnotatedString(name) else contentDescription = name
                                                }
                                                .testTag("nav:${t.name}"),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InkDockVisualRow(
    label: Float,
    active: Boolean,
    dark: Boolean,
    ink: Color,
    paper: Color,
    contentScale: Float,
    modifier: Modifier = Modifier,
) {
    val contentColor = if (active) paper else ink.copy(alpha = if (dark) 0.76f else 0.84f)
    Row(modifier.padding(BAR_INSET), verticalAlignment = Alignment.CenterVertically) {
        MAIN_TABS.forEach { t ->
            val name = stringResource(t.label)
            Box(
                Modifier.weight(1f).fillMaxHeight().graphicsLayer {
                    scaleX = contentScale
                    scaleY = contentScale
                },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(
                        t.icon,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier
                            .size(24.dp)
                            .graphicsLayer { translationY = 2.dp.toPx() * label },
                    )
                    if (label > 0f) {
                        Box(
                            modifier = Modifier
                                .height(16.dp * label)
                                .clipToBounds()
                                .graphicsLayer { alpha = label },
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            Text(
                                text = name,
                                color = contentColor,
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = if (active) FontWeight.Black else FontWeight.SemiBold,
                                modifier = Modifier
                                    .wrapContentHeight(Alignment.Top, unbounded = true)
                                    .padding(top = 2.dp)
                                    .clearAndSetSemantics { },
                            )
                        }
                    }
                }
            }
        }
    }
}

private val OUTER_CORNER = 14.dp
private val INNER_CORNER = 10.dp
private val BAR_INSET = 4.dp
private val DockEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private const val LABEL_MS = 300
/** Compact floating dock height (48 dp); Layer 4 tabs span the full dock height. */
private val COMPACT_HEIGHT = 48.dp
