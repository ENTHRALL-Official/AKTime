package ru.aktime.core.designsystem

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import ru.aktime.core.preferences.*
import ru.aktime.core.model.*
import java.time.*
import androidx.compose.foundation.layout.WindowInsets
import android.os.Build
import java.time.format.DateTimeFormatter
import java.util.Locale

val LocalProfile = staticCompositionLocalOf { Profile() }
val LocalRhythm = staticCompositionLocalOf { Rhythm() }
data class Rhythm(val gap: Dp = 12.dp, val radius: Dp = 20.dp, val motion: String = "full") {
    val ms get() = when(motion) { "off" -> 0; "reduced" -> 100; else -> 230 }
}

val accents = mapOf(
    "teal" to (Color(0xFF006D65) to Color(0xFF59DDCC)),
    "blue" to (Color(0xFF155BCD) to Color(0xFF87B4FF)),
    "green" to (Color(0xFF226B37) to Color(0xFF86DE92)),
    "purple" to (Color(0xFF7041BB) to Color(0xFFC7A0FF)),
    "pink" to (Color(0xFFAE246B) to Color(0xFFFF93C3)),
    "orange" to (Color(0xFFAA4500) to Color(0xFFFF994D))
)

internal fun neutralScheme(dark: Boolean, amoled: Boolean, contrast: Boolean, accent: Color): ColorScheme {
    fun gray(day: Int, night: Int): Color {
        val value = if (dark) night else day
        return Color(value, value, value)
    }
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val fg = if (contrast) gray(0,255) else gray(19,248)
    val muted = if (contrast) fg else gray(82,188)
    val surface = gray(255, if (amoled) 15 else 28)
    val bg = gray(244, if (amoled) 0 else 13)
    val high = gray(233,43)
    val onAccent = if (dark) Color.Black else Color.White
    val error = when {
        dark && contrast -> Color(0xFFFFB4AB)
        dark -> Color(0xFFF2B8B5)
        contrast -> Color(0xFF9C1C14)
        else -> Color(0xFFB3261E)
    }
    val onError = when {
        dark && contrast -> Color(0xFF540B07)
        dark -> Color(0xFF601410)
        else -> Color.White
    }
    val errorContainer = if (dark) Color(0xFF8C1D18) else Color(0xFFF9DEDC)
    val onErrorContainer = if (dark) Color(0xFFF9DEDC) else Color(0xFF410E0B)
    return base.copy(
        primary = accent, onPrimary = onAccent, primaryContainer = high, onPrimaryContainer = fg,
        inversePrimary = accent, secondary = accent, onSecondary = onAccent,
        secondaryContainer = high, onSecondaryContainer = accent, tertiary = accent, onTertiary = onAccent,
        tertiaryContainer = high, onTertiaryContainer = fg,
        background = bg, onBackground = fg, surface = surface, onSurface = fg,
        surfaceVariant = high, onSurfaceVariant = muted, surfaceTint = Color.Transparent,
        surfaceBright = gray(255,56), surfaceDim = gray(224,10),
        surfaceContainerLowest = gray(255,6), surfaceContainerLow = gray(248,22),
        surfaceContainer = surface, surfaceContainerHigh = high, surfaceContainerHighest = gray(225,55),
        outline = muted, outlineVariant = if (contrast) muted else gray(206,69),
        inverseSurface = fg, inverseOnSurface = bg, scrim = Color.Black,
        error = error, onError = onError, errorContainer = errorContainer, onErrorContainer = onErrorContainer
    )
}

internal fun presetScheme(base: ColorScheme, preset: String, dark: Boolean, amoled: Boolean): ColorScheme {
    fun Color.tinted(alpha: Float) = base.primary.copy(alpha = alpha).compositeOver(this)
    val neutralGlass = if (dark) Color(0xFF252D3A) else Color(0xFFF7F9FC)
    return when (preset) {
        "glass" -> base.copy(
            background = if (dark) base.background else Color(0xFFF0F4FA),
            surface = (if (dark && amoled) Color(0xFF151B24) else neutralGlass).tinted(.025f),
            surfaceContainer = neutralGlass.tinted(.035f),
            surfaceContainerHigh = (if (dark) Color(0xFF2B3442) else Color(0xFFF4F7FB)).tinted(.045f),
            primaryContainer = neutralGlass.tinted(if (dark) .18f else .12f),
            secondaryContainer = neutralGlass.tinted(.10f),
            outlineVariant = if (base.outlineVariant == base.outline) base.outlineVariant
                else if (dark) Color(0xFF596674) else Color(0xFFAFBCCC)
        )
        "minimal" -> base.copy(
            background = if (dark && amoled) base.background else base.surfaceContainerLow,
            surfaceContainer = base.surfaceContainerLow,
            surfaceContainerHigh = base.surfaceVariant
        )
        "pastel" -> base.copy(
            background = when {
                !dark -> base.surface.tinted(.12f)
                amoled -> base.background
                else -> base.background.tinted(.12f)
            },
            surface = base.surface.tinted(.07f),
            surfaceVariant = (if (dark) base.surfaceVariant else base.surfaceContainerLow).tinted(.09f),
            surfaceContainer = base.surfaceContainer.tinted(.10f),
            surfaceContainerHigh = (if (dark) base.surfaceContainerHigh else base.surfaceContainerLow).tinted(.08f),
            primaryContainer = (if (dark) base.primaryContainer else base.surface).tinted(.14f),
            secondaryContainer = (if (dark) base.secondaryContainer else base.surface).tinted(.12f),
            tertiaryContainer = (if (dark) base.tertiaryContainer else base.surface).tinted(.10f)
        )
        else -> base
    }
}

@Composable
fun AkTheme(profile: Profile, content: @Composable () -> Unit) {
    val system = isSystemInDarkTheme()
    val dark = when (profile[Opt.theme]) { "system" -> system; "dark" -> true; else -> false }
    val context = LocalContext.current
    val accentId = profile[Opt.accent]
    val dynamic = profile[Opt.dynamic]
    val amoled = profile[Opt.amoled]
    val contrast = profile[Opt.contrast]
    val preset = profile[Opt.preset]
    val colors = remember(accentId, dynamic, amoled, contrast, preset, dark, context) {
        val pair = accents[accentId] ?: accents.getValue("teal")
        val accent = if (dynamic && Build.VERSION.SDK_INT >= 31) {
            if (dark) dynamicDarkColorScheme(context).primary else dynamicLightColorScheme(context).primary
        } else if (dark) pair.second else pair.first
        presetScheme(neutralScheme(dark, amoled, contrast, accent), preset, dark, amoled)
    }
    val density = LocalDensity.current
    val scale = when (profile[Opt.font]) { "small" -> .92f; "large" -> 1.14f; else -> 1f }
    val rhythm = Rhythm(
        when(profile[Opt.space]) { "compact" -> 8.dp; "wide" -> 16.dp; else -> 12.dp },
        when(profile[Opt.corner]) {
            "small" -> 10.dp
            "large" -> 28.dp
            else -> when (preset) { "minimal" -> 12.dp; "glass" -> 24.dp; else -> 20.dp }
        },
        if (android.animation.ValueAnimator.areAnimatorsEnabled()) profile[Opt.motion] else "off"
    )
    CompositionLocalProvider(LocalProfile provides profile, LocalRhythm provides rhythm,
        LocalDensity provides Density(density.density, density.fontScale * if (density.fontScale > 1f) maxOf(1f,scale) else scale)) {
        MaterialTheme(colorScheme = colors, motionScheme = MotionScheme.expressive(), content = content)
    }
}

@Composable
fun Glyph(id: Int, modifier: Modifier = Modifier, label: String? = null, tint: Color = LocalContentColor.current) {
    Icon(painterResource(id), label, modifier.size(24.dp), tint)
}

@Composable
fun Action(id: Int, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val pulse = rememberPulse()
    IconButton(onClick = {
        pulse()
        onClick()
    }, enabled = enabled, modifier = Modifier.size(48.dp)) { Glyph(id, label = label) }
}

@Composable
fun Panel(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.surface,
          border: BorderStroke? = null, content: @Composable ColumnScope.() -> Unit) {
    val profile = LocalProfile.current
    val colors = MaterialTheme.colorScheme
    val style = profile[Opt.surface]
    val glass = profile[Opt.preset] == "glass"
    val radius = LocalRhythm.current.radius
    val panelBorder = border ?: if (style == "outline") BorderStroke(1.dp, colors.outlineVariant) else null
    Surface(modifier, shape = RoundedCornerShape(radius), color = if (glass) Color.Transparent else color,
        contentColor = colors.onSurface, border = panelBorder,
        shadowElevation = when {
            style == "shadow" -> if (glass) 5.dp else 3.dp
            glass -> 2.dp
            else -> 0.dp
        }) {
        if (glass) GlassPlane(enabled = true, radius = radius, tint = color) {
            Column(content = content)
        } else Column(content = content)
    }
}

@Composable
fun GlassNavigationSurface(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val radius = 30.dp
    Box(modifier.shadow(8.dp, RoundedCornerShape(radius), clip = false)
        .liquidMaterial(radius, MaterialTheme.colorScheme.surface, raised = true), content = { content() })
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
}

@Composable
fun Segments(labels: List<String>, selected: Int, modifier: Modifier = Modifier, choose: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val pulse = rememberPulse()
    val glass = LocalProfile.current[Opt.preset] == "glass"
    val rail = if (glass) {
        Modifier.liquidMaterial(24.dp, colors.surfaceContainerHigh, raised = true)
    } else Modifier.background(colors.surfaceContainerHigh, RoundedCornerShape(24.dp))
    Row(modifier.fillMaxWidth().then(rail).padding(3.dp)) {
        labels.forEachIndexed { i, title ->
            val isSelected = i == selected
            val selectedColor = if (glass) colors.primaryContainer else colors.primary
            val selectedInk = if (glass) colors.onPrimaryContainer else colors.onPrimary
            val bg by animateColorAsState(if (isSelected) selectedColor else Color.Transparent,
                tween(LocalRhythm.current.ms), label = "Выбор")
            Surface(onClick = { pulse(); choose(i) }, shape = RoundedCornerShape(24.dp), color = bg,
                border = if (glass && isSelected) BorderStroke(1.dp, colors.primary.copy(alpha = .60f)) else null,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { this.selected = isSelected }) {
                Box(contentAlignment = Alignment.Center) {
                    Text(title, color = if (isSelected) selectedInk else colors.onSurface,
                        style = MaterialTheme.typography.labelLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
    }
}

@Composable
fun Empty(message: String, icon: Int, modifier: Modifier = Modifier, action: String? = null, onClick: () -> Unit = {}) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier
            .glassSurface(24.dp).verticalScroll(rememberScrollState()).padding(12.dp)) {
            Glyph(icon, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            Text(message, style = MaterialTheme.typography.titleMedium)
            if (action != null) TextButton(onClick = onClick) { Text(action) }
        }
    }
}

private val ru = Locale.forLanguageTag("ru")
private val dayFormat = DateTimeFormatter.ofPattern("d MMMM, EEE", ru)
private val monthFormat = DateTimeFormatter.ofPattern("LLLL yyyy", ru)
fun LocalDate.label() = format(dayFormat)
fun DayOfWeek.label() = getDisplayName(java.time.format.TextStyle.FULL, ru).replaceFirstChar { it.uppercase(ru) }
fun YearMonth.label() = format(monthFormat).replaceFirstChar { it.uppercase() }
val weekDays = listOf("Пн","Вт","Ср","Чт","Пт","Сб","Вс")

@Composable
fun DateDialog(initial: LocalDate, dismiss: () -> Unit, select: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = initial.toEpochDay() * 86_400_000)
    DatePickerDialog(onDismissRequest = dismiss, confirmButton = {
        TextButton(onClick = {
            state.selectedDateMillis?.let { select(LocalDate.ofEpochDay(it / 86_400_000)) }
            dismiss()
        }, enabled = state.selectedDateMillis != null) { Text("Готово") }
    }, dismissButton = { TextButton(onClick = dismiss) { Text("Отмена") } }) { DatePicker(state, title = null) }
}
