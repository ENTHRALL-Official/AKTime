package ru.aktime.core.designsystem

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

val LocalScheduleBottomOverlay = compositionLocalOf { 0.dp }

class LiveGlassBackdrop internal constructor(
    internal val layer: GraphicsLayer,
    internal val underneath: LiveGlassBackdrop?
) {
    internal var origin by mutableStateOf(Offset.Unspecified)
}

@Composable
fun rememberLiveGlassBackdrop(): LiveGlassBackdrop = rememberGlassLayer(LocalGlassBackdrop.current)

@Composable
internal fun rememberGlassLayer(underneath: LiveGlassBackdrop? = null): LiveGlassBackdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer, underneath) { LiveGlassBackdrop(layer, underneath) }
}

fun Modifier.captureForGlass(backdrop: LiveGlassBackdrop): Modifier =
    onGloballyPositioned { backdrop.origin = it.localToScreen(Offset.Zero) }
        .drawWithContent {
            if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
                backdrop.layer.record { this@drawWithContent.drawContent() }
                drawLayer(backdrop.layer)
            } else drawContent()
        }

private fun DrawScope.drawBackdrop(backdrop: LiveGlassBackdrop, origin: Offset) {
    backdrop.underneath?.let { drawBackdrop(it, origin) }
    val position = backdrop.origin
    if (position.isSpecified) {
        val offset = position - origin
        translate(offset.x, offset.y) { drawLayer(backdrop.layer) }
    }
}

@RequiresApi(31)
@Composable
internal fun Modifier.sampleGlass(
    backdrop: LiveGlassBackdrop, radius: Dp, tint: Color, blurRadius: Dp,
    strength: Float, overlay: Boolean
): Modifier {
    val layer = rememberGraphicsLayer()
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    var origin by remember { mutableStateOf(Offset.Unspecified) }
    val shader = if (Build.VERSION.SDK_INT >= 33) remember { RuntimeShader(LensShader) } else null

    return this
            .onGloballyPositioned { origin = it.localToScreen(Offset.Zero) }
            .drawWithCache {
                // Filter only the surface and the surrounding pixels its lens can reach.
                val bleed = ceil((26.dp + blurRadius * 2).toPx()).toInt()
                val band = IntSize(size.width.toInt() + bleed * 2, size.height.toInt() + bleed * 2)
                val shift = bleed.toFloat()
                val blur = RenderEffect.createBlurEffect(blurRadius.toPx(), blurRadius.toPx(), Shader.TileMode.CLAMP)
                val effect = if (Build.VERSION.SDK_INT >= 33 && shader != null) {
                    shader.setFloatUniform("bounds", size.width, size.height)
                    shader.setFloatUniform("origin", shift, shift)
                    shader.setFloatUniform("inputOffset", shift, shift)
                    shader.setFloatUniform("radius", minOf(radius.toPx(), size.minDimension / 2))
                    shader.setFloatUniform("unit", 1.dp.toPx())
                    shader.setFloatUniform("strength", strength)
                    shader.setFloatUniform("night", if (dark) 1f else 0f)
                    shader.setFloatUniform("overlay", if (overlay) 1f else 0f)
                    shader.setColorUniform("tint", tint.toArgb())
                    RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(shader, "backdrop"), blur)
                } else blur
                layer.renderEffect = effect.asComposeRenderEffect()
                onDrawBehind {
                    val panelOrigin = origin
                    val sourceOrigin = backdrop.origin
                    if (panelOrigin.isSpecified && sourceOrigin.isSpecified &&
                        drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
                        layer.record(size = band) {
                            drawRect(colors.background)
                            drawBackdrop(backdrop, panelOrigin - Offset(shift, shift))
                        }
                        translate(-shift, -shift) { drawLayer(layer) }
                        if (shader == null) drawRect(tint.copy(alpha = if (overlay) .72f else .58f))
                    } else drawRect(tint)
                }
            }
}
