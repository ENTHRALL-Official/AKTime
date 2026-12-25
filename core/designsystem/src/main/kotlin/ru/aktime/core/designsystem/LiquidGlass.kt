package ru.aktime.core.designsystem

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RuntimeShader
import android.graphics.Shader.TileMode
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import ru.aktime.core.preferences.Opt
import kotlin.math.roundToInt

internal val LocalGlassBackdrop = compositionLocalOf<LiveGlassBackdrop?> { null }
internal val LocalGlassOverlayBackdrop = compositionLocalOf<LiveGlassBackdrop?> { null }
private val LocalFrostedWallpaper = compositionLocalOf<FrostedWallpaper?> { null }

private class FrostedWallpaper(val shader: BitmapShader) {
    var origin by mutableStateOf(Offset.Unspecified)
}

@Composable
fun Modifier.glassSurface(
    radius: Dp, tint: Color = MaterialTheme.colorScheme.surface, raised: Boolean = false
): Modifier = if (LocalProfile.current[Opt.preset] == "glass") liquidMaterial(radius, tint, raised) else this

@Composable
fun GlassBannerSurface(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val radius = 24.dp
    Box(modifier.shadow(6.dp, RoundedCornerShape(radius), clip = false)
        .liquidMaterial(radius, MaterialTheme.colorScheme.surface, raised = true)) { content() }
}

@Composable
fun LiquidGlassHost(content: @Composable () -> Unit) {
    val profile = LocalProfile.current
    val wallpaper = profile[Opt.preset] == "glass" && !profile[Opt.contrast]
    val context = LocalContext.current
    val live = wallpaper && Build.VERSION.SDK_INT >= 31 && remember(context) {
        context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == false
    }
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    val amoled = dark && profile[Opt.amoled]
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val image = remember(viewport, colors.background, colors.primary, dark, amoled, wallpaper) {
        if (!wallpaper || viewport.width == 0 || viewport.height == 0) null
        else createBackdrop(viewport, colors.background, colors.primary, dark, amoled).asImageBitmap()
    }
    val background = if (live) rememberGlassLayer() else null
    val screen = if (live) rememberGlassLayer() else null
    val frosted = remember(image, viewport, live) {
        if (live && Build.VERSION.SDK_INT >= 33 && image != null) {
            FrostedWallpaper(frostWallpaper(image.asAndroidBitmap(), viewport))
        } else null
    }
    Box(Modifier.fillMaxSize().onSizeChanged { viewport = it }
        .then(if (frosted == null) Modifier else Modifier.onGloballyPositioned {
            frosted.origin = it.localToScreen(Offset.Zero)
        })
        .captureForGlass(screen)) {
        Spacer(Modifier.matchParentSize().captureForGlass(background).drawWithCache {
            val destination = IntSize(size.width.roundToInt(), size.height.roundToInt())
            onDrawBehind {
                if (image != null) drawImage(image, dstSize = destination)
                else drawRect(colors.background)
            }
        })
        CompositionLocalProvider(
            LocalGlassBackdrop provides background,
            LocalGlassOverlayBackdrop provides screen,
            LocalFrostedWallpaper provides frosted,
            content = content
        )
    }
}

// Blur the low-resolution wallpaper once per palette and viewport, then share its texture.
@RequiresApi(33)
private fun frostWallpaper(source: Bitmap, viewport: IntSize): BitmapShader {
    val scale = (320f / maxOf(source.width, source.height)).coerceAtMost(1f)
    val width = (source.width * scale).roundToInt().coerceAtLeast(1)
    val height = (source.height * scale).roundToInt().coerceAtLeast(1)
    val small = Bitmap.createScaledBitmap(source, width, height, true)
    val pixels = IntArray(width * height)
    small.getPixels(pixels, 0, width, 0, 0, width, height)
    val horizontal = IntArray(pixels.size)

    fun blurLine(input: IntArray, output: IntArray, offset: Int, stride: Int, length: Int) {
        for (position in 0 until length) {
            var red = 0
            var green = 0
            var blue = 0
            for (step in -3..3) {
                val pixel = input[offset + (position + step).coerceIn(0, length - 1) * stride]
                red += pixel ushr 16 and 255
                green += pixel ushr 8 and 255
                blue += pixel and 255
            }
            output[offset + position * stride] = android.graphics.Color.rgb(red / 7, green / 7, blue / 7)
        }
    }

    for (y in 0 until height) blurLine(pixels, horizontal, y * width, 1, width)
    for (x in 0 until width) blurLine(horizontal, pixels, x, width, height)

    val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    return BitmapShader(bitmap, TileMode.CLAMP, TileMode.CLAMP).apply {
        filterMode = BitmapShader.FILTER_MODE_LINEAR
        setLocalMatrix(Matrix().apply {
            setScale(viewport.width.toFloat() / width, viewport.height.toFloat() / height)
        })
    }
}

private fun createBackdrop(size: IntSize, background: Color, accent: Color, dark: Boolean, amoled: Boolean): Bitmap {
    val scale = (960f / maxOf(size.width, size.height)).coerceAtMost(1f)
    val bitmap = Bitmap.createBitmap(
        (size.width * scale).roundToInt().coerceAtLeast(1),
        (size.height * scale).roundToInt().coerceAtLeast(1),
        Bitmap.Config.ARGB_8888
    )
    val canvas = Canvas(bitmap)
    val w = bitmap.width.toFloat()
    val h = bitmap.height.toFloat()
    val cool = if (dark) Color(0xFF91A8C3) else Color(0xFF9AADC5)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    fun tone(hue: Color, light: Float, night: Float) =
        hue.copy(alpha = when { amoled -> night * .72f; dark -> night; else -> light }).compositeOver(background).toArgb()

    paint.shader = LinearGradient(0f, 0f, w, h, intArrayOf(
        tone(accent, .08f, .10f), background.toArgb(), tone(cool, .15f, .18f)
    ), floatArrayOf(0f, .40f, 1f), TileMode.CLAMP)
    canvas.drawPaint(paint)

    fun ribbon(top: Float, bottom: Float, hue: Color) {
        val path = Path().apply {
            moveTo(-.1f * w, top * h)
            cubicTo(.27f * w, (top + .29f) * h, .64f * w, (top - .24f) * h, 1.08f * w, (top + .08f) * h)
            lineTo(1.08f * w, (bottom + .22f) * h)
            cubicTo(.66f * w, (bottom - .24f) * h, .32f * w, (bottom + .21f) * h, -.1f * w, bottom * h)
            close()
        }
        paint.shader = LinearGradient(0f, top * h, w, bottom * h, intArrayOf(
            tone(hue, .15f, .28f), tone(hue, .10f, .13f),
            tone(cool, .20f, .27f), tone(hue, .09f, .10f)
        ), floatArrayOf(0f, .42f, .76f, 1f), TileMode.CLAMP)
        paint.maskFilter = BlurMaskFilter(minOf(w, h) * .012f, BlurMaskFilter.Blur.NORMAL)
        canvas.drawPath(path, paint)
    }
    ribbon(.12f, .29f, accent)
    ribbon(.56f, .76f, cool)
    return bitmap
}

@Composable
fun GlassPlane(
    enabled: Boolean, modifier: Modifier = Modifier, radius: Dp = LocalRhythm.current.radius,
    tint: Color = MaterialTheme.colorScheme.surface, content: @Composable () -> Unit
) {
    Box(modifier, propagateMinConstraints = true) {
        if (enabled) {
            Spacer(Modifier.matchParentSize().liquidMaterial(radius, tint))
        }
        content()
    }
}

@Composable
fun LiveGlassNavigationSurface(backdrop: LiveGlassBackdrop?, modifier: Modifier, content: @Composable () -> Unit) {
    val radius = 30.dp
    Box(modifier.shadow(4.dp, RoundedCornerShape(radius), clip = false)
        .liquidMaterial(radius, MaterialTheme.colorScheme.surface, raised = true, backdrop = backdrop,
            blurRadius = 5.dp), content = { content() })
}

@Composable
internal fun Modifier.overlayGlass(radius: Dp, tint: Color): Modifier =
    liquidMaterial(radius, tint, raised = true, backdrop = LocalGlassOverlayBackdrop.current, overlay = true)

@Composable
internal fun Modifier.liquidMaterial(
    radius: Dp, tint: Color, raised: Boolean = false, backdrop: LiveGlassBackdrop? = null,
    blurRadius: Dp = 6.dp, overlay: Boolean = false
): Modifier {
    val profile = LocalProfile.current
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    val opaque = profile[Opt.contrast]
    val wallpaper = LocalFrostedWallpaper.current
    val lensModifier = if (backdrop != null && !opaque && Build.VERSION.SDK_INT >= 31) {
        Modifier.sampleGlass(backdrop, radius, tint, blurRadius, if (raised) 1.10f else .85f, overlay)
    } else if (!opaque && !overlay && wallpaper != null && Build.VERSION.SDK_INT >= 33) {
        Modifier.frostedGlass(wallpaper, radius, tint, dark, raised)
    } else Modifier.drawWithCache {
        val rim = Brush.linearGradient(
            .0f to Color.White.copy(alpha = if (dark) .34f else .85f),
            .50f to colors.outlineVariant.copy(alpha = if (dark) .30f else .34f),
            1f to colors.outlineVariant.copy(alpha = if (dark) .22f else .30f)
        )
        val topAlpha = when {
            opaque -> 1f
            overlay -> .96f
            dark -> .64f
            else -> .80f
        }
        val bottomAlpha = when {
            opaque -> 1f
            overlay -> .90f
            dark -> .48f
            else -> .64f
        }
        val wash = Brush.verticalGradient(listOf(tint.copy(alpha = topAlpha), tint.copy(alpha = bottomAlpha)))
        val corner = CornerRadius(radius.toPx())
        onDrawBehind {
            drawRoundRect(wash, cornerRadius = corner)
            drawRoundRect(rim, cornerRadius = corner, style = Stroke(2.dp.toPx()))
        }
    }
    return clip(RoundedCornerShape(radius)).then(lensModifier)
}

@RequiresApi(33)
@Composable
private fun Modifier.frostedGlass(
    wallpaper: FrostedWallpaper, radius: Dp, tint: Color, dark: Boolean, raised: Boolean
): Modifier {
    val shader = remember { RuntimeShader(LensShader) }
    val brush = remember(shader) { ShaderBrush(shader) }
    var position by remember { mutableStateOf(Offset.Unspecified) }
    return onGloballyPositioned { position = it.localToScreen(Offset.Zero) }.drawWithCache {
        shader.setInputShader("backdrop", wallpaper.shader)
        val strength = if (raised) 1.10f else .85f
        configureLens(shader, size, 0f, radius.toPx(), 1.dp.toPx(), tint, dark, strength, overlay = false)
        var lastOrigin = Offset.Unspecified
        onDrawBehind {
            val panelPosition = position
            val wallpaperPosition = wallpaper.origin
            if (panelPosition.isSpecified && wallpaperPosition.isSpecified) {
                val origin = panelPosition - wallpaperPosition
                if (origin != lastOrigin) {
                    shader.setFloatUniform("origin", origin.x, origin.y)
                    lastOrigin = origin
                }
                drawRect(brush)
            } else drawRect(tint)
        }
    }
}

@RequiresApi(33)
internal fun configureLens(
    shader: RuntimeShader, size: Size, inset: Float,
    radius: Float, unit: Float, tint: Color, dark: Boolean, strength: Float, overlay: Boolean
) {
    shader.setFloatUniform("bounds", size.width, size.height)
    shader.setFloatUniform("origin", inset, inset)
    shader.setFloatUniform("inputOffset", inset, inset)
    shader.setFloatUniform("radius", minOf(radius, size.minDimension / 2))
    shader.setFloatUniform("unit", unit)
    shader.setFloatUniform("strength", strength)
    shader.setFloatUniform("night", if (dark) 1f else 0f)
    shader.setFloatUniform("overlay", if (overlay) 1f else 0f)
    shader.setColorUniform("tint", tint.toArgb())
}

internal const val LensShader = """
    uniform shader backdrop;
    uniform float2 bounds;
    uniform float2 origin;
    uniform float2 inputOffset;
    uniform float radius;
    uniform float unit;
    uniform float strength;
    uniform float night;
    uniform float overlay;
    layout(color) uniform half4 tint;

    half4 main(float2 inputPoint) {
        float2 point = inputPoint - inputOffset;
        float2 fromCenter = point - bounds * 0.5;
        float2 edge = abs(fromCenter) - bounds * 0.5 + radius;
        float2 outside = max(edge, 0.0);
        float depth = max(0.0, radius - length(outside) - min(max(edge.x, edge.y), 0.0)) / unit;
        float opacity = mix(mix(0.40, 0.44, night), mix(0.88, 0.84, night), overlay);
        float2 samplePoint = point - fromCenter * 0.032;
        // The center only needs one sample and a tint. The bevel is confined to the rim.
        if (depth >= 18.0) {
            return half4(mix(backdrop.eval(samplePoint + origin).rgb, tint.rgb, half(opacity)), 1.0);
        }
        float horizontal = smoothstep(-3.0 * unit, 3.0 * unit, edge.x - edge.y);
        float2 axis = float2(horizontal, 1.0 - horizontal);
        float2 normal = sign(fromCenter) * mix(axis, outside / max(length(outside), 0.001), smoothstep(0.0, unit, length(outside)));
        float curvature = 1.0 - smoothstep(0.0, 14.0, depth);
        float2 bent = samplePoint - normal * unit * (23.0 * strength * curvature);
        half3 scene = backdrop.eval(bent + origin).rgb;
        half3 glass = mix(scene, tint.rgb, half(opacity - curvature * 0.18));

        float2 lightDirection = mix(float2(-0.25, -0.96), float2(-0.55, -0.83), night);
        float light = clamp(dot(normal, lightDirection), -1.0, 1.0);
        float rimDistance = (depth - 1.3) / 1.6;
        float innerDistance = (depth - 4.2) / mix(4.2, 3.4, night);
        float glint = exp(-rimDistance * rimDistance);
        float inner = exp(-innerDistance * innerDistance);
        glass *= half(1.0 - max(-light, 0.0) * inner * mix(0.085, 0.11, night));
        glass = mix(glass, half3(1.0), half(glint * (0.08 + max(light, 0.0) * 0.38)));
        return half4(glass, 1.0);
    }
"""
