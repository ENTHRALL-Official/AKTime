package ru.aktime.feature.support

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.aktime.core.designsystem.*
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.guide.GuideAnswer
import ru.aktime.core.model.Note
import ru.aktime.core.model.displayDate
import ru.aktime.core.navigation.GuideKey
import ru.aktime.core.study.*
import java.time.LocalDate

val states = listOf("Собираю документы", "Готово", "Подано", "Уточнить", "Есть ответ")
fun year(day: LocalDate) = if (day.monthValue < 9) day.year - 1 else day.year

private val titles = mapOf(
    "support-academic" to "Академическая стипендия",
    "support-first" to "Стипендия на первом курсе",
    "support-social" to "Социальная стипендия",
    "support-both" to "Совмещение двух стипендий",
    "support-aid" to "Материальная помощь",
)
private fun GuideAnswer.stepKeys() = steps.mapIndexed { index, step ->
    "step/" + (actionIds.getOrNull(index) ?: step)
}
private fun GuideAnswer.tracked(note: Note) =
    note["date"].isNotBlank() || note["history"].isNotBlank() || stepKeys().any { note[it] == "1" }

object Feature : StudyModule("support", "Стипендии и поддержка", Art.drawable.ic_check_circle,
    "Документы, сроки и статус заявки", "Студенческая жизнь", "support") {

    @Composable override fun Workspace.Page() {
        val cards = answers.filter { it.topicId == "support" && !it.archived }
        var savedOnly by rememberSaveable { mutableStateOf(false) }
        var expanded by rememberSaveable(key.ref) { mutableStateOf(key.ref) }
        val saved = mine.associateBy { it.id }
        val tracked = cards.count { a -> saved[a.id]?.let(a::tracked) == true }
        DayHero(Art.drawable.ic_check_circle, "Стипендии и поддержка", "Документы и заявки",
            "Условия АКТ, список шагов и ваши сроки подачи.") {
            if (tracked > 0) DayBadge("Заявок в списке · $tracked")
        }
        if (cards.isEmpty()) {
            BoxCard("Меры поддержки пока недоступны") {
                Go("Открыть справочник") { nav.push(GuideKey("support")) }
            }
        } else {
            Segments(listOf("Все меры", "Мой список"), if (savedOnly) 1 else 0, Modifier.fillMaxWidth()) {
                savedOnly = it == 1
            }
            val visible = cards.filter { a ->
                !savedOnly || saved[a.id]?.let { it["star"] == "1" || a.tracked(it) } == true
            }.sortedWith(compareByDescending<GuideAnswer> { it.id == key.ref }
                .thenByDescending { saved[it.id]?.get("star") == "1" }
                .thenBy { saved[it.id]?.get("date")?.isoDay() ?: LocalDate.MAX })
            if (visible.isEmpty()) BoxCard("Мой список пока пуст", "Добавьте меру в избранное или отметьте шаг подготовки.")
            visible.forEach { a ->
                key(a.id) {
                    SupportCard(a, saved[a.id], expanded == a.id) {
                        expanded = if (expanded == a.id) "" else a.id
                    }
                }
            }
        }
    }

    @Composable private fun Workspace.SupportCard(a: GuideAnswer, record: Note?, open: Boolean, toggle: () -> Unit) {
        val n = record ?: Note(module.id, a.id, a.title, mapOf(
            "version" to a.version, "year" to year(today).toString(), "state" to states.first()))
        val keys = a.stepKeys()
        val done = keys.count { n[it] == "1" }
        val needsReview = a.needsReview(today)
        val changed = n["version"] != a.version || n["year"] != year(today).toString()
        val deadline = n["date"].isoDay()
        BoxCard(titles[a.id] ?: a.title) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (record != null && a.tracked(n)) DayBadge(n["state"].ifBlank { states.first() })
                if (keys.isNotEmpty()) DayBadge("Шаги · $done из ${keys.size}")
                if (deadline != null) DayBadge("Срок · ${n["date"].displayDate(today)}")
            }
            if (needsReview || changed) Text("Уточните актуальные условия и перечень документов.",
                color = MaterialTheme.colorScheme.error)
            if (!open) {
                keys.indices.firstOrNull { n[keys[it]] != "1" }?.let { index ->
                    Text("Следующий шаг", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(a.steps[index], style = MaterialTheme.typography.bodyMedium)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Do(if (open) "Свернуть" else "Документы и шаги", action = toggle)
                Go(if (n["star"] == "1") "Убрать из избранного" else "В избранное") {
                    edit(n, "star" to if (n["star"] == "1") "0" else "1")
                }
            }
            if (open) {
                Text(a.answer, style = MaterialTheme.typography.bodyMedium)
                Go(if (a.form) "Открыть бланк и источник" else "Открыть официальный источник") { guide(a.id) }
                Text(listOf(a.sourceTitle, a.section).filter(String::isNotBlank).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (a.contact.isNotBlank() || a.phone.isNotBlank()) {
                    if (a.contact.isNotBlank()) Text(a.contact, style = MaterialTheme.typography.bodyMedium)
                    Go("Открыть контакт") {
                        if (enabled("contacts")) link("contacts", a.id) else guide("forms-social")
                    }
                }
                HorizontalDivider()
                if (keys.isNotEmpty()) {
                    Text("Чек-лист подготовки", style = MaterialTheme.typography.titleSmall)
                    LinearProgressIndicator(progress = { done.toFloat() / keys.size }, modifier = Modifier.fillMaxWidth())
                    a.steps.forEachIndexed { index, step ->
                        Tick(step, n[keys[index]] == "1") { edit(n, keys[index] to if (it) "1" else "0") }
                    }
                }
                Application(n)
                if (record != null && changed && !needsReview) Go("Условия проверены") {
                    edit(n, "version" to a.version, "year" to year(today).toString())
                }
                if (record != null) Delete(n)
            }
        }
    }

    @Composable private fun Workspace.Application(n: Note) {
        val initialState = n["state"].ifBlank { states.first() }
        val initialDate = n["date"].isoDay()
        val f = draft("state" to initialState, "date" to (initialDate ?: today).toString(),
            "hasDate" to (initialDate != null).toString())
        val date = f["date"].takeIf { f["hasDate"] == "true" }.orEmpty()
        Fold("Статус и срок подачи") {
            f.Pick("state", "Статус", states)
            Tick("Указать срок", f["hasDate"] == "true") { f["hasDate"] = it.toString() }
            if (f["hasDate"] == "true") f.Date(label = "Срок подачи")
            Do("Сохранить заявку", n["history"].isBlank() || initialState != f["state"] || date != n["date"]) {
                val state = f["state"]
                val event = "$today · " + state + date.takeIf(String::isNotBlank)
                    ?.let { " · срок " + it.displayDate(today) }.orEmpty()
                perform {
                    book.updateNote(n) { current ->
                        val previous = current["history"].trim()
                        val history = if (previous.lineSequence().lastOrNull() == event) previous
                            else listOf(previous, event).filter(String::isNotBlank).joinToString("\n")
                        current.change("state" to state, "date" to date, "history" to history)
                    }
                }
            }
            Text("Запись хранится в AKTime. Заявление подаётся в колледж.",
                style = MaterialTheme.typography.bodySmall)
            if (n["history"].isNotBlank()) Fold("История статусов") {
                n["history"].lineSequence().filter(String::isNotBlank).toList().asReversed().forEach { Text(it) }
            }
        }
    }
}
