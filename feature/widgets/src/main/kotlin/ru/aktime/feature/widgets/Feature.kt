package ru.aktime.feature.widgets

import android.widget.FrameLayout
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.koinInject
import ru.aktime.core.designsystem.LocalProfile
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.model.CollegeClock
import ru.aktime.core.model.ScheduleRepository
import ru.aktime.core.model.Week
import ru.aktime.core.model.onDate
import ru.aktime.core.navigation.ModuleFeature
import ru.aktime.core.navigation.ModuleKey
import ru.aktime.core.navigation.WidgetController
import ru.aktime.core.preferences.Option
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module
import kotlin.math.roundToInt

object Feature : ModuleFeature(
    id = "widgets",
    title = "Виджеты",
    icon = Art.drawable.ic_widgets,
    description = "Расписание на рабочем столе Android с отдельным оформлением каждого виджета.",
    category = "Моя неделя",
    topic = "app",
) {
    override val koinModule = module {
        single<WidgetController> { AndroidWidgetController(androidContext()) }
    }
    override val settings: List<Option<*>> = emptyList()
    override val widgets = emptyList<ru.aktime.core.navigation.HomeWidgetProvider>()

    @Composable override fun Screen(key: ModuleKey) {
        WidgetEditor()
    }
}

@Composable
private fun WidgetEditor() {
    val context = LocalContext.current
    val profile = LocalProfile.current
    val clock = koinInject<CollegeClock>()
    val repository = koinInject<ScheduleRepository>()
    val now by clock.minutes.collectAsStateWithLifecycle(clock.now())
    val today = now.toLocalDate()
    val weeksFlow = remember(profile.group, today, repository) {
        repository.weeks(profile.group, today, today.plusDays(1))
    }
    val weeks by weeksFlow.collectAsStateWithLifecycle(emptyList<Week>())
    var active by remember { mutableStateOf(ScheduleWidgets.ids(context).toList().sorted()) }
    val revision by ScheduleWidgets.changes.collectAsStateWithLifecycle()
    LifecycleResumeEffect(context) {
        active = ScheduleWidgets.ids(context).toList().sorted()
        onPauseOrDispose {}
    }
    LaunchedEffect(revision, context) { active = ScheduleWidgets.ids(context).toList().sorted() }
    val saved = remember(context, active, revision) {
        active.associateWith { ScheduleWidgets.settings(context, it) }
    }
    var selectedDay by rememberSaveable {
        mutableStateOf(WidgetDay.entries.firstOrNull { day -> saved.values.any { it.day == day } } ?: WidgetDay.TODAY)
    }
    var selectedId by rememberSaveable { mutableIntStateOf(-1) }
    var draft by rememberSaveable(selectedDay) { mutableStateOf(WidgetSettings(day = selectedDay).encode()) }
    var large by rememberSaveable { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf("") }
    val idsForDay = saved.filterValues { it.day == selectedDay }.keys
    val id = selectedId.takeIf { it in idsForDay } ?: idsForDay.firstOrNull()
    val settings = id?.let(saved::getValue) ?: remember(draft) { WidgetSettings.decode(draft) }
    fun contentFor(day: WidgetDay): DayContent {
        val date = today.plusDays(day.offset)
        return widgetDay(date, now, weeks.onDate(date), profile.subgroup,
            date.toString() in profile.shortDays, profile.group.isNotEmpty())
    }
    fun change(updated: WidgetSettings) {
        if (updated == settings) return
        message = ""
        if (id == null) draft = updated.encode()
        else ScheduleWidgets.save(context, id, updated, contentFor(updated.day), profile)
    }
    val content = contentFor(settings.day)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WidgetDay.entries.forEach { day ->
                val widgets = saved.filterValues { it.day == day }.keys.toList()
                widgets.ifEmpty { listOf(-1) }.forEachIndexed { index, widgetId ->
                    val title = if (widgets.size > 1) "${day.title} · ${index + 1}" else day.title
                    FilterChip(selectedDay == day && (id ?: -1) == widgetId, {
                        selectedDay = day
                        selectedId = widgetId
                        message = ""
                    }, { Text(title) })
                }
            }
        }
        Text(
            if (id == null) "Этот виджет ещё не добавлен."
            else "Изменения сразу видны на рабочем столе.",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("Предпросмотр", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            FilterChip(!large, { large = false }, { Text("4 × 2") })
            FilterChip(large, { large = true }, { Text("Большой") })
        }
        val previewHeight = if (large) 316 else MIN_WIDGET_SIZE.roundToInt()
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val previewWidth = minOf(maxWidth, if (large) 350.dp else 286.dp)
            val views = remember(context, settings, content, previewWidth, previewHeight, profile) {
                widgetViews(context, settings, content, previewWidth.value, previewHeight.toFloat(), profile = profile)
            }
            AndroidView(factory = { FrameLayout(it) },
                modifier = Modifier.width(previewWidth).height(previewHeight.dp),
                update = { frame ->
                    frame.removeAllViews()
                    frame.addView(views.apply(frame.context, frame), FrameLayout.LayoutParams(-1, -1))
                })
        }
        HorizontalDivider()
        Choices("Тема", WidgetTheme.entries, settings.theme, WidgetTheme::title) { change(settings.copy(theme = it)) }
        Choices("Цвет акцента", WidgetAccent.entries, settings.accent, WidgetAccent::title) {
            change(settings.copy(accent = it))
        }
        Text("Непрозрачность фона · ${settings.opacity}%")
        Slider(value = settings.opacity.toFloat(), onValueChange = { change(settings.copy(opacity = it.roundToInt())) },
            valueRange = 65f..100f, modifier = Modifier.semantics { contentDescription = "Непрозрачность фона" })
        WidgetSwitch("Подсветка текущей пары", settings.highlight) { change(settings.copy(highlight = it)) }
        WidgetSwitch("Показывать преподавателя", settings.teacher) { change(settings.copy(teacher = it)) }
        WidgetSwitch("Показывать время окончания", settings.endTime) { change(settings.copy(endTime = it)) }
        if (id == null) {
            Button(onClick = {
                message = if (ScheduleWidgets.pin(context, settings)) "Подтвердите добавление на рабочем столе Android."
                else "Откройте список виджетов на рабочем столе и выберите «${settings.day.title}» в разделе AKTime."
            }) { Text("Добавить на рабочий стол") }
        }
        if (id == null && message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun <T> Choices(title: String, options: List<T>, selected: T, label: (T) -> String, onChoice: (T) -> Unit) {
    Text(title, style = MaterialTheme.typography.titleSmall)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { item ->
            FilterChip(selected == item, { onChoice(item) }, { Text(label(item)) })
        }
    }
}

@Composable
private fun WidgetSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onChange, modifier = Modifier.semantics { contentDescription = label })
    }
}
