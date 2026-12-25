package ru.aktime.core.designsystem

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader.TileMode
import android.os.Build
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
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import ru.aktime.core.preferences.Opt
import kotlin.math.roundToInt

internal val LocalGlassBackdrop = compositionLocalOf<LiveGlassBackdrop?> { null }
internal val LocalGlassOverlayBackdrop = compositionLocalOf<LiveGlassBackdrop?> { null }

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
    val live = wallpaper && Build.VERSION.SDK_INT >= 31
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
    Box(Modifier.fillMaxSize().onSizeChanged { viewport = it }
        .then(if (screen == null) Modifier else Modifier.captureForGlass(screen))) {
        Spacer(Modifier.matchParentSize().then(if (background == null) Modifier else Modifier.captureForGlass(background))
            .drawWithCache {
                onDrawBehind {
                    drawRect(colors.background)
                    if (image != null) drawImage(image, dstSize = viewport)
                }
            })
        CompositionLocalProvider(
            LocalGlassBackdrop provides background,
            LocalGlassOverlayBackdrop provides screen,
            content = content
        )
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
    val underneath = LocalGlassBackdrop.current
    val plane = if (enabled && underneath != null) rememberGlassLayer(underneath) else null
    Box(modifier, propagateMinConstraints = true) {
        if (enabled) {
            Spacer(Modifier.matchParentSize().then(if (plane == null) Modifier else Modifier.captureForGlass(plane))
                .liquidMaterial(radius, tint, backdrop = underneath))
        }
        CompositionLocalProvider(LocalGlassBackdrop provides (plane ?: underneath), content = content)
    }
}

@Composable
fun LiveGlassNavigationSurface(backdrop: LiveGlassBackdrop, modifier: Modifier, content: @Composable () -> Unit) {
    val radius = 30.dp
    Box(modifier.shadow(8.dp, RoundedCornerShape(radius), clip = false)
        .liquidMaterial(radius, MaterialTheme.colorScheme.surface, raised = true, backdrop = backdrop,
            blurRadius = 5.dp), content = { content() })
}

@Composable
internal fun Modifier.overlayGlass(radius: Dp, tint: Color): Modifier =
    liquidMaterial(radius, tint, raised = true, backdrop = LocalGlassOverlayBackdrop.current, overlay = true)

@Composable
internal fun Modifier.liquidMaterial(
    radius: Dp, tint: Color, raised: Boolean = false, backdrop: LiveGlassBackdrop? = LocalGlassBackdrop.current,
    blurRadius: Dp = if (raised) 10.dp else 8.dp, overlay: Boolean = false
): Modifier {
    val profile = LocalProfile.current
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < .5f
    val opaque = profile[Opt.contrast]
    val lensModifier = if (backdrop != null && !opaque && Build.VERSION.SDK_INT >= 31) {
        Modifier.sampleGlass(backdrop, radius, tint, blurRadius, if (raised) 1.10f else .85f, overlay)
    } else Modifier.drawWithCache {
        val rim = Brush.linearGradient(
            .0f to Color.White.copy(alpha = if (dark) .43f else .98f),
            .48f to colors.outlineVariant.copy(alpha = if (dark) .40f else .56f),
            .72f to colors.outlineVariant.copy(alpha = .24f),
            1f to Color.White.copy(alpha = if (dark) .24f else .93f)
        )
        val wash = Brush.verticalGradient(listOf(
            tint.copy(alpha = if (opaque) 1f else .88f), tint.copy(alpha = if (opaque) 1f else .61f)
        ))
        val corner = CornerRadius(radius.toPx())
        onDrawBehind {
            drawRoundRect(wash, cornerRadius = corner)
            drawRoundRect(rim, cornerRadius = corner, style = Stroke(2.dp.toPx()))
        }
    }
    return clip(RoundedCornerShape(radius)).then(lensModifier)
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
        float2 axis = edge.x > edge.y ? float2(1.0, 0.0) : float2(0.0, 1.0);
        float2 normal = sign(fromCenter) * (length(outside) > 0.001 ? normalize(outside) : axis);
        float curvature = 1.0 - smoothstep(0.0, 14.0, depth);
        float2 bent = point - fromCenter * 0.032 - normal * unit * (23.0 * strength * curvature);
        half3 scene = backdrop.eval(bent + origin).rgb;
        float opacity = mix(mix(0.59, 0.46, night), mix(0.81, 0.78, night), overlay);
        half3 glass = mix(scene, tint.rgb, half(opacity - curvature * 0.30));

        float light = clamp(dot(normal, float2(-0.55, -0.83)), -1.0, 1.0);
        float rimDistance = (depth - 1.0) / 1.05;
        float innerDistance = (depth - 3.5) / 2.1;
        float glint = exp(-rimDistance * rimDistance);
        float inner = exp(-innerDistance * innerDistance);
        glass *= half(1.0 - max(-light, 0.0) * (inner * 0.12 + glint * 0.06));
        glass = mix(glass, half3(1.0), half(glint * (0.09 + max(light, 0.0) * 0.43)));
        return half4(glass, 1.0);
    }
"""
