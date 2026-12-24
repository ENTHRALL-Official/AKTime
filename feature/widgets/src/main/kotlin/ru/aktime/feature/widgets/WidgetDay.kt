package ru.aktime.feature.widgets

import org.json.JSONObject
import ru.aktime.core.model.Week
import ru.aktime.core.model.slots
import java.time.LocalDate
import java.time.LocalDateTime

internal enum class WidgetDay(val title: String, val offset: Long) {
    TODAY("Сегодня", 0), TOMORROW("Завтра", 1)
}

internal enum class WidgetTheme(val title: String) {
    SYSTEM("Системная"), LIGHT("Светлая"), DARK("Тёмная")
}

internal enum class WidgetAccent(val title: String) {
    APP("Из AKTime"), MINT("Мята"), BLUE("Синий"), BERRY("Ягодный"), AMBER("Янтарный")
}

internal data class WidgetSettings(
    val day: WidgetDay = WidgetDay.TODAY,
    val theme: WidgetTheme = WidgetTheme.SYSTEM,
    val accent: WidgetAccent = WidgetAccent.APP,
    val opacity: Int = 100,
    val highlight: Boolean = true,
    val teacher: Boolean = false,
    val endTime: Boolean = true,
) {
    fun encode(): String = JSONObject()
        .put("day", day.name).put("theme", theme.name).put("accent", accent.name)
        .put("opacity", opacity).put("highlight", highlight).put("teacher", teacher)
        .put("endTime", endTime).toString()

    companion object {
        fun decode(value: String?, defaultDay: WidgetDay = WidgetDay.TODAY): WidgetSettings {
            val json = value?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return WidgetSettings(day = defaultDay)
            return WidgetSettings(
                WidgetDay.entries.firstOrNull { it.name == json.optString("day") } ?: defaultDay,
                WidgetTheme.entries.firstOrNull { it.name == json.optString("theme") } ?: WidgetTheme.SYSTEM,
                WidgetAccent.entries.firstOrNull { it.name == json.optString("accent") } ?: WidgetAccent.APP,
                json.optInt("opacity", 100).coerceIn(65, 100),
                json.optBoolean("highlight", true), json.optBoolean("teacher"), json.optBoolean("endTime", true),
            )
        }
    }
}

internal data class WidgetLesson(
    val start: String,
    val subject: String,
    val room: String,
    val teacher: String,
    val end: String,
    val current: Boolean,
    val number: Int? = null,
)

internal enum class DayState { LESSONS, FREE, MISSING, NO_GROUP }

internal data class DayContent(
    val date: LocalDate,
    val state: DayState,
    val lessons: List<WidgetLesson> = emptyList(),
    val boundaries: List<LocalDateTime> = emptyList(),
)

internal fun widgetDay(
    date: LocalDate,
    now: LocalDateTime,
    week: Week?,
    subgroup: Int,
    shortened: Boolean,
    hasGroup: Boolean,
): DayContent {
    if (!hasGroup) return DayContent(date, DayState.NO_GROUP)
    if (week == null) return DayContent(date, DayState.MISSING)
    val slots = week.slots(date, subgroup, shortened)
    if (slots.isEmpty()) return DayContent(date, DayState.FREE)
    val lessons = slots.flatMap { slot ->
        slot.courses.map { course ->
            WidgetLesson(
                start = slot.bell?.start?.toString() ?: "№ ${slot.number}",
                subject = course.title,
                room = course.variants.map { it.room.trim().ifBlank { "—" } }.distinct().joinToString(" / "),
                teacher = course.variants.map { it.teacher.trim() }.filter(String::isNotBlank).distinct().joinToString(" / "),
                end = slot.bell?.end?.toString().orEmpty(),
                current = slot.current(now),
                number = slot.number,
            )
        }
    }
    val boundaries = slots.mapNotNull { it.bell }.flatMap { listOf(date.atTime(it.start), date.atTime(it.end)) }
    return DayContent(date, DayState.LESSONS, lessons, boundaries)
}

internal fun nextWidgetUpdate(now: LocalDateTime, highlights: List<DayContent>): LocalDateTime =
    (highlights.flatMap { it.boundaries }.filter { it > now } + now.toLocalDate().plusDays(1).atStartOfDay()).min()
