package ru.aktime.core.ai.tools

import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import ru.aktime.core.ai.AccessDecision
import ru.aktime.core.ai.ActionRisk
import ru.aktime.core.ai.AiPrivacyPolicy
import ru.aktime.core.ai.AiTool
import ru.aktime.core.ai.PendingOperation
import ru.aktime.core.ai.PlanResult
import ru.aktime.core.ai.SensitiveCategory
import ru.aktime.core.ai.ToolDomain
import ru.aktime.core.ai.ToolResult
import ru.aktime.core.ai.bool
import ru.aktime.core.ai.int
import ru.aktime.core.ai.isoDate
import ru.aktime.core.ai.plannedAction
import ru.aktime.core.ai.readTool
import ru.aktime.core.ai.redactedJson
import ru.aktime.core.ai.reqStr
import ru.aktime.core.ai.str
import ru.aktime.core.ai.writeTool
import ru.aktime.core.guide.GuideSearch
import ru.aktime.core.model.Note
import ru.aktime.core.model.activeRoute
import ru.aktime.core.model.monday
import ru.aktime.core.model.nextDeparture
import ru.aktime.core.model.onDate
import ru.aktime.core.model.slots
import ru.aktime.core.model.spending
import ru.aktime.core.study.Window
import ru.aktime.core.study.gaps
import ru.aktime.core.study.interval
import ru.aktime.core.study.isoDay
import ru.aktime.core.study.minutes
import ru.aktime.core.study.shiftCommitment
import ru.aktime.core.study.shiftRest
import ru.aktime.core.study.through
import ru.aktime.core.study.validTime

private val budgetKinds = listOf("Поступление", "Расход", "Платёж", "Резерв", "Транспорт", "Питание", "Печать")
private val supportStates = listOf("Собираю документы", "Готово", "Подано", "Уточнить", "Есть ответ")
private val amountPattern = Regex("""[0-9]{1,10}([.,][0-9]{1,2})?""")

internal fun parseKopecks(raw: String): Long? {
    val cleaned = raw.trim()
    if (!amountPattern.matches(cleaned)) return null
    return runCatching {
        cleaned.replace(',', '.').toBigDecimal().movePointRight(2).longValueExact()
    }.getOrNull()?.takeIf { it > 0 }
}

internal fun formatRubles(kopecks: Long): String =
    BigDecimal.valueOf(kopecks, 2).toPlainString().replace('.', ',') + " ₽"

internal fun shiftRepeatDays(start: LocalDate, days: Int, on: Int, off: Int): List<LocalDate> =
    (0 until days).filter { it % (on + off) < on }.map { start.plusDays(it.toLong()) }

fun studentLifeTools(): List<AiTool> = listOf(
    // ---- COMMUTE ----
    readTool(
        name = "get_commute_plan",
        domain = ToolDomain.STUDENT_LIFE,
        description = "Время выхода к ближайшей паре и список сохранённых маршрутов.",
        schema = """{"type":"object","properties":{"date":{"type":"string"}}}"""
    ) { args, ctx ->
        val day = args.isoDate("date") ?: ctx.today
        val routes = ctx.studentNotes(ctx.book.notes.first(), "commute")
        val chosen = routes.activeRoute()
        val weeks = if (ctx.profile.group.isBlank()) emptyList()
        else ctx.repo.weeks(ctx.profile.group, day, day).first()
        val pairs = weeks.onDate(day)?.slots(day, ctx.profile.subgroup, day.toString() in ctx.profile.shortDays).orEmpty()
        val next = if (day < ctx.today) pairs.firstOrNull() else pairs.nextDeparture(ctx.now)
        val leaveAt = next?.interval()?.start?.let { start ->
            chosen?.let { start.minusMinutes((it.minutes("minutes") + it.minutes("buffer")).toLong()) }
        }
        val json = buildJsonObject {
            put("date", day.toString())
            put("activeRoute", chosen?.title.orEmpty())
            put("leaveAt", leaveAt?.toLocalTime()?.toString().orEmpty())
            put("nextLesson", next?.courses?.joinToString(" / ") { it.title }.orEmpty())
            putJsonArray("routes") {
                routes.forEach { r ->
                    add(buildJsonObject {
                        put("id", r.id); put("title", r.title); put("minutes", r["minutes"])
                        put("buffer", r["buffer"]); put("active", r.id == chosen?.id)
                    })
                }
            }
        }.toString()
        ToolResult(json, "Маршрутов: ${routes.size}" + (leaveAt?.let { " · выход ${it.toLocalTime()}" }.orEmpty()), untrustedSource = "commute")
    },
    readTool(
        name = "search_rooms",
        domain = ToolDomain.STUDENT_LIFE,
        description = "Поиск аудитории, корпуса и адреса по номеру или названию.",
        schema = """{"type":"object","properties":{"query":{"type":"string"}},"required":["query"]}"""
    ) { args, ctx ->
        val q = args.reqStr("query")
        val found = ctx.guide.rooms.first().filter { r ->
            listOf(r.number, r.purpose, r.building, r.address).joinToString(" ").contains(q, true)
        }.take(20)
        val json = buildJsonObject {
            putJsonArray("rooms") {
                found.forEach { r ->
                    add(buildJsonObject {
                        put("number", r.number); put("building", r.building)
                        put("floor", r.floor); put("address", r.address); put("purpose", r.purpose)
                    })
                }
            }
        }.toString()
        ToolResult(json, "Найдено кабинетов: ${found.size}", untrustedSource = "rooms")
    },
    writeTool(
        name = "route_upsert",
        domain = ToolDomain.STUDENT_LIFE,
        description = "Добавить или изменить маршрут дороги до колледжа.",
        schema = """{"type":"object","properties":{"id":{"type":"string"},"title":{"type":"string"},"minutes":{"type":"integer","minimum":1,"maximum":1440},"buffer":{"type":"integer","minimum":0,"maximum":300},"setActive":{"type":"boolean"}},"required":["title","minutes"]}"""
    ) { callId, args, ctx ->
        val minutes = args.int("minutes") ?: return@writeTool PlanResult.Invalid("Укажите minutes")
        if (minutes !in 1..1440) return@writeTool PlanResult.Invalid("minutes: 1..1440")
        val buffer = args.int("buffer") ?: 10
        if (buffer !in 0..300) return@writeTool PlanResult.Invalid("buffer: 0..300")
        val routes = ctx.studentNotes(ctx.book.notes.first(), "commute")
        val id = args.str("id")?.takeIf(String::isNotBlank) ?: UUID.randomUUID().toString()
        val old = routes.firstOrNull { it.id == id }
        val active = args.bool("setActive") ?: true
        val title = args.reqStr("title")
        val note = Note("commute", id, title, mapOf("minutes" to minutes.toString(), "buffer" to buffer.toString(), "active" to active.toString()))
        val batch = if (active) routes.filter { it.id != id && it["active"] == "true" }.map { it.change("active" to "false") } + note else listOf(note)
        PlanResult.Ready(listOf(
            plannedAction(callId, "route_upsert",
                if (old == null) "Добавить маршрут «$title»" else "Изменить маршрут «$title»",
                "$minutes мин · запас $buffer мин", PendingOperation.PutNotes(batch),
                before = old?.let { "${it.title} (${it["minutes"]} мин)" } ?: "Нет записи",
                after = "$title ($minutes мин, запас $buffer мин)")
        ))
    },
    writeTool(
        name = "route_delete",
        domain = ToolDomain.STUDENT_LIFE,
        description = "Удалить маршрут дороги.",
        schema = """{"type":"object","properties":{"id":{"type":"string"}},"required":["id"]}"""
    ) { callId, args, ctx ->
        val id = args.reqStr("id")
        val old = ctx.studentNotes(ctx.book.notes.first(), "commute").firstOrNull { it.id == id }
            ?: return@writeTool PlanResult.Invalid("Маршрут не найден")
        PlanResult.Ready(listOf(
            plannedAction(callId, "route_delete", "Удалить маршрут «${old.title}»", "",
                PendingOperation.DeleteNote("commute", id), before = old.title, after = "Удалено", risk = ActionRisk.HIGH_RISK)
        ))
    },

    // ---- SHIFTS ----
    readTool(
        name = "list_shifts",
        domain = ToolDomain.STUDENT_LIFE,
        description = "Рабочие смены на неделю и их пересечения с учёбой.",
        schema = """{"type":"object","properties":{"weekMonday":{"type":"string"}}}"""
    ) { args, ctx ->
        val access = AiPrivacyPolicy.checkRead(ctx.profile, ctx.registry, "shifts", SensitiveCategory.NONE)
        if (access is AccessDecision.Redacted) return@readTool ToolResult(redactedJson(access), access.reason, "redacted")
        val monday = (args.isoDate("weekMonday") ?: ctx.today).monday()
        val weekSet = monday.through(monday.plusDays(6)).map { it.toString() }.toSet()
        val shifts = ctx.studentNotes(ctx.book.notes.first(), "shifts").filter { it["date"] in weekSet }
        val json = buildJsonObject {
            put("monday", monday.toString())
            putJsonArray("shifts") {
                shifts.forEach { s ->
                    add(buildJsonObject {
                        put("id", s.id); put("date", s["date"]); put("start", s["start"]); put("end", s["end"])
                        put("travel", s["travel"]); put("series", s["series"])
                    })
                }
            }
        }.toString()
        ToolResult(json, "Смен за неделю: ${shifts.size}", untrustedSource = "shifts")
    },
    writeTool(
        name = "shift_create",
        domain = ToolDomain.STUDENT_LIFE,
        description = "Добавить одну смену или повторяющуюся серию (например 2/2 на 28 дней).",
        schema = """{"type":"object","properties":{"date":{"type":"string"},"start":{"type":"string"},"end":{"type":"string"},"travel":{"type":"integer"},"days":{"type":"integer"},"on":{"type":"integer"},"off":{"type":"integer"}},"required":["date","start","end"]}"""
    ) { callId, args, ctx ->
        val date = args.isoDate("date") ?: return@writeTool PlanResult.Invalid("Укажите date")
        val start = args.reqStr("start")
        val end = args.reqStr("end")
        if (!validTime(start) || !validTime(end) || start == end) {
            return@writeTool PlanResult.Invalid("Некорректное время ЧЧ:ММ")
        }
        val travel = args.int("travel") ?: 30
        if (travel !in 0..300) return@writeTool PlanResult.Invalid("travel: 0..300")
        val days = args.int("days")
        val on = args.int("on")
        val off = args.int("off")
        val dates = if (days != null && on != null && off != null) {
            if (days !in 1..90 || on !in 1..90 || off !in 0..90) return@writeTool PlanResult.Invalid("Недопустимые параметры цикла")
            shiftRepeatDays(date, days, on, off)
        } else listOf(date)
        val series = if (dates.size > 1) UUID.randomUUID().toString() else ""
        val existing = ctx.studentNotes(ctx.book.notes.first(), "shifts")
            .filter { it["start"] == start }.map { it["date"] }.toSet()
        val toCreate = dates.filterNot { it.toString() in existing }.map { d ->
            Note("shifts", UUID.randomUUID().toString(), "Смена · $d", mapOf(
                "date" to d.toString(), "start" to start, "end" to end,
                "travel" to travel.toString(), "series" to series
            ))
        }
        if (toCreate.isEmpty()) return@writeTool PlanResult.Invalid("Такие смены уже добавлены")
        PlanResult.Ready(listOf(
            plannedAction(callId, "shift_create",
                if (toCreate.size == 1) "Добавить смену $date ($start–$end)" else "Добавить серию смен (${toCreate.size})",
                "$start–$end · дорога $travel мин",
                PendingOperation.PutNotes(toCreate),
                before = "0 смен", after = "${toCreate.size} смен с $date")
        ))
    },
    writeTool(
        name = "shift_delete",
        domain = ToolDomain.STUDENT_LIFE,
        description = "Удалить одну смену (id) или всю серию (seriesId).",
        schema = """{"type":"object","properties":{"id":{"type":"string"},"seriesId":{"type":"string"}}}"""
    ) { callId, args, ctx ->
        val shifts = ctx.studentNotes(ctx.book.notes.first(), "shifts")
        val seriesId = args.str("seriesId")
        if (!seriesId.isNullOrBlank()) {
            val ids = shifts.filter { it["series"] == seriesId }.map { it.id }
            if (ids.isEmpty()) return@writeTool PlanResult.Invalid("Серия смен не найдена")
            PlanResult.Ready(listOf(
                plannedAction(callId, "shift_delete", "Удалить серию смен (${ids.size})", seriesId,
                    PendingOperation.DeleteNotes("shifts", ids), before = "${ids.size} смен", after = "Удалено", risk = ActionRisk.HIGH_RISK)
            ))
        } else {
            val id = args.reqStr("id")
            val old = shifts.firstOrNull { it.id == id } ?: return@writeTool PlanResult.Invalid("Смена не найдена")
            PlanResult.Ready(listOf(
                plannedAction(callId, "shift_delete", "Удалить смену ${old["date"]}", "${old["start"]}–${old["end"]}",
                    PendingOperation.DeleteNote("shifts", id), before = old.title, after = "Удалено", risk = ActionRisk.HIGH_RISK)
            ))
        }
    },

    // ---- SUPPORT ----
    readTool(
        name = "list_support_measures",
        domain = ToolDomain.STUDENT_LIFE,
        description = "Меры поддержки и стипендии, статус и прогресс подготовки (история защищена приватностью)."
    ) { _, ctx ->
        val cards = ctx.guide.answers.first().filter { it.topicId == "support" && !it.archived }
        val access = AiPrivacyPolicy.checkRead(ctx.profile, ctx.registry, "support", SensitiveCategory.PERSONAL_RECORDS)
        if (access is AccessDecision.Redacted) {
            return@readTool ToolResult(redactedJson(access, cards.size), access.reason, "redacted")
        }
        val saved = ctx.studentNotes(ctx.book.notes.first(), "support").associateBy { it.id }
        val json = buildJsonObject {
            putJsonArray("measures") {
                cards.forEach { a ->
                    val n = saved[a.id]
                    add(buildJsonObject {
                        put("id", a.id); put("title", a.title)
                        put("state", n?.get("state").orEmpty()); put("due", n?.get("date").orEmpty())
                        put("star", n?.get("star") == "1")
                        put("stepsDone", a.steps.indices.count { i -> n?.get("step/${a.actionIds.getOrNull(i) ?: a.steps[i]}") == "1" })
                        put("stepsTotal", a.steps.size)
                    })
                }
            }
        }.toString()
        ToolResult(json, "Мер поддержки: ${cards.size}", untrustedSource = "support")
    },
    writeTool(
        name = "support_update",
        domain = ToolDomain.STUDENT_LIFE,
        description = "Обновить статус, срок, избранное или отметку шага по мере поддержки.",
        schema = """{"type":"object","properties":{"answerId":{"type":"string"},"state":{"type":"string","enum":["Собираю документы","Готово","Подано","Уточнить","Есть ответ"]},"date":{"type":"string"},"star":{"type":"boolean"},"stepKey":{"type":"string"},"stepDone":{"type":"boolean"}},"required":["answerId"]}"""
    ) { callId, args, ctx ->
        val answerId = args.reqStr("answerId")
        val a = ctx.guide.answers.first().firstOrNull { it.id == answerId && it.topicId == "support" }
            ?: return@writeTool PlanResult.Invalid("Мера поддержки не найдена")
        val old = ctx.studentNotes(ctx.book.notes.first(), "support").firstOrNull { it.id == answerId }
            ?: Note("support", answerId, a.title, mapOf("version" to a.version, "state" to supportStates.first()))
        val state = args.str("state")
        if (state != null && state !in supportStates) return@writeTool PlanResult.Invalid("Неверный статус")
        val updates = buildList {
            if (state != null) add("state" to state)
            args.str("date")?.let { add("date" to it) }
            args.bool("star")?.let { add("star" to if (it) "1" else "0") }
            val stepKey = args.str("stepKey")
            val stepDone = args.bool("stepDone")
            if (stepKey != null && stepDone != null) add("step/$stepKey" to if (stepDone) "1" else "0")
        }
        if (updates.isEmpty()) return@writeTool PlanResult.Invalid("Укажите поле для обновления")
        val next = old.change(*updates.toTypedArray())
        PlanResult.Ready(listOf(
            plannedAction(callId, "support_update", "Обновить заявку «${a.title.take(40)}»",
                updates.joinToString { "${it.first}=${it.second}" },
                PendingOperation.PutNote(next), before = old["state"], after = next["state"])
        ))
    },

    // ---- CONTACTS ----
    readTool(
        name = "search_contacts",
        domain = ToolDomain.STUDENT_LIFE,
        description = "Поиск подразделений и контактов АКТ (история визитов защищена приватностью).",
        schema = """{"type":"object","properties":{"query":{"type":"string"}}}"""
    ) { args, ctx ->
        val query = args.str("query").orEmpty()
        val all = ctx.guide.answers.first().filter { it.official && !it.archived }
        val found = if (query.isBlank()) all.take(15) else GuideSearch(all).find(query).take(15)
        val access = AiPrivacyPolicy.checkRead(ctx.profile, ctx.registry, "contacts", SensitiveCategory.PERSONAL_RECORDS)
        val saved = ctx.studentNotes(ctx.book.notes.first(), "contacts").associateBy { it.id }
        val json = buildJsonObject {
            put("visitHistoryIncluded", access is AccessDecision.Allowed)
            putJsonArray("contacts") {
                found.forEach { a ->
                    val n = saved[a.id]
                    add(buildJsonObject {
                        put("id", a.id); put("title", a.title); put("contact", a.contact)
                        put("phone", a.phone); put("address", a.address)
                        if (access is AccessDecision.Allowed && n != null) {
                            put("star", n["star"] == "1"); put("visitDate", n["date"]); put("visitTime", n["time"])
                            put("history", n["history"])
                        }
                    })
                }
            }
        }.toString()
        ToolResult(json, "Контактов: ${found.size}", untrustedSource = "contacts")
    },
    writeTool(
        name = "contact_update_visit",
        domain = ToolDomain.STUDENT_LIFE,
        description = "Записать визит, избранное или заметку обращения к подразделению.",
        schema = """{"type":"object","properties":{"answerId":{"type":"string"},"date":{"type":"string"},"time":{"type":"string"},"star":{"type":"boolean"},"logNote":{"type":"string"}},"required":["answerId"]}"""
    ) { callId, args, ctx ->
        val answerId = args.reqStr("answerId")
        val a = ctx.guide.answers.first().firstOrNull { it.id == answerId }
            ?: return@writeTool PlanResult.Invalid("Контакт не найден")
        val old = ctx.studentNotes(ctx.book.notes.first(), "contacts").firstOrNull { it.id == answerId }
            ?: Note("contacts", answerId, a.title)
        val pairs = buildList {
            args.str("date")?.let { add("date" to it) }
            args.str("time")?.let { add("time" to it) }
            args.bool("star")?.let { add("star" to if (it) "1" else "0") }
            args.str("logNote")?.takeIf(String::isNotBlank)?.let { log ->
                val history = listOf(old["history"].trim(), "${ctx.today} · $log").filter(String::isNotBlank).joinToString("\n")
                add("history" to history)
            }
        }
        if (pairs.isEmpty()) return@writeTool PlanResult.Invalid("Укажите поля для обновления")
        val next = old.change(*pairs.toTypedArray())
        PlanResult.Ready(listOf(
            plannedAction(callId, "contact_update_visit", "Визит/контакт «${a.title.take(36)}»",
                pairs.joinToString { it.first }, PendingOperation.PutNote(next),
                before = "${old["date"]} ${old["time"]}".trim().ifBlank { "—" },
                after = "${next["date"]} ${next["time"]}".trim().ifBlank { "Обновлено" })
        ))
    },

    // ---- BUDGET ----
    readTool(
        name = "get_budget_summary",
        domain = ToolDomain.STUDENT_LIFE,
        description = "Сводка бюджета «До стипендии», дневной лимит и операции (строго защищено ai.allowBudget и Opt.privacy)."
    ) { _, ctx ->
        val notes = ctx.book.notes.first()
        val entries = ctx.studentNotes(notes, "budget")
        val access = AiPrivacyPolicy.checkRead(ctx.profile, ctx.registry, "budget", SensitiveCategory.BUDGET)
        if (access is AccessDecision.Redacted) {
            return@readTool ToolResult(redactedJson(access, entries.size), access.reason, "redacted")
        }
        val period = ctx.studentNotes(notes, "budgetPeriod").firstOrNull()
        val end = period?.get("date")?.isoDay() ?: ctx.today.plusDays(14)
        val wallet = entries.spending(ctx.today, end)
        val json = buildJsonObject {
            put("periodEnd", end.toString())
            put("now", formatRubles(wallet.now))
            put("reserved", formatRubles(wallet.reserved))
            put("available", formatRubles(wallet.available))
            put("expected", formatRubles(wallet.expected))
            put("forecast", formatRubles(wallet.forecast))
            putJsonArray("operations") {
                entries.sortedByDescending { it["date"] }.take(40).forEach { e ->
                    add(buildJsonObject {
                        put("id", e.id); put("kind", e.title); put("date", e["date"])
                        put("amount", formatRubles(e["amount"].toLongOrNull() ?: 0L))
                    })
                }
            }
        }.toString()
        ToolResult(json, "Бюджет прочитан (${entries.size} операций)", untrustedSource = "budget")
    },
    writeTool(
        name = "budget_add_operation",
        domain = ToolDomain.STUDENT_LIFE,
        description = "Записать поступление, расход, платёж или резерв (amountRubles — например \"250.50\").",
        schema = """{"type":"object","properties":{"kind":{"type":"string","enum":["Поступление","Расход","Платёж","Резерв","Транспорт","Питание","Печать"]},"amountRubles":{"type":"string"},"date":{"type":"string"},"repeatMonths":{"type":"integer","minimum":1,"maximum":12}},"required":["kind","amountRubles","date"]}"""
    ) { callId, args, _ ->
        val kind = args.reqStr("kind")
        if (kind !in budgetKinds) return@writeTool PlanResult.Invalid("Неизвестная категория: $kind")
        val kopecks = parseKopecks(args.reqStr("amountRubles"))
            ?: return@writeTool PlanResult.Invalid("Укажите положительную сумму до 2 знаков после запятой")
        val date = args.isoDate("date") ?: return@writeTool PlanResult.Invalid("Укажите date")
        val repeat = (args.int("repeatMonths") ?: 1).coerceIn(1, 12)
        val notes = List(repeat) { i ->
            Note("budget", UUID.randomUUID().toString(), kind, mapOf(
                "amount" to kopecks.toString(),
                "date" to date.plusMonths(i.toLong()).toString()
            ))
        }
        PlanResult.Ready(listOf(
            plannedAction(callId, "budget_add_operation",
                "Бюджет: $kind ${formatRubles(kopecks)}" + if (repeat > 1) " ×$repeat" else "",
                "с $date", PendingOperation.PutNotes(notes),
                before = "Нет записи", after = "$kind ${formatRubles(kopecks)} ($date)")
        ))
    },
    writeTool(
        name = "budget_set_period",
        domain = ToolDomain.STUDENT_LIFE,
        description = "Установить последний день периода расчёта бюджета.",
        schema = """{"type":"object","properties":{"endDate":{"type":"string"}},"required":["endDate"]}"""
    ) { callId, args, ctx ->
        val end = args.isoDate("endDate") ?: return@writeTool PlanResult.Invalid("Укажите endDate")
        if (end !in ctx.today..ctx.today.plusDays(365)) {
            return@writeTool PlanResult.Invalid("Период должен быть от сегодня до +365 дней")
        }
        val old = ctx.studentNotes(ctx.book.notes.first(), "budgetPeriod").firstOrNull()
            ?: Note("budgetPeriod", "period", "Срок")
        val next = old.change("date" to end.toString())
        PlanResult.Ready(listOf(
            plannedAction(callId, "budget_set_period", "Срок бюджета до $end", "",
                PendingOperation.PutNote(next), before = old["date"].ifBlank { "по умолчанию" }, after = end.toString())
        ))
    },
    writeTool(
        name = "budget_delete_operation",
        domain = ToolDomain.STUDENT_LIFE,
        description = "Удалить операцию бюджета.",
        schema = """{"type":"object","properties":{"id":{"type":"string"}},"required":["id"]}"""
    ) { callId, args, ctx ->
        val id = args.reqStr("id")
        val old = ctx.studentNotes(ctx.book.notes.first(), "budget").firstOrNull { it.id == id }
            ?: return@writeTool PlanResult.Invalid("Операция не найдена")
        PlanResult.Ready(listOf(
            plannedAction(callId, "budget_delete_operation", "Удалить операцию «${old.title}»", old["date"],
                PendingOperation.DeleteNote("budget", id),
                before = "${old.title} (${formatRubles(old["amount"].toLongOrNull() ?: 0L)})",
                after = "Удалено", risk = ActionRisk.HIGH_RISK)
        ))
    }
)
