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
import androidx.compose.ui.graphics.Color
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
        error = accent, onError = onAccent, errorContainer = high, onErrorContainer = fg
    )
}

@Composable
fun AkTheme(profile: Profile, content: @Composable () -> Unit) {
    val system = isSystemInDarkTheme()
    val dark = when (profile[Opt.theme]) { "system" -> system; "dark" -> true; else -> false }
    val context = LocalContext.current
    val colors = remember(profile, dark, context) {
        val pair = accents[profile[Opt.accent]] ?: accents.getValue("teal")
        val accent = if (profile[Opt.dynamic] && Build.VERSION.SDK_INT >= 31) {
            if (dark) dynamicDarkColorScheme(context).primary else dynamicLightColorScheme(context).primary
        } else if (dark) pair.second else pair.first
        neutralScheme(dark, profile[Opt.amoled], profile[Opt.contrast], accent)
    }
    val density = LocalDensity.current
    val scale = when (profile[Opt.font]) { "small" -> .92f; "large" -> 1.14f; else -> 1f }
    val rhythm = Rhythm(
        when(profile[Opt.space]) { "compact" -> 8.dp; "wide" -> 16.dp; else -> 12.dp },
        when(profile[Opt.corner]) { "small" -> 10.dp; "large" -> 28.dp; else -> 20.dp },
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
    val style = LocalProfile.current[Opt.surface]
    Surface(modifier, shape = RoundedCornerShape(LocalRhythm.current.radius), color = color,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = border ?: if (style == "outline") BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
        shadowElevation = if (style == "shadow") 3.dp else 0.dp) { Column(content = content) }
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
}

@Composable
fun Segments(labels: List<String>, selected: Int, modifier: Modifier = Modifier, choose: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val pulse = rememberPulse()
    Row(modifier.fillMaxWidth().background(colors.surfaceContainerHigh, RoundedCornerShape(24.dp)).padding(3.dp)) {
        labels.forEachIndexed { i, title ->
            val isSelected = i == selected
            val bg by animateColorAsState(if (isSelected) colors.primary else Color.Transparent,
                tween(LocalRhythm.current.ms), label = "Выбор")
            Surface(onClick = { pulse(); choose(i) }, shape = RoundedCornerShape(24.dp), color = bg,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { this.selected = isSelected }) {
                Box(contentAlignment = Alignment.Center) {
                    Text(title, color = if (isSelected) colors.onPrimary else colors.onSurface,
                        style = MaterialTheme.typography.labelLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
    }
}

@Composable
fun Empty(message: String, icon: Int, modifier: Modifier = Modifier, action: String? = null, onClick: () -> Unit = {}) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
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
