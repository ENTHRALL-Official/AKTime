package ru.aktime.feature.schedule

import androidx.compose.foundation.layout.*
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
import ru.aktime.core.designsystem.LocalProfile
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
    AlertDialog(onDismissRequest = close, title = { Text("Расписание преподавателей") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("$monday — " + monday.plusDays(6))
            Row {
                TextButton({ weekIso = monday.minusWeeks(1).toString() }) { Text("Назад") }
                TextButton({ weekIso = monday.plusWeeks(1).toString() }) { Text("Вперёд") }
            }
            val done = catalog.count { checked[it.id] == true }
            val failures = catalog.count { checked[it.id] == false }
            Text("Данные по группам · $done из " + catalog.size + if (failures > 0) " · Ошибок $failures" else "")
            if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            OutlinedTextField(query, { query = it; selected = "" }, label = { Text("Фамилия или инициалы") }, singleLine = true)
            if (selected.isNotBlank()) Text("При совпадении фамилии и инициалов возможны занятия разных преподавателей.",
                style = MaterialTheme.typography.labelMedium)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 255.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (selected.isBlank()) {
                    items(names) { name -> TextButton({ selected = teacherKey(name); query = name }) { Text(name) } }
                    if (names.isEmpty()) item { Text(if (done < catalog.size || catalog.isEmpty())
                        "Загрузите расписания групп, чтобы продолжить поиск." else "Преподаватели не найдены.") }
                } else {
                    items(matches) { (group, lesson) ->
                        val date = LocalDate.parse(lesson.date)
                        val bell = BellScheduleResolver.resolve(date.dayOfWeek, lesson.number, lesson.date in p.shortDays)
                        val time = bell?.label ?: "Пара " + lesson.number
                        Text(lesson.date + " · " + time + " · " + lesson.subject)
                        Text(listOf(namesById[group] ?: group, lesson.subgroup?.let { "Подгруппа $it" }.orEmpty(),
                            lesson.room.takeIf(String::isNotBlank)?.let { "Ауд. $it" }.orEmpty(), lesson.building)
                            .filter(String::isNotBlank).joinToString(" · "), style = MaterialTheme.typography.labelMedium)
                    }
                    if (matches.isEmpty()) item { Text(if (done < catalog.size || catalog.isEmpty())
                        "Пока нет данных о занятиях." else "На этой неделе занятий нет.") }
                }
            }
        }
    }, confirmButton = {
        TextButton({
            if (loading) loading = false else {
                requestCatalog = catalog.isEmpty()
                retry++
                loading = true
            }
        }) { Text(if (loading) "Отменить загрузку" else "Загрузить группы") }
    }, dismissButton = { TextButton(close) { Text("Закрыть") } })
}
