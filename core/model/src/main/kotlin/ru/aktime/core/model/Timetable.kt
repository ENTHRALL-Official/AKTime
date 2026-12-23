package ru.aktime.core.model

import java.time.*

data class Bell(val start: LocalTime, val end: LocalTime) {
    operator fun contains(time: LocalTime) = time >= start && time < end
    fun progress(time: LocalTime) = ((time.toSecondOfDay() - start.toSecondOfDay()).toFloat() /
        (end.toSecondOfDay() - start.toSecondOfDay())).coerceIn(0f, 1f)
    val label get() = "$start – $end"
}

object BellScheduleResolver {
    private fun grid(vararg slots: String) = slots.map { range ->
        range.takeIf { it.isNotEmpty() }?.split("-")?.let { Bell(LocalTime.parse(it[0]), LocalTime.parse(it[1])) }
    }
    private val monday = grid("10:15-10:55", "08:30-10:05", "11:15-12:50", "13:30-15:05", "15:15-16:50", "17:00-18:35", "18:45-20:20")
    private val regular = grid("", "08:30-10:05", "10:25-12:00", "12:40-14:15", "14:25-16:00", "16:10-17:45", "17:55-19:30")
    private val short = grid("", "08:30-09:45", "09:55-11:10", "11:40-12:55", "13:05-14:20", "14:30-15:45")
    fun resolve(day: DayOfWeek, number: Int, shortened: Boolean = false): Bell? = when {
        day == DayOfWeek.SUNDAY -> null
        shortened -> short.getOrNull(number)
        day == DayOfWeek.MONDAY -> monday.getOrNull(number)
        else -> regular.getOrNull(number)
    }
}

private val suffix = Regex("""\s*[\[(]\s*(?:(?:подгруппа|п\s*/\s*г)\s*)?([12])(?:\s*(?:подгруппа|п\s*/\s*г))?\s*[)\]]\s*$""", RegexOption.IGNORE_CASE)
fun parseSubject(raw: String): Pair<String, Int?> {
    val match = suffix.find(raw)
    return (match?.let { raw.take(it.range.first) } ?: raw).trim().replace(Regex("\\s+"), " ") to
        match?.groupValues?.get(1)?.toInt()
}

data class Course(val title: String, val variants: List<Lesson>)
data class Slot(val date: LocalDate, val number: Int, val bell: Bell?, val courses: List<Course>) {
    fun current(now: LocalDateTime) = date == now.toLocalDate() && bell != null && now.toLocalTime() in bell
    fun finished(now: LocalDateTime) = date < now.toLocalDate() ||
        (date == now.toLocalDate() && bell != null && now.toLocalTime() >= bell.end)
}

fun Week.slots(date: LocalDate, subgroup: Int, shortened: Boolean): List<Slot> =
    lessons.filter { it.date == date.toString() && (it.subgroup == null || subgroup == 0 || it.subgroup == subgroup) }
        .groupBy { it.number }.entries.sortedBy { if (it.key == 0) 3 else it.key * 2 }
        .map { (n, records) ->
            val courses = records.groupBy { it.subject.lowercase() }.values.map {
                Course(it.first().subject, it.sortedBy { lesson -> lesson.subgroup })
            }
            Slot(date, n, BellScheduleResolver.resolve(date.dayOfWeek, n, shortened), courses)
        }

fun List<Slot>.visible(now: LocalDateTime, hidePast: Boolean) =
    if (hidePast) filterNot { it.date == now.toLocalDate() && it.finished(now) } else this

fun List<Week>.onDate(day: LocalDate) = firstOrNull { it.monday == day.monday().toString() }

fun List<Week>.upcoming(now: LocalDateTime, subgroup: Int, short: Set<String>, future: Boolean): Slot? {
    val today = now.toLocalDate()
    return flatMap { week ->
        week.lessons.map { it.date }.distinct().flatMap { iso ->
            val date = LocalDate.parse(iso)
            if (date == today || (future && date > today)) week.slots(date, subgroup, iso in short) else emptyList()
        }
    }.filter { it.bell != null && !it.finished(now) }.minWithOrNull(compareBy({ it.date }, { it.bell?.start }))
}
