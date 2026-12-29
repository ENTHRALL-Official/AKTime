package ru.aktime.feature.schedule

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.koin.compose.koinInject
import ru.aktime.core.model.*
import ru.aktime.core.designsystem.*
import ru.aktime.core.designsystem.R as Art
import java.time.LocalDate
import java.util.Locale

internal fun teacherKey(name: String) = name.lowercase(Locale.ROOT).filter { !it.isWhitespace() && it != '.' }

@Composable
internal fun TeacherSchedule(initial: LocalDate, close: () -> Unit) {
    val repo = koinInject<ScheduleRepository>()
    val groups by repo.groups.collectAsState(emptyList())
    val p = LocalProfile.current
    var weekIso by rememberSaveable { mutableStateOf(initial.monday().toString()) }
    val monday = LocalDate.parse(weekIso)
    var query by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var requestCatalog by remember { mutableStateOf(false) }
    val rows = remember(monday) { mutableStateMapOf<String, Week>() }
    val checked = remember(monday) { mutableStateMapOf<String, Boolean>() }
    val catalog = groups.filterNot { it.program }.distinctBy { it.id }
    LaunchedEffect(monday, catalog, loading, retry) {
        if (requestCatalog) {
            try { repo.refreshCatalog() } finally { requestCatalog = false }
        }
        val download = loading
        coroutineScope {
            catalog.map { group ->
                async {
                    try {
                        val week = repo.teacherWeek(group.id, monday, download)
                        if (week != null) rows[group.id] = week
                        if (download || week != null) checked[group.id] = week != null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        if (download) checked[group.id] = false
                    }
                }
            }.awaitAll()
        }
        if (download) loading = false
    }
    val namesById = catalog.associate { it.id to it.name }
    val lessons = rows.values.flatMap { week -> week.lessons.distinct().map { week.group to it } }
    val names = lessons.map { it.second.teacher.trim() }.filter(String::isNotBlank)
        .distinctBy(::teacherKey).filter { teacherKey(it).contains(teacherKey(query)) }.sorted()
    val matches = lessons.filter { teacherKey(it.second.teacher) == selected }
        .sortedWith(compareBy({ it.second.date }, { if (it.second.number == 0) 1.5 else it.second.number.toDouble() },
            { namesById[it.first].orEmpty() }, { it.second.subgroup ?: 0 }))
    val done = catalog.count { checked[it.id] == true }
    val failures = catalog.count { checked[it.id] == false }
    ScheduleSheet(onDismissRequest = close, title = "Расписание преподавателей", icon = Art.drawable.ic_school, content = {
        LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            item {
                StudyPeriodBar(monday, monday.plusDays(6), { weekIso = monday.minusWeeks(1).toString() },
                    { weekIso = monday.plusWeeks(1).toString() })
            }
            item {
                Panel(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("Расписания групп", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            StudyBadge("$done из " + catalog.size, strong = done > 0)
                        }
                        if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        if (failures > 0) Text("Не удалось загрузить: $failures",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            item {
                OutlinedTextField(query, { query = it; selected = "" }, Modifier.fillMaxWidth(),
                    label = { Text("Фамилия или инициалы") }, leadingIcon = { Glyph(Art.drawable.ic_search) },
                    trailingIcon = if (query.isNotEmpty()) ({ Action(Art.drawable.ic_close, "Очистить поиск") {
                        selected = ""
                        query = ""
                    } }) else null, singleLine = true)
            }
            if (selected.isBlank()) {
                items(names) { name ->
                    Panel(Modifier.fillMaxWidth().clickable(role = Role.Button) { selected = teacherKey(name); query = name },
                        color = MaterialTheme.colorScheme.surfaceContainer) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            Glyph(Art.drawable.ic_chevron_right)
                        }
                    }
                }
                if (names.isEmpty()) item {
                    if (done < catalog.size || catalog.isEmpty()) StudyInfo("Расписание загружено частично",
                        "Загрузите группы, чтобы найти больше занятий.")
                    else StudyInfo("Преподаватели не найдены")
                }
            } else {
                item {
                    Text("При совпадении фамилии и инициалов проверьте предмет и группу.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                matches.groupBy { it.second.date }.forEach { (day, lessons) ->
                    item { Text(LocalDate.parse(day).studyDate(), style = MaterialTheme.typography.titleSmall) }
                    items(lessons) { (group, lesson) ->
                        TeacherLessonCard(lesson, namesById[group] ?: group, lesson.date in p.shortDays)
                    }
                }
                if (matches.isEmpty()) item {
                    StudyInfo(if (done < catalog.size || catalog.isEmpty()) "Пока нет данных о занятиях"
                        else "На этой неделе занятий нет")
                }
            }
        }
    }, confirmButton = {
        val load = {
            if (loading) loading = false else {
                requestCatalog = catalog.isEmpty()
                retry++
                loading = true
            }
        }
        if (loading) OutlinedButton(load) { Text("Отменить загрузку") }
        else Button(load) { Text("Загрузить группы") }
    })
}

@Composable
internal fun TeacherLessonCard(lesson: Lesson, group: String, shortened: Boolean) {
    val date = LocalDate.parse(lesson.date)
    val bell = BellScheduleResolver.resolve(date.dayOfWeek, lesson.number, shortened)
    val time = bell?.label ?: "Пара " + lesson.number
    Panel(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StudyBadge(time, strong = true)
                StudyBadge(group)
                if (lesson.room.isNotBlank()) StudyBadge("Ауд. " + lesson.room)
            }
            Text(lesson.subject, style = MaterialTheme.typography.titleMedium)
            val details = listOfNotNull(lesson.subgroup?.let { "Подгруппа $it" }, lesson.building.ifBlank { null })
            if (details.isNotEmpty()) Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
