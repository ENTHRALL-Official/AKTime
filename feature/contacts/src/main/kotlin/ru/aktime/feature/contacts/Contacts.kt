package ru.aktime.feature.contacts

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import ru.aktime.core.designsystem.*
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.guide.GuideAnswer
import ru.aktime.core.guide.GuideSearch
import ru.aktime.core.model.Note
import ru.aktime.core.model.displayDate
import ru.aktime.core.navigation.GuideKey
import ru.aktime.core.preferences.NumberOption
import ru.aktime.core.study.*

val visit = NumberOption("contacts.visit", "Минимальное окно, мин", 30, listOf(15, 30, 45, 60))
private val shortcuts = linkedMapOf(
    "Справка" to "forms-study",
    "Общежитие" to "dorm-docs",
    "Пропуск" to "digital-pass",
    "Практика" to "practice-contact",
    "Поддержка" to "forms-social",
    "Работа" to "work-contact",
)
private fun Note.inMyContacts() = this["star"] == "1" || this["time"].isNotBlank() ||
    this["history"].isNotBlank() || fields.any { (key, value) -> key.startsWith("step/") && value == "1" }

object Feature : StudyModule("contacts", "Куда обратиться", Art.drawable.ic_info,
    "Подразделения, телефоны и визиты", "Студенческая жизнь", "forms", listOf(visit)) {

    @Composable override fun Workspace.Page() {
        var query by rememberSaveable { mutableStateOf("") }
        var savedOnly by rememberSaveable { mutableStateOf(false) }
        var selected by rememberSaveable(key.ref) { mutableStateOf(key.ref) }
        val all = remember(answers) { answers.filter { it.official && !it.archived } }
        val search = remember(all) { GuideSearch(all) }
        val saved = mine.associateBy { it.id }
        val results = remember(all, search, query, selected, savedOnly, saved) {
            val found = when {
                query.isNotBlank() -> search.find(query)
                selected.isNotBlank() && !savedOnly -> all.filter { it.id == selected }
                savedOnly -> all
                else -> shortcuts.values.mapNotNull { id -> all.find { it.id == id } } +
                    all.filter { it.id !in shortcuts.values && it.id in saved }
            }
            found.filter { !savedOnly || saved[it.id]?.inMyContacts() == true }
        }

        DayHero(Art.drawable.ic_info, "Куда обратиться", "Контакты колледжа",
            "Телефоны, документы и время для визита.")
        OutlinedTextField(query, { query = it; selected = "" }, Modifier.fillMaxWidth(),
            label = { Text("Поиск контакта") },
            placeholder = { Text("Справка, общежитие, пропуск") }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            trailingIcon = if (query.isNotEmpty()) {
                { IconButton(onClick = { query = "" }) { Glyph(Art.drawable.ic_close, label = "Очистить поиск") } }
            } else null)
        Segments(listOf("Справочник", "Мои контакты"), if (savedOnly) 1 else 0, Modifier.fillMaxWidth()) {
            savedOnly = it == 1
        }
        if (query.isBlank() && !savedOnly) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (selected.isNotBlank()) FilterChip(false, { selected = "" }, { Text("Все темы") })
                shortcuts.forEach { (label, id) ->
                    if (all.any { it.id == id }) FilterChip(selected == id, {
                        selected = if (selected == id) "" else id
                    }, { Text(label) })
                }
            }
        }
        if (results.isEmpty()) {
            val message = when {
                query.isNotBlank() -> "По этому запросу ничего не найдено."
                savedOnly -> "Добавьте контакт в избранное или сохраните подготовку к визиту."
                else -> "Контакты пока недоступны."
            }
            BoxCard(message) {
                Go("Открыть справочник") { nav.push(GuideKey("forms")) }
            }
        }
        results.forEach { a -> key(a.id) { ContactCard(a, saved[a.id]) } }
    }

    @Composable private fun Workspace.ContactCard(a: GuideAnswer, saved: Note?) {
        val n = saved ?: Note(module.id, a.id, a.title)
        val context = LocalContext.current
        BoxCard(a.title) {
            if (a.contact.isNotBlank()) Text(a.contact, style = MaterialTheme.typography.titleSmall)
            if (a.address.isNotBlank()) Text(a.address, style = MaterialTheme.typography.bodyMedium)
            if (a.phone.isNotBlank()) DayBadge(a.phone)
            if (a.needsReview(today)) Text("Уточните актуальность контакта в источнике.",
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            if (n["time"].isNotBlank()) DayBadge("Визит · ${n["date"].displayDate(today)} в ${n["time"]}")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (a.phone.isNotBlank()) Do("Позвонить") {
                    val uri = Uri.fromParts("tel", a.phone.substringBefore(" доб.").trim(), null)
                    runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, uri)) }
                        .onFailure { feedback("Набор номера недоступен на устройстве.") }
                }
                Go(if (a.form) "Документы и бланк" else "Документы и порядок") { guide(a.id) }
                Go(if (n["star"] == "1") "Убрать из избранного" else "В избранное") {
                    edit(n, "star" to if (n["star"] == "1") "0" else "1")
                }
            }
            Text(a.answer, style = MaterialTheme.typography.bodyMedium)
            if (a.contact.isNotBlank() || a.address.isNotBlank() || a.phone.isNotBlank() || saved != null) {
                Fold("Подготовить визит") { Visit(a, n) }
            }
        }
    }

    @Composable private fun Workspace.Visit(a: GuideAnswer, n: Note) {
        val savedDay = n["date"].isoDay()?.takeUnless { it < today }
        val plan = draft("date" to (savedDay ?: today).toString())
        Text("Окна подбираются по вашему расписанию с 09:00 до 17:00. Часы приёма уточните у подразделения.",
            style = MaterialTheme.typography.bodySmall)
        plan.Date(label = "Дата визита")
        val day = plan.day()
        val start = maxOf(day.atTime(9, 0), now.withSecond(0).withNano(0).plusMinutes(1))
        val end = day.atTime(17, 0)
        val lessons = slots(day)
        when {
            day < today -> Text("Выберите сегодняшнюю или будущую дату.")
            start >= end -> Text("Выберите другую дату. Окна на сегодня закончились.")
            lessons == null && profile.group.isBlank() -> Text("Выберите группу в расписании, чтобы найти окна.")
            lessons == null -> Go("Загрузить расписание") {
                perform {
                    if (!repo.refresh(profile.group, listOf(day))) feedback("Расписание пока недоступно.")
                }
            }
            lessons.any { it.bell == null } -> Text("В расписании не указано время некоторых занятий.")
            else -> {
                val windows = Window(start, end).gaps(busy(day), profile[visit])
                if (windows.isEmpty()) Text("Свободных окон нет.")
                windows.forEach { window ->
                    Go("${window.start.toLocalTime()} – ${window.end.toLocalTime()}") {
                        edit(n, "date" to day.toString(), "time" to window.start.toLocalTime().toString())
                    }
                }
            }
        }
        if (n["time"].isNotBlank()) Go("Убрать время визита") {
            edit(n, "date" to "", "time" to "")
        }
        if (a.steps.isNotEmpty()) {
            HorizontalDivider()
            Text("Что подготовить", style = MaterialTheme.typography.titleSmall)
            a.steps.forEachIndexed { index, step ->
                val id = "step/" + (a.actionIds.getOrNull(index) ?: step)
                Tick(step, n[id] == "1") { edit(n, id to if (it) "1" else "0") }
            }
        }
        plan.Input("log", "Результат обращения")
        Do("Сохранить запись", plan["log"].isNotBlank()) {
            val message = plan["log"]
            val event = "$today · " + message.trim()
            perform {
                book.updateNote(n) { current ->
                    current.change("history" to listOf(current["history"].trim(), event)
                        .filter(String::isNotBlank).joinToString("\n"))
                }
                if (plan["log"] == message) plan["log"] = ""
            }
        }
        if (n["history"].isNotBlank()) Fold("История обращений") {
            n["history"].lineSequence().filter(String::isNotBlank).toList().asReversed().forEach { Text(it) }
        }
    }
}
