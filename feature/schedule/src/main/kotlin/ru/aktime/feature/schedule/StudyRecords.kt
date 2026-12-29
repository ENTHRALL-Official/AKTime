package ru.aktime.feature.schedule

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import ru.aktime.core.model.*
import ru.aktime.core.designsystem.*
import ru.aktime.core.designsystem.R as Art
import androidx.compose.ui.Alignment
import java.time.*
import java.util.Locale
import java.util.UUID

internal val LocalStudyNotes = compositionLocalOf<List<Note>> { emptyList() }
internal const val gradesModule = "grades"
private const val semesterModule = "gradeSemesters"
private val gradeChoices = listOf("1", "2", "3", "4", "5", "Зачёт", "Незачёт")

internal fun List<Note>.gradesOn(date: LocalDate) = filter { it.module == gradesModule && it["received"] == date.toString() }

private fun parseDate(text: String) = runCatching { LocalDate.parse(text) }.getOrNull()
internal fun averageGrade(notes: List<Note>): String {
    val values = notes.mapNotNull { it["grade"].toIntOrNull()?.takeIf { n -> n in 1..5 } }
    return if (values.isEmpty()) "—" else String.format(Locale.forLanguageTag("ru"), "%.2f", values.average())
}

internal fun List<Note>.activeAttendance(group: String, subgroup: Int): List<Note> = filter {
    val assigned = it["subgroup"].toIntOrNull()
    it.module == attendanceModule && it["group"] == group && it["status"].isEmpty() &&
        (subgroup == 0 || assigned == null || assigned == subgroup)
}

internal fun List<Note>.forSlot(group: String, subgroup: Int, slot: Slot) =
    activeAttendance(group, subgroup).firstOrNull { it["date"] == slot.date.toString() &&
        it["number"].toIntOrNull() == slot.number && slot.courses.any { c -> c.title.equals(it.title, true) } }

@Composable
internal fun AttendanceSummary(now: LocalDateTime, onReview: () -> Unit) {
    val p = LocalProfile.current
    val notes = LocalStudyNotes.current
    val marks = notes.activeAttendance(p.group, p.subgroup)
    val current = YearMonth.from(now)
    Panel(Modifier.fillMaxWidth().padding(bottom = 6.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("Пропуски", style = MaterialTheme.typography.titleSmall)
            listOf(current to "Текущий месяц", current.minusMonths(1) to "Прошлый месяц").forEach { (month, label) ->
                val pairs = marks.mapNotNull { it.attendancePair() }.filter { YearMonth.from(it.date) == month }
                    .distinctBy { it.date to it.number }
                val finished = pairs.count { it.finished(now, it.date.toString() in p.shortDays) }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(label, style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        StudyBadge("Пропущено $finished", attention = finished > 0)
                        StudyBadge("Запланировано " + (pairs.size - finished))
                    }
                }
            }
            if (notes.any { it.module == attendanceModule && it["group"] == p.group }) {
                TextButton(onReview) { Text("Список пропусков") }
            }
        }
    }
}

@Composable
internal fun AttendanceList(notes: List<Note>, close: () -> Unit) {
    val p = LocalProfile.current
    val workbook = koinInject<Workbook>()
    val repo = koinInject<ScheduleRepository>()
    val scope = rememberCoroutineScope()
    var resolving by remember { mutableStateOf<Note?>(null) }
    val marked = notes.filter { it.module == attendanceModule && it["group"] == p.group }
        .sortedByDescending { it["date"] }
    ScheduleSheet(onDismissRequest = close, title = "Пропуски", icon = Art.drawable.ic_calendar_month, content = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (marked.isEmpty()) StudyInfo("Отметок пока нет")
            marked.forEach { note ->
                Panel(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(note.title, style = MaterialTheme.typography.titleMedium)
                        Text((parseDate(note["date"])?.studyDate() ?: note["date"]) + " · Пара " + note["number"],
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        when (note["status"]) {
                            "pending" -> TextButton({ resolving = note }) { Text("Уточнить перенос или замену") }
                            "cancelled" -> StudyBadge("Пара отменена")
                        }
                        TextButton({ scope.launch { workbook.remove(attendanceModule, note.id) } }) { Text("Снять отметку") }
                    }
                }
            }
        }
    })
    resolving?.let { note ->
        val original = note.attendancePair() ?: return@let
        val weeks by remember(original) { repo.weeks(p.group, original.date.minusWeeks(1), original.date.plusWeeks(1)) }
            .collectAsStateWithLifecycle(emptyList())
        val suggested = note.fields.filterKeys { it.startsWith("candidate/") }.values
            .mapNotNull(LessonRef::parse).toSet()
        val choices = weeks.flatMap { it.lessons }.filter { row ->
            val ref = LessonRef(LocalDate.parse(row.date), row.number, row.subject)
            ref in suggested && (original.subgroup == null || row.subgroup == null || row.subgroup == original.subgroup)
        }.distinctBy { AttendancePair.from(p.group, it) }.sortedWith(compareBy({ it.date }, { it.number }))
        GlassAlertDialog(onDismissRequest = { resolving = null }, title = { Text("К какой паре перенести отметку?") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (choices.isEmpty()) Text("Подходящая пара больше не видна в расписании. Можно снять отметку.")
                choices.forEach { row ->
                    TextButton({
                        val target = AttendancePair.from(p.group, row)
                        val end = BellScheduleResolver.resolve(target.date.dayOfWeek, target.number,
                            row.date in p.shortDays)?.end?.toString().orEmpty()
                        scope.launch {
                            val exists = marked.any { it.id != note.id && it["status"].isEmpty() && it.attendancePair() == target }
                            if (exists) workbook.remove(attendanceModule, note.id) else workbook.put(target.note(note.id, end))
                            resolving = null
                        }
                    }) { Text(row.date + " · Пара " + row.number + " · " + row.subject +
                        (row.subgroup?.let { " · Подгруппа $it" } ?: "")) }
                }
            }
        }, confirmButton = { TextButton({ resolving = null }) { Text("Позже") } }, dismissButton = {
            TextButton({ scope.launch { workbook.remove(attendanceModule, note.id); resolving = null } }) { Text("Снять отметку") }
        })
    }
}

@Composable
internal fun GradeJournal(notes: List<Note>, date: LocalDate, initialPeriod: String, close: () -> Unit) {
    var period by rememberSaveable { mutableStateOf(initialPeriod) }
    var iso by rememberSaveable { mutableStateOf(date.toString()) }
    var editing by remember { mutableStateOf<Note?>(null) }
    var semesterSettings by remember { mutableStateOf(false) }
    val journalScroll = rememberScrollState()
    val day = LocalDate.parse(iso)
    val year = if (day.monthValue >= 9) day.year else day.year - 1
    val start = LocalDate.of(year, 9, 1)
    val end = start.plusYears(1).minusDays(1)
    val boundary = notes.firstOrNull { it.module == semesterModule && it.id == year.toString() }
        ?.get("boundary")?.let(::parseDate) ?: LocalDate.of(year, 12, 31)
    val min = when (period) {
        "День" -> day
        "Месяц" -> day.withDayOfMonth(1)
        else -> if (day <= boundary) start else boundary.plusDays(1)
    }
    val max = when (period) {
        "День" -> day
        "Месяц" -> YearMonth.from(day).atEndOfMonth()
        else -> if (day <= boundary) boundary else end
    }
    val items = notes.filter { it.module == gradesModule && parseDate(it["received"])?.let { d -> d in min..max } == true }
    if (editing == null && !semesterSettings) ScheduleSheet(
        onDismissRequest = close, title = "Журнал оценок", icon = Art.drawable.ic_task_alt,
        content = {
            Column(Modifier.verticalScroll(journalScroll), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val periods = listOf("День", "Месяц", "Семестр")
                Segments(periods, periods.indexOf(period)) { period = periods[it] }
                StudyPeriodBar(min, max, { iso = min.minusDays(1).toString() }, { iso = max.plusDays(1).toString() })
                if (period == "Семестр") TextButton({ semesterSettings = true }) { Text("Граница семестров") }
                if (items.isEmpty()) StudyInfo("За этот период оценок нет", icon = Art.drawable.ic_task_alt)
                items.groupBy { it.title.searchKey() }.values.sortedBy { it.first().title }.forEach { subject ->
                    Panel(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(subject.first().title, style = MaterialTheme.typography.titleMedium)
                                StudyBadge("Среднее " + averageGrade(subject), strong = true)
                            }
                            subject.sortedByDescending { it["received"] }.forEach { grade ->
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                GradeRow(grade) { editing = grade }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { Button({ editing = newGrade(day) }) {
            Glyph(Art.drawable.ic_add)
            Spacer(Modifier.width(6.dp))
            Text("Добавить оценку")
        } }
    )
    editing?.let { GradeEditor(it) { editing = null } }
    if (semesterSettings) SemesterEditor(start, end, boundary) { semesterSettings = false }
}

internal fun newGrade(date: LocalDate, subject: String = "") =
    Note(gradesModule, UUID.randomUUID().toString(), subject, mapOf("received" to date.toString()))

@Composable
internal fun GradeEditor(note: Note, close: () -> Unit) {
    val book = koinInject<Workbook>()
    val scope = rememberCoroutineScope()
    var subject by rememberSaveable(note.id) { mutableStateOf(note.title) }
    var grade by rememberSaveable(note.id) { mutableStateOf(note["grade"]) }
    var received by rememberSaveable(note.id) { mutableStateOf(note["received"]) }
    var worked by rememberSaveable(note.id) { mutableStateOf(note["worked"]) }
    var kind by rememberSaveable(note.id) { mutableStateOf(note["kind"]) }
    var required by rememberSaveable(note.id) { mutableStateOf(note["required"]) }
    var comment by rememberSaveable(note.id) { mutableStateOf(note["comment"]) }
    var removing by rememberSaveable(note.id) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val valid = subject.isNotBlank() && grade in gradeChoices && parseDate(received) != null &&
        (worked.isBlank() || parseDate(worked) != null)
    ScheduleSheet(onDismissRequest = { if (!saving) close() },
        title = if (note["grade"].isEmpty()) "Новая оценка" else "Изменить оценку",
        icon = Art.drawable.ic_edit, content = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            StudyTextField(subject, { subject = it }, "Предмет")
            Text("Оценка", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                gradeChoices.forEach { choice -> FilterChip(grade == choice, { grade = choice }, { Text(choice) }) }
            }
            StudyDate("Дата получения", received) { received = it }
            StudyDate("Дата работы", worked, true) { worked = it }
            StudyChoice("Вид работы", kind, listOf("", "Практическая", "Самостоятельная", "Контрольная", "Другая")) { kind = it }
            StudyChoice("Для зачёта", required, listOf("", "Обязательная", "Дополнительная")) { required = it }
            StudyTextField(comment, { comment = it }, "Комментарий", singleLine = false)
            if (note["grade"].isNotEmpty()) TextButton({ removing = true }) { Text("Удалить оценку") }
        }
    }, confirmButton = {
        Button(enabled = valid && !saving, onClick = {
            saving = true
            scope.launch {
                try {
                    book.put(note.copy(title = subject.trim(), fields = mapOf("grade" to grade, "received" to received,
                        "worked" to worked, "kind" to kind, "required" to required, "comment" to comment),
                        updated = System.currentTimeMillis()))
                    close()
                } finally { saving = false }
            }
        }) { Text("Сохранить") }
    }, dismissButton = { TextButton(close, enabled = !saving) { Text("Отмена") } })
    if (removing) GlassAlertDialog(onDismissRequest = { removing = false }, title = { Text("Удалить оценку?") },
        text = { Text(note.title + " · " + note["grade"]) },
        confirmButton = { TextButton({ scope.launch { book.remove(gradesModule, note.id); close() } }) { Text("Удалить") } },
        dismissButton = { TextButton({ removing = false }) { Text("Отмена") } })
}

@Composable
internal fun GradeRow(note: Note, edit: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = edit).heightIn(min = 48.dp)
        .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        StudyBadge(note["grade"], attention = note["grade"] == "Незачёт", strong = true)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val received = parseDate(note["received"])?.studyDate() ?: note["received"]
            val work = parseDate(note["worked"])?.studyDate()
            Text("Получено $received", style = MaterialTheme.typography.bodyMedium)
            val detail = listOfNotNull(work?.let { "Работа $it" }, note["kind"].ifBlank { null },
                note["required"].ifBlank { null }, note["comment"].ifBlank { null }).joinToString(" · ")
            if (detail.isNotBlank()) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Glyph(Art.drawable.ic_chevron_right, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StudyChoice(label: String, value: String, choices: List<String>, select: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ open = true }) { Text(label + " · " + value.ifBlank { "Не указано" }) }
        GlassDropdownMenu(open, { open = false }) {
            choices.forEach { item -> DropdownMenuItem({ Text(item.ifBlank { "Не указано" }) }, {
                select(item)
                open = false
            }) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudyDate(label: String, value: String, optional: Boolean = false, select: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton({ open = true }) {
            Glyph(Art.drawable.ic_calendar_today)
            Spacer(Modifier.width(6.dp))
            Text(label + " · " + (parseDate(value)?.studyDate() ?: "Указать"))
        }
        if (optional && value.isNotEmpty()) TextButton({ select("") }) { Text("Сбросить") }
    }
    if (open) {
        val initial = parseDate(value)?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
        val picker = rememberDatePickerState(initialSelectedDateMillis = initial)
        ScheduleSheet(onDismissRequest = { open = false }, title = label, icon = Art.drawable.ic_calendar_today,
            content = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    DatePicker(picker, title = null, headline = null,
                        colors = DatePickerDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent))
                }
            }, confirmButton = {
            TextButton(enabled = picker.selectedDateMillis != null, onClick = {
                picker.selectedDateMillis?.let { select(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()) }
                open = false
            }) { Text("Готово") }
        }, dismissButton = { TextButton({ open = false }) { Text("Отмена") } })
    }
}

@Composable
private fun SemesterEditor(start: LocalDate, end: LocalDate, boundary: LocalDate, close: () -> Unit) {
    val book = koinInject<Workbook>()
    val scope = rememberCoroutineScope()
    var date by rememberSaveable { mutableStateOf(boundary.toString()) }
    val valid = parseDate(date)?.let { it >= start && it < end } == true
    ScheduleSheet(onDismissRequest = close, title = "Учебный год " + start.year + "–" + end.year,
        icon = Art.drawable.ic_calendar_month, content = {
            Column {
                Text("Второй семестр начнётся на следующий день.")
                StudyDate("Конец первого семестра", date) { date = it }
                if (!valid) Text("Выберите дату между $start и " + end.minusDays(1))
                TextButton({ date = LocalDate.of(start.year, 12, 31).toString() }) { Text("Стандартная дата") }
            }
        }, confirmButton = {
            Button(enabled = valid, onClick = {
                scope.launch {
                    book.put(Note(semesterModule, start.year.toString(), start.year.toString(), mapOf("boundary" to date)))
                    close()
                }
            }) { Text("Сохранить") }
        }, dismissButton = { TextButton(close) { Text("Отмена") } })
}
