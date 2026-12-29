package ru.aktime.feature.schedule

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import ru.aktime.core.preferences.Opt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import ru.aktime.core.designsystem.*
import ru.aktime.core.designsystem.R as Art

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScheduleSheet(
    onDismissRequest: () -> Unit,
    title: String,
    icon: Int,
    content: @Composable () -> Unit,
    confirmButton: (@Composable () -> Unit)? = null,
    dismissButton: (@Composable () -> Unit)? = null
) {
    val rhythm = LocalRhythm.current
    GlassBottomSheet(onDismissRequest, rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(rhythm.gap.coerceIn(8.dp, 14.dp))) {
            val colors = MaterialTheme.colorScheme
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(color = colors.primaryContainer, contentColor = colors.onPrimaryContainer,
                    shape = RoundedCornerShape(rhythm.radius.coerceAtMost(16.dp))) {
                    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        Glyph(icon)
                    }
                }
                Text(title, Modifier.weight(1f).semantics { heading() },
                    color = colors.onSurface, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Action(Art.drawable.ic_close, "Закрыть", onClick = onDismissRequest)
            }
            Box(Modifier.weight(1f, fill = false)) {
                ProvideTextStyle(MaterialTheme.typography.bodyMedium, content)
            }
            if (confirmButton != null || dismissButton != null) {
                HorizontalDivider(color = colors.outlineVariant)
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    dismissButton?.invoke()
                    confirmButton?.invoke()
                }
            }
        }
    }
}

@Composable
internal fun ScheduleTools(openJournal: () -> Unit, openTeachers: () -> Unit, modifier: Modifier = Modifier) {
    Panel(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val logicalWidth = maxWidth.value / LocalDensity.current.fontScale
            if (logicalWidth < 245f) {
                Column(Modifier.padding(3.dp)) {
                    ScheduleTool("Журнал оценок", Art.drawable.ic_task_alt, Modifier.fillMaxWidth(), open = openJournal)
                    HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    ScheduleTool("Преподаватели", Art.drawable.ic_school, Modifier.fillMaxWidth(), open = openTeachers)
                }
            } else {
                val iconAbove = logicalWidth < 315f
                Row(Modifier.fillMaxWidth().padding(3.dp), verticalAlignment = Alignment.CenterVertically) {
                    ScheduleTool("Журнал оценок", Art.drawable.ic_task_alt, Modifier.weight(1f), iconAbove, openJournal)
                    VerticalDivider(Modifier.height(22.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    ScheduleTool("Преподаватели", Art.drawable.ic_school, Modifier.weight(1f), iconAbove, openTeachers)
                }
            }
        }
    }
}

@Composable
internal fun ScheduleTool(
    label: String, icon: Int, modifier: Modifier = Modifier, iconAbove: Boolean = false, open: () -> Unit
) {
    val pulse = rememberPulse()
    val colors = MaterialTheme.colorScheme
    val action = modifier.clip(RoundedCornerShape(LocalRhythm.current.radius))
        .clickable(role = Role.Button) { pulse(); open() }.heightIn(min = 48.dp)
        .padding(horizontal = 6.dp, vertical = 6.dp)
    val content: @Composable () -> Unit = {
        Glyph(icon, tint = colors.primary)
        Text(label, style = MaterialTheme.typography.labelLarge.copy(
            hyphens = Hyphens.Auto, localeList = LocaleList("ru-RU")),
            color = colors.onSurface, textAlign = TextAlign.Center)
    }
    if (iconAbove) {
        Column(action, verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally) { content() }
    } else {
        Row(action, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) { content() }
    }
}

@Composable
internal fun StudyBadge(
    label: String, attention: Boolean = false, strong: Boolean = false,
    modifier: Modifier = Modifier, compact: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val fill = when {
        attention -> colors.errorContainer
        strong -> colors.primaryContainer
        else -> colors.secondaryContainer
    }
    val ink = when {
        attention -> colors.onErrorContainer
        strong -> colors.onPrimaryContainer
        else -> colors.onSecondaryContainer
    }
    val radius = LocalRhythm.current.radius.coerceAtMost(10.dp)
    Surface(modifier, shape = RoundedCornerShape(radius), color = fill, contentColor = ink) {
        Text(label, Modifier.padding(horizontal = if (compact) 4.dp else 8.dp, vertical = if (compact) 1.dp else 3.dp),
            style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun StudyInfo(title: String, detail: String? = null, icon: Int = Art.drawable.ic_info) {
    val colors = MaterialTheme.colorScheme
    Panel(Modifier.fillMaxWidth(), color = colors.surfaceContainer,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .55f))) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Glyph(icon, tint = colors.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (detail != null) Text(detail, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private val fullStudyDate = DateTimeFormatter.ofPattern("d MMM uuuu", Locale.forLanguageTag("ru"))
private val shortStudyDate = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("ru"))

internal fun LocalDate.studyDate(): String = format(fullStudyDate)

@Composable
internal fun StudyTextField(
    value: String, change: (String) -> Unit, label: String, singleLine: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null, trailingIcon: (@Composable () -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val glass = LocalProfile.current[Opt.preset] == "glass"
    val backdrop = if (glass) colors.surfaceContainerHigh else androidx.compose.ui.graphics.Color.Transparent
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), label = { Text(label) },
        shape = RoundedCornerShape(LocalRhythm.current.radius.coerceAtMost(18.dp)),
        singleLine = singleLine, leadingIcon = leadingIcon, trailingIcon = trailingIcon,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = backdrop,
            unfocusedContainerColor = backdrop,
            unfocusedBorderColor = colors.outline
        ))
}

@Composable
internal fun StudyPeriodBar(start: LocalDate, end: LocalDate, previous: () -> Unit, next: () -> Unit) {
    Panel(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Action(Art.drawable.ic_chevron_left, "Предыдущий период", onClick = previous)
            val label = when {
                start == end -> start.studyDate()
                start.year == end.year -> start.format(shortStudyDate) + " — " + end.studyDate()
                else -> start.studyDate() + " — " + end.studyDate()
            }
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
            Action(Art.drawable.ic_chevron_right, "Следующий период", onClick = next)
        }
    }
}
