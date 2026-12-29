package ru.aktime.core.model

import java.time.LocalDate
import java.time.LocalDateTime

const val attendanceModule = "attendance"

data class AttendancePair(val group: String, val date: LocalDate, val number: Int, val subject: String, val subgroup: Int?) {
    fun note(id: String, end: String) = Note(attendanceModule, id, subject, mapOf(
        "group" to group, "date" to date.toString(), "number" to number.toString(),
        "subgroup" to subgroup?.toString().orEmpty(), "end" to end
    ))

    fun matches(row: Lesson) = date.toString() == row.date && number == row.number &&
        subject.equals(row.subject, ignoreCase = true) && (subgroup == null || subgroup == row.subgroup)

    companion object {
        fun from(group: String, row: Lesson) =
            AttendancePair(group, LocalDate.parse(row.date), row.number, row.subject, row.subgroup)
        fun read(note: Note) = AttendancePair(note["group"], LocalDate.parse(note["date"]),
            note["number"].toInt(), note.title, note["subgroup"].toIntOrNull())
    }
}

fun Note.attendancePair() = runCatching { AttendancePair.read(this) }.getOrNull()
fun AttendancePair.finished(now: LocalDateTime, shortened: Boolean) =
    Slot(date, number, BellScheduleResolver.resolve(date.dayOfWeek, number, shortened), emptyList()).finished(now)

fun reconcileAttendance(mark: Note, before: Week, after: Week, now: LocalDateTime): Note {
    val pair = mark.attendancePair() ?: return mark
    if (pair.group != after.group || pair.date.monday().toString() != after.monday ||
        mark["status"].isNotEmpty() || after.lessons.any(pair::matches) || before.lessons.none(pair::matches)) return mark
    val endsAt = runCatching { java.time.LocalTime.parse(mark["end"]) }.getOrNull()
    if (pair.date < now.toLocalDate() || (pair.date == now.toLocalDate() && endsAt != null && now.toLocalTime() >= endsAt)) return mark
    val oldPairs = before.lessons.map { AttendancePair.from(before.group, it) }.toSet()
    val added = after.lessons.filter { AttendancePair.from(after.group, it) !in oldPairs }
        .filter { pair.subgroup == null || it.subgroup == null || pair.subgroup == it.subgroup }
    val candidates = added.filter { it.subject.equals(pair.subject, true) }.ifEmpty {
        added.filter { it.date == pair.date.toString() && it.number == pair.number }
    }
    return if (candidates.isEmpty()) mark.change("status" to "cancelled")
    else mark.change("status" to "pending", *candidates.mapIndexed { index, lesson ->
        "candidate/$index" to LessonRef(LocalDate.parse(lesson.date), lesson.number, lesson.subject).reference
    }.toTypedArray())
}
