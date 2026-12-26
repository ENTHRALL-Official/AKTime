package ru.aktime.core.ai.tools

import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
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
import ru.aktime.core.ai.ToolContext
import ru.aktime.core.ai.ToolDomain
import ru.aktime.core.ai.ToolResult
import ru.aktime.core.ai.WidgetPatchDto
import ru.aktime.core.ai.bool
import ru.aktime.core.ai.int
import ru.aktime.core.ai.isoDate
import ru.aktime.core.ai.obj
import ru.aktime.core.ai.plannedAction
import ru.aktime.core.ai.readTool
import ru.aktime.core.ai.redactedJson
import ru.aktime.core.ai.reqStr
import ru.aktime.core.ai.str
import ru.aktime.core.ai.writeTool
import ru.aktime.core.model.Note
import ru.aktime.core.model.activeRoute
import ru.aktime.core.model.monday
import ru.aktime.core.model.onDate
import ru.aktime.core.model.slots
import ru.aktime.core.preferences.NumberOption
import ru.aktime.core.study.Window
import ru.aktime.core.study.allocate
import ru.aktime.core.study.gaps
import ru.aktime.core.study.interval
import ru.aktime.core.study.isoDay
import ru.aktime.core.study.minutes
import ru.aktime.core.study.shiftCommitment
import ru.aktime.core.study.shiftRest
import ru.aktime.core.study.through
import ru.aktime.core.study.validTime

private fun ToolContext.optInt(id: String, default: Int): Int {
    val opt = registry.all.flatMap { it.settings }.filterIsInstance<NumberOption>().firstOrNull { it.id == id }
    return opt?.let { profile[it] } ?: default
}

private suspend fun plannerBusyWindows(
    ctx: ToolContext,
    notes: List<Note>,
    day: LocalDate,
    travel: Int,
    excludingPlanId: String? = null
): List<Window>? {
    val weeks = if (ctx.profile.group.isBlank()) emptyList()
    else ctx.repo.weeks(ctx.profile.group, day.minusDays(1), day.plusDays(1)).first()
    val week = weeks.onDate(day) ?: return null
    val slots = week.slots(day, ctx.profile.subgroup, day.toString() in ctx.profile.shortDays)
    if (slots.any { it.bell == null }) return null
    val rest = ctx.profile[shiftRest]
    val lessonBusy = slots.mapNotNull { it.interval()?.expand(travel) }
    val shiftBusy = ctx.constraintNotes(notes, "shifts").mapNotNull { it.shiftCommitment(rest) }
    val planBusy = ctx.constraintNotes(notes, "planner").filterNot { it.id == excludingPlanId }.mapNotNull { it.interval() }
    return lessonBusy + shiftBusy + planBusy
}

fun scheduleWeekTools(): List<AiTool> = listOf(
    // ---- CHANGES ----
    readTool(
        name = "list_changes",
        domain = ToolDomain.SCHEDULE_WEEK,
        description = "Список замен расписания (upcoming/day/history).",
        schema = """{"type":"object","properties":{"section":{"type":"string","enum":["upcoming","day","history"]},"date":{"type":"string"},"kind":{"type":"string"},"days":{"type":"integer"}}}"""
    ) { args, ctx ->
        val access = AiPrivacyPolicy.checkRead(ctx.profile, ctx.registry, "changes", SensitiveCategory.NONE)
        if (access is AccessDecision.Redacted) return@readTool ToolResult(redactedJson(access), access.reason, "redacted")
        val section = args.str("section") ?: "upcoming"
        val day = args.isoDate("date") ?: ctx.today
        val kind = args.str("kind") ?: "Все"
        val days = (args.int("days") ?: 30).coerceIn(1, 180)
        val cutoff = ctx.now.atZone(java.time.ZoneId.of("Europe/Moscow")).minusDays(days.toLong()).toInstant().toEpochMilli()
        val notes = ctx.studentNotes(ctx.book.notes.first(), "changes").filter { n ->
            n.updated >= cutoff &&
                (kind == "Все" || n["kind"] == kind) &&
                when (section) {
                    "day" -> day.toString() in setOf(n["date"], n["oldDate"], n["newDate"])
                    "history" -> n["date"].isoDay()?.let { it < ctx.today } == true
                    else -> n["date"].isoDay()?.let { it >= ctx.today } == true
                }
        }
        val json = buildJsonObject {
            putJsonArray("changes") {
                notes.sortedByDescending { it.updated }.take(50).forEach { n ->
                    add(buildJsonObject {
                        put("id", n.id)
                        put("date", n["date"])
                        put("kind", n["kind"])
                        put("subject", n["subject"].ifBlank { n.title })
                        put("subgroup", n["subgroup"])
                        put("before", n["before"])
                        put("after", n["after"])
                    })
                }
            }
        }.toString()
        ToolResult(json, "Замен найдено: ${notes.size}", untrustedSource = "changes")
    },

    // ---- PLANNER ----
    readTool(
        name = "list_planner_events",
        domain = ToolDomain.SCHEDULE_WEEK,
        description = "Дела и встречи из «Плана недели» на указанную неделю (по понедельнику).",
        schema = """{"type":"object","properties":{"weekMonday":{"type":"string"}}}"""
    ) { args, ctx ->
        val access = AiPrivacyPolicy.checkRead(ctx.profile, ctx.registry, "planner", SensitiveCategory.NONE)
        if (access is AccessDecision.Redacted) return@readTool ToolResult(redactedJson(access), access.reason, "redacted")
        val monday = (args.isoDate("weekMonday") ?: ctx.today).monday()
        val weekSet = monday.through(monday.plusDays(6)).map { it.toString() }.toSet()
        val items = ctx.studentNotes(ctx.book.notes.first(), "planner").filter { it["date"] in weekSet }
            .sortedWith(compareBy({ it["date"] }, { it["start"] }))
        val json = buildJsonObject {
            put("monday", monday.toString())
            putJsonArray("events") {
                items.forEach { n ->
                    add(buildJsonObject {
                        put("id", n.id); put("title", n.title); put("date", n["date"])
                        put("start", n["start"]); put("end", n["end"])
                        put("fixed", n["fixed"] == "true"); put("task", n["task"]); put("batch", n["batch"])
                    })
                }
            }
        }.toString()
        ToolResult(json, "Событий плана: ${items.size}", untrustedSource = "planner")
    },
    readTool(
        name = "get_free_windows",
        domain = ToolDomain.SCHEDULE_WEEK,
        description = "Свободные окна между парами, сменами и закреплёнными делами.",
        schema = """{"type":"object","properties":{"dateFrom":{"type":"string"},"dateTo":{"type":"string"},"travelMinutes":{"type":"integer"}}}"""
    ) { args, ctx ->
        val from = args.isoDate("dateFrom") ?: ctx.today
        val to = args.isoDate("dateTo") ?: from.plusDays(6)
        val notes = ctx.book.notes.first()
        val travel = (args.int("travelMinutes") ?: ctx.constraintNotes(notes, "commute").activeRoute()?.minutes("minutes") ?: 0).coerceIn(0, 300)
        val wake = ctx.optInt("planner.wake", 8)
        val bed = ctx.optInt("planner.bed", 22)
        val json = buildJsonObject {
            putJsonArray("days") {
                from.through(to, 14).forEach { day ->
                    val busy = plannerBusyWindows(ctx, notes, day, travel)
                    add(buildJsonObject {
                        put("date", day.toString())
                        if (busy == null) {
                            put("loaded", false)
                        } else {
                            put("loaded", true)
                            val start = maxOf(ctx.now.withSecond(0).withNano(0).plusMinutes(1), day.atTime(wake, 0))
                            val windows = Window(start, day.atTime(bed, 0)).gaps(busy, 15)
                            putJsonArray("windows") {
                                windows.forEach { w ->
                                    add(buildJsonObject {
                                        put("start", w.start.toLocalTime().toString())
                                        put("end", w.end.toLocalTime().toString())
                                        put("minutes", w.minutes)
                                    })
                                }
                            }
                        }
                    })
                }
            }
        }.toString()
        ToolResult(json, "Рассчитаны свободные окна $from — $to")
    },
    writeTool(
        name = "planner_upsert_event",
        domain = ToolDomain.SCHEDULE_WEEK,
        description = "Добавить или изменить встречу/блок в «Плане недели» с проверкой пересечений.",
        schema = """{"type":"object","properties":{"id":{"type":"string"},"title":{"type":"string"},"date":{"type":"string"},"start":{"type":"string"},"end":{"type":"string"},"fixed":{"type":"boolean"},"taskId":{"type":"string"}},"required":["title","date","start","end"]}"""
    ) { callId, args, ctx ->
        val title = args.reqStr("title")
        val date = args.isoDate("date") ?: return@writeTool PlanResult.Invalid("Укажите date")
        val start = args.reqStr("start")
        val end = args.reqStr("end")
        if (!validTime(start) || !validTime(end) || start == end) {
            return@writeTool PlanResult.Invalid("Укажите корректное время начала и конца в формате ЧЧ:ММ")
        }
        val notes = ctx.book.notes.first()
        val id = args.str("id")?.takeIf(String::isNotBlank) ?: UUID.randomUUID().toString()
        val old = ctx.studentNotes(notes, "planner").firstOrNull { it.id == id }
        val travel = ctx.constraintNotes(notes, "commute").activeRoute()?.minutes("minutes") ?: 0
        val startTime = LocalTime.parse(start)
        val endTime = LocalTime.parse(end)
        val winStart = date.atTime(startTime)
        val winEnd = date.atTime(endTime).let { if (it > winStart) it else it.plusDays(1) }
        val win = Window(winStart, winEnd)
        val busy = plannerBusyWindows(ctx, notes, date, travel, old?.id)
        if (busy != null && busy.any(win::intersects)) {
            return@writeTool PlanResult.Invalid("В это время уже есть пара, смена или встреча")
        }
        val prev = old?.let { "${it["date"]} ${it["start"]}–${it["end"]}" } ?: ""
        val note = Note(
            "planner", id, title,
            mapOf(
                "date" to date.toString(), "start" to start, "end" to end,
                "fixed" to (args.bool("fixed") ?: true).toString(),
                "task" to args.str("taskId").orEmpty(),
                "previous" to old?.let { "${it["date"]},${it["start"]},${it["end"]}" }.orEmpty()
            )
        )
        PlanResult.Ready(listOf(
            plannedAction(
                callId, "planner_upsert_event",
                if (old == null) "Добавить дело «$title»" else "Изменить дело «$title»",
                "$date · $start–$end",
                PendingOperation.PutNote(note),
                before = if (old == null) "Нет записи" else "${old.title} · $prev",
                after = "$title · $date $start–$end"
            )
        ))
    },
    writeTool(
        name = "planner_allocate_task",
        domain = ToolDomain.SCHEDULE_WEEK,
        description = "Автоматически распределить гибкое дело по свободным окнам недели.",
        schema = """{"type":"object","properties":{"title":{"type":"string"},"minutes":{"type":"integer"},"weekMonday":{"type":"string"},"dueDate":{"type":"string"},"split":{"type":"boolean"},"travelMinutes":{"type":"integer"},"taskId":{"type":"string"}},"required":["title","minutes"]}"""
    ) { callId, args, ctx ->
        val title = args.reqStr("title")
        val mins = (args.int("minutes") ?: return@writeTool PlanResult.Invalid("Укажите minutes")).coerceIn(1, 1440)
        val monday = (args.isoDate("weekMonday") ?: ctx.today).monday()
        val due = args.isoDate("dueDate")
        val split = args.bool("split") ?: true
        val notes = ctx.book.notes.first()
        val travel = (args.int("travelMinutes") ?: ctx.constraintNotes(notes, "commute").activeRoute()?.minutes("minutes") ?: 0).coerceIn(0, 300)
        val buffer = ctx.optInt("planner.buffer", 10)
        val wake = ctx.optInt("planner.wake", 8)
        val bed = ctx.optInt("planner.bed", 22)
        val free = monday.through(monday.plusDays(6))
            .filter { due == null || it <= due }
            .flatMap { day ->
                val busy = plannerBusyWindows(ctx, notes, day, travel) ?: return@flatMap emptyList()
                val start = maxOf(ctx.now.withSecond(0).withNano(0).plusMinutes(1), day.atTime(wake, 0))
                Window(start, day.atTime(bed, 0)).gaps(busy, 15)
            }
        val allocation = allocate(mins, free, split, buffer)
        if (allocation.slots.isEmpty()) {
            return@writeTool PlanResult.Invalid("Свободных окон не найдено (проверьте, загружено ли расписание)")
        }
        val batch = UUID.randomUUID().toString()
        val created = allocation.slots.map { w ->
            Note(
                "planner", UUID.randomUUID().toString(), title,
                mapOf(
                    "date" to w.start.toLocalDate().toString(),
                    "start" to w.start.toLocalTime().toString(),
                    "end" to w.end.toLocalTime().toString(),
                    "task" to args.str("taskId").orEmpty(),
                    "batch" to batch
                )
            )
        }
        val summary = created.joinToString("; ") { "${it["date"]} ${it["start"]}–${it["end"]}" } +
            if (allocation.missing > 0) " (не хватило ${allocation.missing} мин)" else ""
        PlanResult.Ready(listOf(
            plannedAction(
                callId, "planner_allocate_task",
                "Распределить «$title» (${created.size} блок.)",
                summary,
                PendingOperation.PutNotes(created),
                before = "0 блоков",
                after = summary
            )
        ))
    },
    writeTool(
        name = "planner_delete_event",
        domain = ToolDomain.SCHEDULE_WEEK,
        description = "Удалить событие из «Плана недели».",
        schema = """{"type":"object","properties":{"id":{"type":"string"}},"required":["id"]}"""
    ) { callId, args, ctx ->
        val id = args.reqStr("id")
        val existing = ctx.studentNotes(ctx.book.notes.first(), "planner").firstOrNull { it.id == id }
            ?: return@writeTool PlanResult.Invalid("Событие не найдено")
        PlanResult.Ready(listOf(
            plannedAction(
                callId, "planner_delete_event",
                "Удалить событие «${existing.title}»",
                "${existing["date"]} ${existing["start"]}–${existing["end"]}",
                PendingOperation.DeleteNote("planner", id),
                before = "${existing.title} (${existing["date"]})",
                after = "Удалено",
                risk = ActionRisk.HIGH_RISK
            )
        ))
    },

    // ---- WIDGETS ----
    readTool(
        name = "list_home_widgets",
        domain = ToolDomain.SCHEDULE_WEEK,
        description = "Список виджетов расписания, размещённых на рабочем столе Android."
    ) { _, ctx ->
        val items = ctx.widgets.listWidgets()
        val json = buildJsonObject {
            putJsonArray("widgets") {
                items.forEach { w ->
                    add(buildJsonObject {
                        put("widgetId", w.widgetId); put("day", w.day); put("theme", w.theme)
                        put("accent", w.accent); put("opacity", w.opacity)
                        put("highlight", w.highlight); put("teacher", w.teacher); put("endTime", w.endTime)
                    })
                }
            }
        }.toString()
        ToolResult(json, "Виджетов на рабочем столе: ${items.size}")
    },
    writeTool(
        name = "update_home_widget",
        domain = ToolDomain.SCHEDULE_WEEK,
        description = "Изменить оформление уже добавленного виджета рабочего стола Android.",
        schema = """{"type":"object","properties":{"widgetId":{"type":"integer"},"patch":{"type":"object","properties":{"day":{"type":"string","enum":["TODAY","TOMORROW"]},"theme":{"type":"string","enum":["SYSTEM","LIGHT","DARK"]},"accent":{"type":"string","enum":["APP","MINT","BLUE","BERRY","AMBER"]},"opacity":{"type":"integer","minimum":65,"maximum":100},"highlight":{"type":"boolean"},"teacher":{"type":"boolean"},"endTime":{"type":"boolean"}}}},"required":["widgetId","patch"]}"""
    ) { callId, args, ctx ->
        val id = args.int("widgetId") ?: return@writeTool PlanResult.Invalid("Укажите widgetId")
        val existing = ctx.widgets.listWidgets().firstOrNull { it.widgetId == id }
            ?: return@writeTool PlanResult.Invalid("Виджет $id не найден")
        val p = args.obj("patch") ?: return@writeTool PlanResult.Invalid("Укажите объект patch")
        val dto = WidgetPatchDto(
            day = p.str("day"), theme = p.str("theme"), accent = p.str("accent"),
            opacity = p.int("opacity")?.coerceIn(65, 100), highlight = p.bool("highlight"),
            teacher = p.bool("teacher"), endTime = p.bool("endTime")
        )
        PlanResult.Ready(listOf(
            plannedAction(
                callId, "update_home_widget",
                "Обновить виджет #$id",
                "Оформление виджета рабочего стола",
                PendingOperation.UpdateWidget(id, dto),
                before = "${existing.day}, ${existing.theme}, ${existing.accent}, ${existing.opacity}%",
                after = "${dto.day ?: existing.day}, ${dto.theme ?: existing.theme}, ${dto.accent ?: existing.accent}, ${dto.opacity ?: existing.opacity}%"
            )
        ))
    },
    writeTool(
        name = "pin_home_widget",
        domain = ToolDomain.SCHEDULE_WEEK,
        description = "Запросить добавление виджета расписания («TODAY» или «TOMORROW») на рабочий стол Android.",
        schema = """{"type":"object","properties":{"day":{"type":"string","enum":["TODAY","TOMORROW"]}},"required":["day"]}"""
    ) { callId, args, _ ->
        val day = args.reqStr("day").uppercase()
        if (day !in setOf("TODAY", "TOMORROW")) return@writeTool PlanResult.Invalid("day должен быть TODAY или TOMORROW")
        PlanResult.Ready(listOf(
            plannedAction(
                callId, "pin_home_widget",
                "Добавить виджет «${if (day == "TODAY") "Сегодня" else "Завтра"}» на рабочий стол",
                "Android покажет системный диалог размещения.",
                PendingOperation.PinWidget(day),
                after = "Запрос размещения виджета",
                reversible = false
            )
        ))
    }
)
