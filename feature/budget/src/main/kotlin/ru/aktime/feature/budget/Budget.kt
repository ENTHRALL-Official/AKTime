package ru.aktime.feature.budget

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.koin.compose.koinInject
import ru.aktime.core.designsystem.*
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.files.ExportPdf
import ru.aktime.core.model.*
import ru.aktime.core.navigation.GuideKey
import ru.aktime.core.preferences.*
import ru.aktime.core.study.*
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

val basis = Choice("budget.basis", "Дни", "study", "study" to "Учебные", "all" to "Календарные")
private const val income = "Поступление"
private const val reserve = "Резерв"
val kinds = listOf(income, "Расход", "Платёж", reserve, "Транспорт", "Питание", "Печать")
private val amountPattern = Regex("""[0-9]{1,10}([.,][0-9]{1,2})?""")

fun kopecks(raw: String): Long? {
    val amount = raw.trim()
    if (!amountPattern.matches(amount)) return null
    return amount.replace(',', '.').toBigDecimal().movePointRight(2).longValueExact().takeIf { it > 0 }
}

private fun Note.amount() = this["amount"].toLongOrNull()?.coerceAtLeast(0) ?: 0L
fun balance(entries: List<Note>) = entries.sumOf { if (it.title == income) it.amount() else -it.amount() }
fun rubles(value: Long) = BigDecimal.valueOf(value, 2).toPlainString().replace('.', ',') + " ₽"

object Feature : StudyModule("budget", "До стипендии", Art.drawable.ic_tune,
    "Лимит на день и план расходов", "Студенческая жизнь", "support", listOf(basis)) {

    @Composable override fun Workspace.Page() {
        val period = records("budgetPeriod").firstOrNull() ?: Note("budgetPeriod", "period", "Срок")
        val end = period["date"].isoDay() ?: today.plusDays(14)
        val dates = remember(today, end) { today.through(end, 367) }
        val valid = dates.size in 1..366
        val byStudy = profile[basis] == "study"
        val timetable = remember(weeks, profile, dates) { dates.associateWith { slots(it) } }
        val classDays = dates.filter { !timetable[it].isNullOrEmpty() }
        val studyDays = classDays.filter { period[it.toString()] != "1" }
        val missing = if (valid && byStudy) dates.filter { timetable[it] == null }.map { it.monday() }.distinct()
            else emptyList()
        val days = if (byStudy) studyDays.size else dates.size
        val wallet = remember(mine, today, end) { mine.spending(today, end) }
        val planned = wallet.reserved
        val privateMode = profile[sensitive] || profile[Opt.privacy]
        var revealed by remember(privateMode) { mutableStateOf(false) }
        val masked = privateMode && !revealed
        fun money(value: Long) = if (masked) "•••" else rubles(value)
        var section by rememberSaveable { mutableIntStateOf(0) }
        var adding by rememberSaveable { mutableStateOf(false) }
        val dailyLimit = wallet.available.takeIf {
            valid && missing.isEmpty() && days > 0 && it >= 0 && mine.isNotEmpty()
        }?.div(days)

        DayHero(Art.drawable.ic_tune, "До стипендии",
            if (dailyLimit != null) money(dailyLimit) + " в день" else "Дневной лимит",
            when {
                mine.isEmpty() -> "Добавьте поступление или сумму, которая сейчас у вас есть."
                !valid -> "Выберите новый период для расчёта."
                wallet.available < 0 -> "Не хватает " + money(-wallet.available) + " на запланированное."
                missing.isNotEmpty() -> "Загрузите расписание или выберите календарные дни."
                days == 0 -> "В этом периоде нет выбранных учебных дней."
                else -> "Последний день: ${end.toString().displayDate(today)} · " +
                    (if (byStudy) "учебных дней: " else "календарных дней: ") + days
            }) {
            if (mine.isNotEmpty()) DayBadge("Доступно сейчас · " + money(wallet.available))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Do(if (adding) "Закрыть ввод" else "Записать операцию") { adding = !adding }
                if (privateMode) Go(if (revealed) "Скрыть суммы" else "Показать суммы") { revealed = !revealed }
            }
        }

        if (adding) Entry(hasEntries = mine.isNotEmpty()) { adding = false; section = 1 }

        Segments(listOf("Расчёт", "Операции"), section, Modifier.fillMaxWidth()) { section = it }
        if (section == 0) {
            if (mine.isNotEmpty()) BoxCard("Из чего складывается остаток") {
                AmountRow("На руках после учтённых операций", money(wallet.now))
                if (planned > 0) AmountRow("Отложить на будущие расходы", money(planned))
                HorizontalDivider()
                AmountRow("Доступно для трат", money(wallet.available))
                if (wallet.expected > 0) {
                    AmountRow("Ожидаемые поступления", money(wallet.expected))
                    AmountRow("Прогноз с поступлениями", money(wallet.forecast))
                }
            }
            Period(period, end, byStudy, valid, missing, classDays, studyDays)
            Go("Стипендии и меры поддержки") {
                if (enabled("support")) link("support") else nav.push(GuideKey("support"))
            }
        } else {
            Operations(masked)
        }
    }

    @Composable private fun Workspace.Period(
        period: Note, end: LocalDate, byStudy: Boolean, valid: Boolean, missing: List<LocalDate>,
        classDays: List<LocalDate>, studyDays: List<LocalDate>,
    ) {
        val settings = koinInject<Personalization>()
        val edit = draft("date" to end.toString())
        val selected = edit.day()
        val saveable = selected in today..today.plusDays(365)
        BoxCard("Период расчёта", "Выберите последний день, на который нужны деньги.") {
            Text("Считаем по дням", style = MaterialTheme.typography.titleSmall)
            Segments(listOf("Учебные", "Календарные"), if (byStudy) 0 else 1, Modifier.fillMaxWidth()) { mode ->
                perform { settings.set(basis, if (mode == 0) "study" else "all") }
            }
            edit.Date(label = "Последний день")
            if (!saveable) Text("Можно выбрать от сегодняшнего дня до года.",
                color = MaterialTheme.colorScheme.error)
            Do("Применить дату", saveable && selected.toString() != period["date"]) {
                edit(period, "date" to selected.toString())
            }
            if (valid && byStudy && missing.isNotEmpty()) {
                Text("Недель без расписания: ${missing.size}.", style = MaterialTheme.typography.bodyMedium)
                if (profile.group.isBlank()) Text("Выберите группу в расписании, чтобы загрузить занятия.")
                else Go("Загрузить ближайшие недели") {
                    perform {
                        if (!repo.refresh(profile.group, missing.take(5))) feedback("Часть расписания пока недоступна.")
                    }
                }
            }
            if (valid && byStudy && classDays.isNotEmpty()) Fold("Учебные дни в расчёте") {
                Text("Снимите отметку с дней, на которые деньги не нужны.",
                    style = MaterialTheme.typography.bodySmall)
                classDays.forEach { day ->
                    Tick(day.toString().displayDate(today), day in studyDays) {
                        edit(period, day.toString() to if (it) "0" else "1")
                    }
                }
            }
        }
    }

    @Composable private fun Workspace.Entry(hasEntries: Boolean, onSaved: () -> Unit) {
        val f = draft("kind" to if (hasEntries) "Расход" else income, "day" to today.toString())
        var saving by remember { mutableStateOf(false) }
        BoxCard("Новая операция") {
            f.Pick("kind", "Категория", kinds)
            f.Input("amount", "Сумма в рублях", number = true)
            val amount = kopecks(f["amount"])
            if (f["amount"].isNotBlank() && amount == null) Text("Введите сумму больше нуля, до двух знаков после запятой.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            f.Date("day", "Дата")
            if (f.day("day") > today) Text("Будущая операция. Учитывается в прогнозе до конца выбранного периода.",
                style = MaterialTheme.typography.bodySmall)
            Tick("Повторить ещё два месяца", f["repeat"] == "1") { f["repeat"] = if (it) "1" else "" }
            Do("Сохранить операцию", amount != null && !saving) {
                val cost = amount ?: return@Do
                val day = f.day("day")
                val kind = f["kind"]
                val count = if (f["repeat"] == "1") 3 else 1
                val entries = List(count) { index ->
                    Note(module.id, UUID.randomUUID().toString(), kind,
                        mapOf("amount" to cost.toString(), "date" to day.plusMonths(index.toLong()).toString()))
                }
                saving = true
                perform {
                    try {
                        book.putAll(entries)
                        f.clear()
                        onSaved()
                    } finally {
                        saving = false
                    }
                }
            }
        }
    }

    @Composable private fun Workspace.Operations(masked: Boolean) {
        if (mine.isEmpty()) {
            BoxCard("Операций пока нет", "Нажмите «Записать операцию», чтобы добавить поступление или расход.")
            return
        }
        if (!masked) Fold("Расходы за неделю") {
            val totals = (6L downTo 0L).associate { offset ->
                val day = today.minusDays(offset).toString()
                day to mine.filter { it["date"] == day && it.title !in listOf(income, reserve) }.sumOf { it.amount() }
            }
            val max = totals.values.max().coerceAtLeast(1L)
            totals.forEach { (day, total) ->
                AmountRow(day.displayDate(today), rubles(total))
                LinearProgressIndicator(progress = { total.toFloat() / max }, modifier = Modifier.fillMaxWidth())
            }
        }
        val sorted = mine.sortedWith(compareByDescending<Note> { it["date"] }.thenByDescending { it.updated })
        listOf(true to "Запланированные", false to "Учтённые").forEach { (future, title) ->
            val group = sorted.filter { (it["date"] > today.toString()) == future }
            if (group.isNotEmpty()) BoxCard(title) {
                group.forEachIndexed { index, n ->
                    key(n.id) {
                        if (index > 0) HorizontalDivider()
                        val sign = if (n.title == income) "+" else "−"
                        AmountRow(n.title, if (masked) "•••" else sign + rubles(n.amount()))
                        Text(n["date"].displayDate(today), style = MaterialTheme.typography.bodySmall)
                        Delete(n)
                    }
                }
            }
        }
        if (!masked) ExportPdf("budget", "Мой бюджет", sorted.map { "${it["date"]} ${it.title} ${rubles(it.amount())}" })
    }
}

@Composable private fun AmountRow(label: String, amount: String) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium)
        Text(amount, style = MaterialTheme.typography.titleSmall)
    }
}
