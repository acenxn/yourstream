package dev.yourstream.ui.screens.navigation

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.yourstream.ui.core.LocalReducedMotion
import dev.yourstream.ui.core.focusHighlight
import dev.yourstream.ui.screens.navigation.glass.GlassBarSurface
import dev.yourstream.ui.screens.navigation.jelly.JellyMotion
import dev.yourstream.ui.screens.navigation.jelly.drawJellyGlow
import dev.yourstream.ui.screens.navigation.jelly.drawJellyPill
import dev.yourstream.ui.screens.navigation.jelly.jellyPillPath
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** Height of the floating bar with its margins, for content that scrolls under it. */
val FloatingBarClearance: Dp = 64.dp + 24.dp

/**
 * NuvioMobile's floating liquid-glass navigation bar with spring-driven jelly capsule physics:
 * frosted/refracted backdrop via Haze + optional AGSL chromatic rim on API 33+, draggable active
 * capsule with radial glow, rubber-band pull, RTL-aware indexing, and adaptive scroll folding.
 *
 * One label fraction (1 = names shown, 0 = icons only) eases over 300 ms (cubic 0.2, 0, 0, 1)
 * driving height (58 → 64 dp so touch targets stay >= 48 dp), side margins (58 → 28 dp), and
 * label folding together. Reduced motion snaps springs immediately with no animation loop.
 */
@Composable
fun FloatingNavigationBar(
    current: TopLevel?,
    onSelect: (TopLevel) -> Unit,
    labels: Boolean,
    glow: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    hazeState: HazeState? = null,
) {
    val c = MaterialTheme.colorScheme
    val dark = c.surface.luminance() < 0.5f
    val reduced = LocalReducedMotion.current
    val shape = RoundedCornerShape(36.dp)
    val accentColor = if (dark) Color.White else c.primary
    val selectedSurface = if (dark) Color.White.copy(alpha = 0.16f) else c.onSurface.copy(alpha = 0.09f)

    val f by animateFloatAsState(
        targetValue = if (compact) 0f else 1f,
        animationSpec = if (reduced) snap() else tween(LABEL_MS, easing = NuvioEasing),
        label = "bar-labels",
    )
    val glowStrength by animateFloatAsState(
        targetValue = if (glow) 1f else 0f,
        animationSpec = if (reduced) snap() else tween(GLOW_MS, easing = NuvioEasing),
        label = "bar-glow",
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
        modifier.fillMaxWidth()
            .windowInsetsPadding(NavigationBarDefaults.windowInsets)
            .padding(horizontal = lerp(58.dp, 28.dp, f), vertical = 12.dp)
            .testTag("nav:bar"),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(
            Modifier
                .widthIn(max = 400.dp)
                .fillMaxWidth()
                .height(lerp(COMPACT_HEIGHT, 64.dp, f))
                .then(if (glow) Modifier.testTag("nav:glow") else Modifier)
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
            val tabWidth = (maxWidth - 10.dp) / MAIN_TABS.size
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
                        // Layer 1: Glass backdrop + optional drop/glow shadow + finger radial glow.
                        Box(
                            Modifier.matchParentSize()
                                .shadow(
                                    elevation = lerp(10.dp, 24.dp, glowStrength),
                                    shape = shape,
                                    ambientColor = lerp(Color.Black, Color.White.copy(alpha = 0.5f), glowStrength),
                                    spotColor = lerp(Color.Black, Color.White.copy(alpha = 0.5f), glowStrength),
                                )
                                .clip(shape)
                                .drawWithContent {
                                    drawContent()
                                    drawJellyGlow(motion.frame, accentColor.copy(alpha = glowStrength))
                                },
                        ) {
                            GlassBarSurface(hazeState, dark, Modifier.matchParentSize(), glowStrength)
                        }

                        // Layer 2: Inactive tab visuals clipped outside the moving jelly pill.
                        Box(
                            Modifier.matchParentSize().drawWithContent {
                                if (selected >= 0) {
                                    clipPath(jellyPillPath(motion.frame, MAIN_TABS.size, BAR_INSET), ClipOp.Difference) {
                                        this@drawWithContent.drawContent()
                                    }
                                } else {
                                    drawContent()
                                }
                            },
                        ) {
                            JellyTabVisualRow(effectiveLabel, active = false, dark = dark, contentScale = 1f, modifier = Modifier.matchParentSize())
                        }

                        // Layer 3: Active jelly pill + capsule semantics anchor + active clipped visuals.
                        if (selected >= 0) {
                            Box(Modifier.matchParentSize().padding(BAR_INSET)) {
                                Box(Modifier.width(tabWidth).fillMaxHeight().testTag("nav:capsule"))
                            }
                            Box(
                                Modifier.matchParentSize()
                                    .clearAndSetSemantics {}
                                    .drawWithContent {
                                        drawJellyPill(
                                            frame = motion.frame,
                                            count = MAIN_TABS.size,
                                            surfaceColor = selectedSurface,
                                            glowColor = accentColor.copy(alpha = glowStrength),
                                            insetDp = BAR_INSET,
                                        ) { drawContent() }
                                    },
                            ) {
                                JellyTabVisualRow(
                                    label = effectiveLabel,
                                    active = true,
                                    dark = dark,
                                    contentScale = motion.frame.contentScale,
                                    modifier = Modifier.matchParentSize(),
                                )
                            }
                        }

                        // Layer 4: Interactive & accessible tab hit targets.
                        Row(Modifier.matchParentSize().padding(BAR_INSET).selectableGroup()) {
                            MAIN_TABS.forEachIndexed { i, t ->
                                val visualIdx = visualNavIndex(i, MAIN_TABS.size, isRtl)
                                val name = stringResource(t.label)
                                val showsName = effectiveLabel > 0.5f
                                Box(
                                    Modifier.weight(1f).fillMaxHeight()
                                        .clip(RoundedCornerShape(30.dp))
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
                                        .semantics { if (!showsName) contentDescription = name }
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

@Composable
private fun JellyTabVisualRow(
    label: Float,
    active: Boolean,
    dark: Boolean,
    contentScale: Float,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    val contentColor = when {
        active -> if (dark) Color.White else c.onSurface
        else -> if (dark) Color(0xFF9E9EA3) else c.onSurfaceVariant
    }
    val showsName = label > 0.5f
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
                    Icon(t.icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(lerp(26.dp, 24.dp, label)))
                    if (label > 0f) {
                        Text(
                            text = name,
                            color = contentColor,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier
                                .padding(top = (2 * label).dp)
                                .foldHeight(label)
                                .graphicsLayer { alpha = label }
                                .then(if (showsName && !active) Modifier else Modifier.clearAndSetSemantics { }),
                        )
                    }
                }
            }
        }
    }
}

internal fun visualNavIndex(logicalIndex: Int, count: Int, isRtl: Boolean): Int =
    if (logicalIndex in 0 until count && isRtl) count - 1 - logicalIndex else logicalIndex

internal fun logicalNavIndex(visualIndex: Int, count: Int, isRtl: Boolean): Int =
    if (visualIndex in 0 until count && isRtl) count - 1 - visualIndex else visualIndex

private suspend fun PointerInputScope.detectJellyTabGestures(
    motion: JellyMotion,
    density: Float,
    count: Int,
    selectedVisualIndex: () -> Int,
    isRtl: () -> Boolean,
    onSelectTab: (Int) -> Unit,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        motion.begin(down.position.x / density, down.position.y / density)
        var claimed = false
        var finished = false
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (!motion.dragging) {
                    finished = true
                    break
                }
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (event.changes.count { it.pressed } > 1) break
                val delta = change.position - down.position
                if (max(abs(delta.x), abs(delta.y)) > viewConfiguration.touchSlop) claimed = true
                if (claimed) change.consume()
                awaitPointerEvent(PointerEventPass.Main)
                if (!motion.dragging) {
                    finished = true
                    break
                }
                if (change.isConsumed && !claimed) break
                motion.drag(delta.x / density, delta.y / density)
                if (!change.pressed) {
                    val visualIndex = motion.finish()
                    val logicalIndex = logicalNavIndex(visualIndex, count, isRtl())
                    finished = true
                    onSelectTab(logicalIndex)
                    change.consume()
                    break
                }
            }
        } finally {
            if (!finished) {
                motion.cancel(selectedVisualIndex())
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

private val BAR_INSET = 5.dp
private val NuvioEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private const val LABEL_MS = 300
private const val GLOW_MS = 420
/** 48 dp tabs plus the 5 dp inner margin: the touch-target minimum holds while compact too. */
private val COMPACT_HEIGHT = 58.dp
