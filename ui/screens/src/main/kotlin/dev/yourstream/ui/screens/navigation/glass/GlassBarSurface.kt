package dev.yourstream.ui.screens.navigation.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

private val GlassSurfaceDarkColor = Color(0xFF1C1C1E)

@Composable
internal fun GlassBarSurface(
    hazeState: HazeState?,
    dark: Boolean,
    modifier: Modifier = Modifier,
    glowStrength: Float = 1f,
) {
    val shader = if (
        dark &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        hazeState?.blurEnabled == true &&
        glowStrength > 0f &&
        !LocalInspectionMode.current
    ) {
        remember { runCatching { RuntimeShader(GlassBarShader) }.getOrNull() }
    } else {
        null
    }
    if (shader != null && hazeState != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        RefractedGlassBar(shader, hazeState, modifier, glowStrength)
    } else {
        val baseColor = if (dark) GlassSurfaceDarkColor else MaterialTheme.colorScheme.surfaceContainerHigh
        val fillAlpha = when {
            dark && hazeState != null -> 0.55f
            dark -> 0.84f
            hazeState != null -> 0.72f
            else -> 0.94f
        }
        val topEdgeColor = if (dark) Color.White.copy(alpha = 0.27f) else Color.White.copy(alpha = 0.75f)
        val bottomEdgeColor = if (dark) Color.White.copy(alpha = 0.02f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        val edgeAlpha = if (dark) 0.45f + 0.55f * glowStrength else 0.75f + 0.25f * glowStrength
        Box(
            modifier
                .then(if (hazeState != null) Modifier.barBackdrop(hazeState, baseColor) else Modifier)
                .drawWithCache {
                    val fill = baseColor.copy(alpha = fillAlpha)
                    val edge = Brush.verticalGradient(listOf(topEdgeColor, bottomEdgeColor))
                    val width = 0.75.dp.toPx()
                    onDrawBehind {
                        drawRect(fill)
                        drawRoundRect(
                            brush = edge,
                            topLeft = Offset(width / 2, width / 2),
                            size = Size(size.width - width, size.height - width),
                            cornerRadius = CornerRadius((size.height - width) / 2),
                            style = Stroke(width),
                            alpha = edgeAlpha,
                        )
                    }
                },
        )
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun RefractedGlassBar(
    shader: RuntimeShader,
    hazeState: HazeState,
    modifier: Modifier,
    glowStrength: Float,
) {
    Box(
        modifier
            .layout { measurable, constraints ->
                val outset = 24.dp.roundToPx()
                val placeable = measurable.measure(constraints.offset(outset * 2, outset * 2))
                layout(placeable.width - outset * 2, placeable.height - outset * 2) {
                    placeable.place(-outset, -outset)
                }
            }
            .graphicsLayer {
                shader.setFloatUniform("resolution", size.width, size.height)
                shader.setFloatUniform("density", density)
                shader.setFloatUniform("outset", 24.dp.roundToPx().toFloat())
                shader.setFloatUniform("glowStrength", glowStrength)
                renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "backdrop").asComposeRenderEffect()
            }
            .barBackdrop(hazeState, GlassSurfaceDarkColor),
    )
}

private fun Modifier.barBackdrop(hazeState: HazeState, backgroundColor: Color): Modifier = hazeEffect(state = hazeState) {
    blurRadius = 24.dp
    this.backgroundColor = backgroundColor
    tints = listOf(HazeTint(Color.Transparent))
    noiseFactor = 0f
}
