package ru.aktime.core.model

private fun Lesson.place() = listOf(date, if (number == 0) "Классный час" else "№ $number",
    room, building, teacher).filter(String::isNotBlank).joinToString(" · ")

fun detectChanges(old: Week, fresh: Week, at: Long): List<Note> {
    require(old.group == fresh.group && old.monday == fresh.monday)
    val changes = mutableListOf<Note>()
    fun event(kind: String, before: Lesson?, after: Lesson?) {
        val row = after ?: requireNotNull(before)
        val fields = mapOf("group" to fresh.group, "week" to fresh.monday, "date" to row.date,
            "subgroup" to row.subgroup?.toString().orEmpty(), "kind" to kind,
            "oldDate" to before?.date.orEmpty(), "newDate" to after?.date.orEmpty(),
            "oldSlot" to before?.number?.toString().orEmpty(), "newSlot" to after?.number?.toString().orEmpty(),
            "before" to before?.place().orEmpty(), "after" to after?.place().orEmpty(),
            "raw" to row.raw, "subject" to row.subject)
        changes += Note("changes","${fresh.group}/${fresh.monday}/$at/${changes.size}", "$kind · ${row.subject}",fields,at)
    }
    fun Week.index() = lessons.distinct().groupBy { it.subject.lowercase().trim() to it.subgroup }
    val a = old.index()
    val b = fresh.index()
    for (key in a.keys + b.keys) {
        val removed = a[key].orEmpty().toMutableList()
        val added = b[key].orEmpty().toMutableList()
        removed.removeAll { prev -> added.remove(prev) }
        removed.toList().forEach { prev ->
            val next = added.singleOrNull { it.date == prev.date && it.number == prev.number } ?: return@forEach
            if (prev.room != next.room || prev.building != next.building) event("Аудитория",prev,next)
            if (prev.teacher != next.teacher) event("Преподаватель",prev,next)
            removed.remove(prev)
            added.remove(next)
        }
        if (removed.size == 1 && added.size == 1 && removed.first().teacher == added.first().teacher) {
            event("Перенос",removed.first(),added.first())
        } else {
            removed.forEach { event("Отмена",it,null) }
            added.forEach { event("Добавление",null,it) }
        }
    }
    return changes
}

fun Note.forStudent(group: String, subgroup: Int) = this["group"].let { it.isEmpty() || it == group } &&
    (subgroup == 0 || this["subgroup"].isEmpty() || this["subgroup"] == subgroup.toString())
