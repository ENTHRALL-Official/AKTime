package ru.aktime.core.ai.tools

import java.time.LocalDate
import java.time.temporal.ChronoUnit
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
import ru.aktime.core.ai.long
import ru.aktime.core.ai.plannedAction
import ru.aktime.core.ai.readTool
import ru.aktime.core.ai.redactedJson
import ru.aktime.core.ai.reqStr
import ru.aktime.core.ai.str
import ru.aktime.core.ai.strList
import ru.aktime.core.ai.writeTool
import ru.aktime.core.model.Assignment
import ru.aktime.core.model.Note
import ru.aktime.core.model.latestMaterials
import ru.aktime.core.model.materialRoot
import ru.aktime.core.model.onDate
import ru.aktime.core.model.slots
import ru.aktime.core.study.isoDay
import ru.aktime.core.study.through

private val debtStages = listOf("Выполнить", "Исправить", "Жду проверки", "Защитить", "Принято")
private val examKinds = listOf("Экзамен", "Зачёт", "Консультация")
private val practiceTypes = listOf("Учебная", "Производственная", "Преддипломная")

private fun practicePeriodOk(start: LocalDate, end: LocalDate): Boolean =
    end >= start && !end.isAfter(start.plusYears(2))

private fun reviewInterval(previous: Int, grade: Int): Int = when (grade) {
    0 -> 1
    1 -> maxOf(2, previous / 2)
    else -> maxOf(4, previous * 2).coerceAtMost(365)
}

fun studyTools(): List<AiTool> = listOf(
    // ---- TASKS ----
    writeTool(
        name = "task_upsert",
        domain = ToolDomain.STUDY,
        description = "Создать (без id) или изменить задачу/задание (включая личные дела — subject необязателен). due в формате ГГГГ-ММ-ДД. Всегда вызывай при просьбе создать или добавить задачу (вместо suggest_navigation).",
        schema = """{"type":"object","properties":{"id":{"type":"integer"},"title":{"type":"string"},"subject":{"type":"string"},"notes":{"type":"string"},"due":{"type":"string","description":"Дата срока ГГГГ-ММ-ДД"},"done":{"type":"boolean"},"priority":{"type":"boolean"},"steps":{"type":"array","items":{"type":"string"}},"material":{"type":"string"}},"required":["title"]}"""
    ) { callId, args, ctx ->
        val id = args.long("id") ?: 0L
        val title = args.reqStr("title")
        val old = if (id > 0L) ctx.repo.tasks.first().firstOrNull { it.id == id } else null
        if (id > 0L && old == null) return@writeTool PlanResult.Invalid("Задание #$id не найдено")
        val due = args.str("due")?.takeIf(String::isNotBlank)?.also {
            runCatching { LocalDate.parse(it) }.getOrNull() ?: return@writeTool PlanResult.Invalid("due должен быть ГГГГ-ММ-ДД")
        }
        val task = Assignment(
            id = id,
            title = title,
            subject = args.str("subject") ?: old?.subject.orEmpty(),
            notes = args.str("notes") ?: old?.notes.orEmpty(),
            due = if (args.containsKey("due")) due else old?.due,
            done = args.bool("done") ?: old?.done ?: false,
            priority = args.bool("priority") ?: old?.priority ?: false,
            steps = args.strList("steps") ?: old?.steps.orEmpty(),
            checked = old?.checked.orEmpty(),
            material = args.str("material") ?: old?.material.orEmpty()
        )
        PlanResult.Ready(listOf(
            plannedAction(
                callId, "task_upsert",
                if (old == null) "Создать задание «$title»" else "Изменить задание «$title»",
                listOfNotNull(task.subject.takeIf(String::isNotBlank), task.due).joinToString(" · "),
                PendingOperation.UpsertTask(task),
                before = old?.let { "${it.title} (${it.due ?: "без срока"}, done=${it.done})" } ?: "Нет записи",
                after = "${task.title} (${task.due ?: "без срока"}, done=${task.done})"
            )
        ))
    },
    writeTool(
        name = "task_delete",
        domain = ToolDomain.STUDY,
        description = "Удалить учебное задание по id.",
        schema = """{"type":"object","properties":{"id":{"type":"integer"}},"required":["id"]}"""
    ) { callId, args, ctx ->
        val id = args.long("id") ?: return@writeTool PlanResult.Invalid("Укажите id задания")
        val existing = ctx.repo.tasks.first().firstOrNull { it.id == id }
            ?: return@writeTool PlanResult.Invalid("Задание #$id не найдено")
        PlanResult.Ready(listOf(
            plannedAction(
                callId, "task_delete",
                "Удалить задание «${existing.title}»",
                existing.subject,
                PendingOperation.DeleteTask(id),
                before = "${existing.title} (${existing.due ?: "без срока"})",
                after = "Удалено",
                risk = ActionRisk.HIGH_RISK
            )
        ))
    },

    // ---- CATCHUP ----
    readTool(
        name = "list_catchup_lessons",
        domain = ToolDomain.STUDY,
        description = "План пропущенных пар за период от 1 до 31 дня (не позже сегодняшнего дня).",
        schema = """{"type":"object","properties":{"from":{"type":"string"},"until":{"type":"string"},"subject":{"type":"string"}},"required":["from","until"]}"""
    ) { args, ctx ->
        val access = AiPrivacyPolicy.checkRead(ctx.profile, ctx.registry, "catchup", SensitiveCategory.NONE)
        if (access is AccessDecision.Redacted) return@readTool ToolResult(redactedJson(access), access.reason, "redacted")
        val from = args.isoDate("from") ?: return@readTool ToolResult("""{"error":"Invalid from"}""", "Неверная дата", "error")
        val until = args.isoDate("until") ?: return@readTool ToolResult("""{"error":"Invalid until"}""", "Неверная дата", "error")
        val dates = from.through(until, 32)
        if (dates.size !in 1..31 || dates.last() > ctx.today) {
            return@readTool ToolResult("""{"error":"Period must be 1..31 days and end <= today"}""", "Неверный период", "error")
        }
        val subjectFilter = args.str("subject")?.lowercase()
        val weeks = ctx.repo.weeks(ctx.profile.group, dates.first(), dates.last()).first()
        val saved = ctx.studentNotes(ctx.book.notes.first(), "catchup").associateBy { it.id }
        val json = buildJsonObject {
            putJsonArray("lessons") {
                dates.forEach { d ->
                    val slots = weeks.onDate(d)?.slots(d, ctx.profile.subgroup, d.toString() in ctx.profile.shortDays) ?: return@forEach
                    slots.forEach { s ->
                        s.courses.forEach { c ->
                            if (subjectFilter != null && !c.title.lowercase().contains(subjectFilter)) return@forEach
                            val id = "${ctx.profile.group}/$d/${s.number}/${c.title}"
                            val n = saved[id]
                            add(buildJsonObject {
                                put("id", id); put("date", d.toString()); put("number", s.number); put("subject", c.title)
                                put("done", n?.get("done") == "true"); put("held", n?.get("held").orEmpty())
                            })
                        }
                    }
                }
            }
        }.toString()
        ToolResult(json, "Пропущенные пары $from — $until", untrustedSource = "catchup")
    },
    writeTool(
        name = "catchup_mark_lesson",
        domain = ToolDomain.STUDY,
        description = "Отметить пропущенную пару разобранной/не разобранной или указать статус held (true/false/\"\").",
        schema = """{"type":"object","properties":{"date":{"type":"string"},"number":{"type":"integer"},"subject":{"type":"string"},"done":{"type":"boolean"},"held":{"type":"string","enum":["","true","false"]}},"required":["date","number","subject"]}"""
    ) { callId, args, ctx ->
        val date = args.isoDate("date") ?: return@writeTool PlanResult.Invalid("Укажите date")
        val number = args.int("number") ?: return@writeTool PlanResult.Invalid("Укажите number пары")
        val subject = args.reqStr("subject")
        val id = "${ctx.profile.group}/$date/$number/$subject"
        val existing = ctx.studentNotes(ctx.book.notes.first(), "catchup").firstOrNull { it.id == id }
        val base = existing ?: Note("catchup", id, subject, mapOf("group" to ctx.profile.group, "date" to date.toString(), "number" to number.toString()))
        val pairs = buildList {
            args.bool("done")?.let { add("done" to it.toString()) }
            args.str("held")?.let { add("held" to it) }
        }
        if (pairs.isEmpty()) return@writeTool PlanResult.Invalid("Укажите done или held")
        val next = base.change(*pairs.toTypedArray())
        PlanResult.Ready(listOf(
            plannedAction(
                callId, "catchup_mark_lesson",
                "Обновить пропуск «$subject» ($date)",
                pairs.joinToString { "${it.first}=${it.second}" },
                PendingOperation.PutNote(next),
                before = "done=${base["done"]}, held=${base["held"]}",
                after = "done=${next["done"]}, held=${next["held"]}"
            )
        ))
    },

    // ---- DEBTS ----
    readTool(
        name = "list_debts",
        domain = ToolDomain.STUDY,
        description = "Список долгов и пересдач.",
        schema = """{"type":"object","properties":{"state":{"type":"string"},"subject":{"type":"string"}}}"""
    ) { args, ctx ->
        val access = AiPrivacyPolicy.checkRead(ctx.profile, ctx.registry, "debts", SensitiveCategory.NONE)
        if (access is AccessDecision.Redacted) return@readTool ToolResult(redactedJson(access), access.reason, "redacted")
        val state = args.str("state")
        val subj = args.str("subject")?.lowercase()
        val rows = ctx.studentNotes(ctx.book.notes.first(), "debts").filter {
            (state == null || it["state"] == state) && (subj == null || it["subject"].lowercase().contains(subj))
        }
        val json = buildJsonObject {
            putJsonArray("debts") {
                rows.forEach { n ->
                    add(buildJsonObject {
                        put("id", n.id); put("title", n.title); put("subject", n["subject"])
                        put("teacher", n["teacher"]); put("state", n["state"]); put("date", n["date"])
                        put("taskId", n["task"]); put("history", n["history"])
                    })
                }
            }
        }.toString()
        ToolResult(json, "Долгов найдено: ${rows.size}", untrustedSource = "debts")
    },
    writeTool(
        name = "debt_upsert",
        domain = ToolDomain.STUDY,
        description = "Добавить или обновить этап долга/пересдачи.",
        schema = """{"type":"object","properties":{"id":{"type":"string"},"title":{"type":"string"},"subject":{"type":"string"},"teacher":{"type":"string"},"state":{"type":"string","enum":["Выполнить","Исправить","Жду проверки","Защитить","Принято"]},"date":{"type":"string"},"comment":{"type":"string"},"taskId":{"type":"string"}},"required":["title"]}"""
    ) { callId, args, ctx ->
        val id = args.str("id")?.takeIf(String::isNotBlank) ?: UUID.randomUUID().toString()
        val old = ctx.studentNotes(ctx.book.notes.first(), "debts").firstOrNull { it.id == id }
        val state = args.str("state") ?: old?.get("state")?.ifBlank { debtStages.first() } ?: debtStages.first()
        if (state !in debtStages) return@writeTool PlanResult.Invalid("Неизвестный этап: $state")
        val due = args.str("date")?.also { if (it.isNotBlank()) runCatching { LocalDate.parse(it) }.getOrNull() ?: return@writeTool PlanResult.Invalid("Неверная дата") }
        val title = args.reqStr("title")
        val comment = args.str("comment").orEmpty()
        val history = listOf(old?.get("history").orEmpty().trim(), "${ctx.today} · $state $comment".trim()).filter(String::isNotBlank).joinToString("\n")
        val note = Note(
            "debts", id, title,
            mapOf(
                "subject" to (args.str("subject") ?: old?.get("subject").orEmpty()),
                "teacher" to (args.str("teacher") ?: old?.get("teacher").orEmpty()),
                "state" to state,
                "date" to (due ?: old?.get("date").orEmpty()),
                "task" to (args.str("taskId") ?: old?.get("task").orEmpty()),
                "done" to (state == "Принято").toString(),
                "history" to history,
                "versions" to old?.get("versions").orEmpty()
            )
        )
        PlanResult.Ready(listOf(
            plannedAction(
                callId, "debt_upsert",
                if (old == null) "Добавить долг «$title»" else "Обновить долг «$title»",
                state,
                PendingOperation.PutNote(note),
                before = old?.let { "${it["state"]} (${it["date"].ifBlank { "без срока" }})" } ?: "Нет записи",
                after = "$state (${note["date"].ifBlank { "без срока" }})"
            )
        ))
    },
    writeTool(
        name = "debt_delete",
        domain = ToolDomain.STUDY,
        description = "Удалить запись долга.",
        schema = """{"type":"object","properties":{"id":{"type":"string"}},"required":["id"]}"""
    ) { callId, args, ctx ->
        val id = args.reqStr("id")
        val old = ctx.studentNotes(ctx.book.notes.first(), "debts").firstOrNull { it.id == id }
            ?: return@writeTool PlanResult.Invalid("Запись не найдена")
        PlanResult.Ready(listOf(
            plannedAction(callId, "debt_delete", "Удалить долг «${old.title}»", old["subject"], PendingOperation.DeleteNote("debts", id),
                before = old.title, after = "Удалено", risk = ActionRisk.HIGH_RISK)
        ))
    },

    // ---- EXAMS ----
    readTool(
        name = "list_exams",
        domain = ToolDomain.STUDY,
        description = "События сессии (экзамены, зачёты, консультации) и прогресс по вопросам."
    ) { _, ctx ->
        val access = AiPrivacyPolicy.checkRead(ctx.profile, ctx.registry, "exams", SensitiveCategory.NONE)
        if (access is AccessDecision.Redacted) return@readTool ToolResult(redactedJson(access), access.reason, "redacted")
        val items = ctx.studentNotes(ctx.book.notes.first(), "exams").sortedBy { it["date"] }
        val json = buildJsonObject {
            putJsonArray("exams") {
                items.forEach { n ->
                    val qs = n["questions"].lines().map(String::trim).filter(String::isNotBlank).distinct()
                    val known = qs.count { n["level/$it"] == "Знаю" }
                    add(buildJsonObject {
                        put("id", n.id); put("title", n.title); put("kind", n["kind"]); put("date", n["date"])
                        put("source", n["source"]); put("daysLeft", n["date"].isoDay()?.let { ChronoUnit.DAYS.between(ctx.today, it) } ?: 0)
                        put("totalQuestions", qs.size); put("knownQuestions", known)
                        putJsonArray("questions") {
                            qs.take(80).forEach { q ->
                                add(buildJsonObject { put("text", q); put("level", n["level/$q"]) })
                            }
                        }
                    })
                }
            }
        }.toString()
        ToolResult(json, "Событий сессии: ${items.size}", untrustedSource = "exams")
    },
    writeTool(
        name = "exam_upsert",
        domain = ToolDomain.STUDY,
        description = "Добавить или изменить экзамен/зачёт/консультацию.",
        schema = """{"type":"object","properties":{"id":{"type":"string"},"title":{"type":"string"},"kind":{"type":"string","enum":["Экзамен","Зачёт","Консультация"]},"date":{"type":"string"},"source":{"type":"string"},"questions":{"type":"array","items":{"type":"string"}}},"required":["title","date"]}"""
    ) { callId, args, ctx ->
        val id = args.str("id")?.takeIf(String::isNotBlank) ?: UUID.randomUUID().toString()
        val old = ctx.studentNotes(ctx.book.notes.first(), "exams").firstOrNull { it.id == id }
        val title = args.reqStr("title")
        val date = args.isoDate("date") ?: return@writeTool PlanResult.Invalid("Укажите date ГГГГ-ММ-ДД")
        val kind = args.str("kind") ?: old?.get("kind")?.ifBlank { "Экзамен" } ?: "Экзамен"
        if (kind !in examKinds) return@writeTool PlanResult.Invalid("kind должен быть Экзамен, Зачёт или Консультация")
        val qs = args.strList("questions")?.distinct()
        val fields = (old?.fields.orEmpty()) + buildMap {
            put("kind", kind)
            put("date", date.toString())
            put("source", args.str("source") ?: old?.get("source").orEmpty().ifBlank { "Личная запись" })
            if (qs != null) put("questions", qs.joinToString("\n"))
        }
        val note = Note("exams", id, title, fields)
        PlanResult.Ready(listOf(
            plannedAction(callId, "exam_upsert",
                if (old == null) "Добавить «$kind: $title»" else "Изменить «$title»",
                date.toString(), PendingOperation.PutNote(note),
                before = old?.let { "${it["kind"]} · ${it["date"]}" } ?: "Нет записи",
                after = "$kind · $date"
            )
        ))
    },
    writeTool(
        name = "exam_set_question_level",
        domain = ToolDomain.STUDY,
        description = "Отметить уровень знания вопроса в событии сессии (Учу / Знаю / пусто).",
        schema = """{"type":"object","properties":{"examId":{"type":"string"},"question":{"type":"string"},"level":{"type":"string","enum":["","Учу","Знаю"]}},"required":["examId","question","level"]}"""
    ) { callId, args, ctx ->
        val examId = args.reqStr("examId")
        val q = args.reqStr("question")
        val level = args.str("level").orEmpty()
        val old = ctx.studentNotes(ctx.book.notes.first(), "exams").firstOrNull { it.id == examId }
            ?: return@writeTool PlanResult.Invalid("Событие не найдено")
        val next = old.change("level/$q" to level)
        PlanResult.Ready(listOf(
            plannedAction(callId, "exam_set_question_level", "Оценка вопроса «${q.take(40)}»", old.title,
                PendingOperation.PutNote(next), before = old["level/$q"].ifBlank { "—" }, after = level.ifBlank { "—" })
        ))
    },
    writeTool(
        name = "exam_delete",
        domain = ToolDomain.STUDY,
        description = "Удалить событие сессии.",
        schema = """{"type":"object","properties":{"id":{"type":"string"}},"required":["id"]}"""
    ) { callId, args, ctx ->
        val id = args.reqStr("id")
        val old = ctx.studentNotes(ctx.book.notes.first(), "exams").firstOrNull { it.id == id }
            ?: return@writeTool PlanResult.Invalid("Событие не найдено")
        PlanResult.Ready(listOf(
            plannedAction(callId, "exam_delete", "Удалить «${old.title}»", old["date"],
                PendingOperation.DeleteNote("exams", id), before = old.title, after = "Удалено", risk = ActionRisk.HIGH_RISK)
        ))
    },

    // ---- REVIEW ----
    readTool(
        name = "list_review_cards",
        domain = ToolDomain.STUDY,
        description = "Карточки модуля «Повторение» и состояние очереди.",
        schema = """{"type":"object","properties":{"topic":{"type":"string"},"dueOnly":{"type":"boolean"}}}"""
    ) { args, ctx ->
        val access = AiPrivacyPolicy.checkRead(ctx.profile, ctx.registry, "review", SensitiveCategory.NONE)
        if (access is AccessDecision.Redacted) return@readTool ToolResult(redactedJson(access), access.reason, "redacted")
        val topic = args.str("topic")?.lowercase()
        val dueOnly = args.bool("dueOnly") ?: false
        val notes = ctx.book.notes.first()
        val state = ctx.studentNotes(notes, "reviewState").firstOrNull()
        val cards = ctx.studentNotes(notes, "review").filter { c ->
            (topic == null || c["topic"].lowercase().contains(topic)) &&
                (!dueOnly || (c["last"] != ctx.today.toString() && c["date"] <= ctx.today.toString()))
        }
        val json = buildJsonObject {
            put("cram", state?.get("cram") == "1")
            put("pause", state?.get("pause") == "1")
            putJsonArray("cards") {
                cards.take(60).forEach { c ->
                    add(buildJsonObject {
                        put("id", c.id); put("title", c.title); put("topic", c["topic"])
                        put("answer", c["answer"].take(400)); put("date", c["date"]); put("step", c["step"])
                    })
                }
            }
        }.toString()
        ToolResult(json, "Карточек повторения: ${cards.size}", untrustedSource = "review")
    },
    writeTool(
        name = "review_upsert_card",
        domain = ToolDomain.STUDY,
        description = "Создать или изменить карточку повторения.",
        schema = """{"type":"object","properties":{"id":{"type":"string"},"topic":{"type":"string"},"question":{"type":"string"},"answer":{"type":"string"}},"required":["question","answer"]}"""
    ) { callId, args, ctx ->
        val id = args.str("id")?.takeIf(String::isNotBlank) ?: UUID.randomUUID().toString()
        val old = ctx.studentNotes(ctx.book.notes.first(), "review").firstOrNull { it.id == id }
        val q = args.reqStr("question")
        val a = args.reqStr("answer")
        val note = Note("review", id, q, (old?.fields.orEmpty()) + mapOf(
            "topic" to (args.str("topic") ?: old?.get("topic").orEmpty()),
            "answer" to a,
            "date" to (old?.get("date")?.ifBlank { ctx.today.toString() } ?: ctx.today.toString())
        ))
        PlanResult.Ready(listOf(
            plannedAction(callId, "review_upsert_card",
                if (old == null) "Добавить карточку «${q.take(40)}»" else "Изменить карточку «${q.take(40)}»",
                note["topic"], PendingOperation.PutNote(note),
                before = old?.title ?: "Нет записи", after = q
            )
        ))
    },
    writeTool(
        name = "review_grade_card",
        domain = ToolDomain.STUDY,
        description = "Оценить карточку повторения (0=Не помню, 1=Трудно, 2=Знаю).",
        schema = """{"type":"object","properties":{"id":{"type":"string"},"grade":{"type":"integer","enum":[0,1,2]}},"required":["id","grade"]}"""
    ) { callId, args, ctx ->
        val id = args.reqStr("id")
        val grade = args.int("grade") ?: return@writeTool PlanResult.Invalid("grade: 0, 1 или 2")
        if (grade !in 0..2) return@writeTool PlanResult.Invalid("grade должен быть 0, 1 или 2")
        val old = ctx.studentNotes(ctx.book.notes.first(), "review").firstOrNull { it.id == id }
            ?: return@writeTool PlanResult.Invalid("Карточка не найдена")
        val step = reviewInterval(old["step"].toIntOrNull() ?: 1, grade)
        val retry = if (grade == 0) ctx.now.plusMinutes(10).withSecond(0).withNano(0).toString() else ""
        val next = old.change("again" to retry, "step" to step.toString(),
            "last" to ctx.today.toString(), "date" to ctx.today.plusDays(step.toLong()).toString())
        PlanResult.Ready(listOf(
            plannedAction(callId, "review_grade_card", "Оценить «${old.title.take(40)}»",
                listOf("Не помню", "Трудно", "Знаю")[grade], PendingOperation.PutNote(next),
                before = old["date"], after = next["date"])
        ))
    },
    writeTool(
        name = "review_set_state",
        domain = ToolDomain.STUDY,
        description = "Включить/выключить режим cram (перед контрольной) или паузу в «Повторении».",
        schema = """{"type":"object","properties":{"cram":{"type":"boolean"},"pause":{"type":"boolean"}}}"""
    ) { callId, args, ctx ->
        val old = ctx.studentNotes(ctx.book.notes.first(), "reviewState").firstOrNull()
            ?: Note("reviewState", "main", "Сессия")
        val next = old.change(
            "cram" to if (args.bool("cram") ?: (old["cram"] == "1")) "1" else "0",
            "pause" to if (args.bool("pause") ?: (old["pause"] == "1")) "1" else "0"
        )
        PlanResult.Ready(listOf(
            plannedAction(callId, "review_set_state", "Режим повторения", "cram/pause",
                PendingOperation.PutNote(next),
                before = "cram=${old["cram"]}, pause=${old["pause"]}",
                after = "cram=${next["cram"]}, pause=${next["pause"]}")
        ))
    },
    writeTool(
        name = "review_delete_card",
        domain = ToolDomain.STUDY,
        description = "Удалить карточку повторения.",
        schema = """{"type":"object","properties":{"id":{"type":"string"}},"required":["id"]}"""
    ) { callId, args, ctx ->
        val id = args.reqStr("id")
        val old = ctx.studentNotes(ctx.book.notes.first(), "review").firstOrNull { it.id == id }
            ?: return@writeTool PlanResult.Invalid("Карточка не найдена")
        PlanResult.Ready(listOf(
            plannedAction(callId, "review_delete_card", "Удалить карточку «${old.title.take(40)}»", "",
                PendingOperation.DeleteNote("review", id), before = old.title, after = "Удалено", risk = ActionRisk.HIGH_RISK)
        ))
    },

    // ---- PRACTICE & DIARY ----
    readTool(
        name = "list_practices",
        domain = ToolDomain.STUDY,
        description = "Список практик и записей дневника (личные замечания и контакты защищены настройкой приватности)."
    ) { _, ctx ->
        val notes = ctx.book.notes.first()
        val practices = ctx.studentNotes(notes, "practice")
        val access = AiPrivacyPolicy.checkRead(ctx.profile, ctx.registry, "practice", SensitiveCategory.PERSONAL_RECORDS)
        if (access is AccessDecision.Redacted) {
            return@readTool ToolResult(redactedJson(access, practices.size), access.reason, "redacted")
        }
        val diary = ctx.studentNotes(notes, "diary")
        val json = buildJsonObject {
            putJsonArray("practices") {
                practices.forEach { p ->
                    val rows = diary.filter { it["practice"] == p.id }
                    add(buildJsonObject {
                        put("id", p.id); put("title", p.title); put("type", p["type"])
                        put("start", p["start"]); put("end", p["end"]); put("mentor", p["mentor"])
                        put("totalMinutes", rows.sumOf { it["minutes"].toIntOrNull() ?: 0 })
                        put("unsignedCount", rows.count { it["signed"] != "true" })
                        putJsonArray("diary") {
                            rows.sortedByDescending { it["date"] }.take(30).forEach { r ->
                                add(buildJsonObject {
                                    put("id", r.id); put("date", r["date"]); put("title", r.title)
                                    put("minutes", r["minutes"]); put("signed", r["signed"] == "true")
                                    put("remark", r["remark"])
                                })
                            }
                        }
                    })
                }
            }
        }.toString()
        ToolResult(json, "Практик: ${practices.size}", untrustedSource = "practice")
    },
    writeTool(
        name = "practice_upsert",
        domain = ToolDomain.STUDY,
        description = "Добавить или изменить практику.",
        schema = """{"type":"object","properties":{"id":{"type":"string"},"organization":{"type":"string"},"type":{"type":"string","enum":["Учебная","Производственная","Преддипломная"]},"start":{"type":"string"},"end":{"type":"string"},"mentor":{"type":"string"},"contact":{"type":"string"},"notes":{"type":"string"}},"required":["organization","start","end"]}"""
    ) { callId, args, ctx ->
        val start = args.isoDate("start") ?: return@writeTool PlanResult.Invalid("Укажите start")
        val end = args.isoDate("end") ?: return@writeTool PlanResult.Invalid("Укажите end")
        if (!practicePeriodOk(start, end)) return@writeTool PlanResult.Invalid("Период практики должен быть от 1 дня до 2 лет")
        val type = args.str("type") ?: practiceTypes.first()
        if (type !in practiceTypes) return@writeTool PlanResult.Invalid("Неверный вид практики")
        val id = args.str("id")?.takeIf(String::isNotBlank) ?: UUID.randomUUID().toString()
        val old = ctx.studentNotes(ctx.book.notes.first(), "practice").firstOrNull { it.id == id }
        val org = args.reqStr("organization")
        val note = Note("practice", id, org, (old?.fields.orEmpty()) + mapOf(
            "type" to type, "start" to start.toString(), "end" to end.toString(),
            "mentor" to (args.str("mentor") ?: old?.get("mentor").orEmpty()),
            "contact" to (args.str("contact") ?: old?.get("contact").orEmpty()),
            "notes" to (args.str("notes") ?: old?.get("notes").orEmpty())
        ))
        PlanResult.Ready(listOf(
            plannedAction(callId, "practice_upsert",
                if (old == null) "Добавить практику «$org»" else "Изменить практику «$org»",
                "$type · $start — $end", PendingOperation.PutNote(note),
                before = old?.title ?: "Нет записи", after = "$org ($start — $end)"
            )
        ))
    },
    writeTool(
        name = "diary_upsert",
        domain = ToolDomain.STUDY,
        description = "Добавить или изменить запись в дневнике практики.",
        schema = """{"type":"object","properties":{"id":{"type":"string"},"practiceId":{"type":"string"},"date":{"type":"string"},"work":{"type":"string"},"minutes":{"type":"integer","minimum":1,"maximum":1440},"remark":{"type":"string"},"signed":{"type":"boolean"}},"required":["practiceId","date","work","minutes"]}"""
    ) { callId, args, ctx ->
        val practiceId = args.reqStr("practiceId")
        val practice = ctx.studentNotes(ctx.book.notes.first(), "practice").firstOrNull { it.id == practiceId }
            ?: return@writeTool PlanResult.Invalid("Практика не найдена")
        val date = args.isoDate("date") ?: return@writeTool PlanResult.Invalid("Укажите date")
        val start = practice["start"].isoDay()
        val end = practice["end"].isoDay()
        if (start == null || end == null || date !in start..end || date > ctx.today) {
            return@writeTool PlanResult.Invalid("Дата должна быть внутри периода практики и не позже сегодня")
        }
        val minutes = args.int("minutes") ?: return@writeTool PlanResult.Invalid("Укажите minutes")
        if (minutes !in 1..1440) return@writeTool PlanResult.Invalid("minutes должно быть от 1 до 1440")
        val id = args.str("id")?.takeIf(String::isNotBlank) ?: UUID.randomUUID().toString()
        val old = ctx.studentNotes(ctx.book.notes.first(), "diary").firstOrNull { it.id == id }
        val work = args.reqStr("work")
        val note = Note("diary", id, work, (old?.fields.orEmpty()) + mapOf(
            "practice" to practiceId, "date" to date.toString(), "minutes" to minutes.toString(),
            "remark" to (args.str("remark") ?: old?.get("remark").orEmpty()),
            "signed" to (args.bool("signed") ?: (old?.get("signed") == "true")).toString()
        ))
        PlanResult.Ready(listOf(
            plannedAction(callId, "diary_upsert", "Запись дневника · $date", work,
                PendingOperation.PutNote(note), before = old?.title ?: "Нет записи", after = "$work · $minutes мин")
        ))
    },
    writeTool(
        name = "practice_set_checklist",
        domain = ToolDomain.STUDY,
        description = "Отметить пункт комплекта документов практики.",
        schema = """{"type":"object","properties":{"practiceId":{"type":"string"},"label":{"type":"string"},"checked":{"type":"boolean"}},"required":["practiceId","label","checked"]}"""
    ) { callId, args, ctx ->
        val pId = args.reqStr("practiceId")
        val label = args.reqStr("label")
        val checked = args.bool("checked") ?: return@writeTool PlanResult.Invalid("Укажите checked")
        val old = ctx.studentNotes(ctx.book.notes.first(), "practice").firstOrNull { it.id == pId }
            ?: return@writeTool PlanResult.Invalid("Практика не найдена")
        val next = old.change("ready:$label" to checked.toString())
        PlanResult.Ready(listOf(
            plannedAction(callId, "practice_set_checklist", "Комплект практики: $label", old.title,
                PendingOperation.PutNote(next), before = old["ready:$label"].ifBlank { "false" }, after = checked.toString())
        ))
    },

    // ---- MATERIALS ----
    readTool(
        name = "list_materials",
        domain = ToolDomain.STUDY,
        description = "Список учебных материалов (тексты конспектов защищены настройкой ai.allowMaterialsText).",
        schema = """{"type":"object","properties":{"subject":{"type":"string"},"query":{"type":"string"},"favoriteOnly":{"type":"boolean"}}}"""
    ) { args, ctx ->
        val notes = ctx.studentNotes(ctx.book.notes.first(), "materials").latestMaterials()
        val subject = args.str("subject")?.lowercase()
        val q = args.str("query")?.lowercase()
        val favOnly = args.bool("favoriteOnly") ?: false
        val textAccess = AiPrivacyPolicy.checkRead(ctx.profile, ctx.registry, "materials", SensitiveCategory.MATERIALS_TEXT)
        val filtered = notes.filter { n ->
            (!favOnly || n["star"] == "true") &&
                (subject == null || n["subject"].lowercase().contains(subject)) &&
                (q == null || listOf(n.title, n["subject"], if (textAccess is AccessDecision.Allowed) n["text"] else "").any { it.lowercase().contains(q) })
        }
        val json = buildJsonObject {
            put("textIncluded", textAccess is AccessDecision.Allowed)
            if (textAccess is AccessDecision.Redacted) {
                put("redactionReason", textAccess.reason)
                put("unlockSetting", textAccess.unlockSetting)
            }
            putJsonArray("materials") {
                filtered.take(40).forEach { n ->
                    add(buildJsonObject {
                        put("id", n.id); put("root", n.materialRoot()); put("title", n.title)
                        put("subject", n["subject"]); put("date", n["date"]); put("slot", n["slot"])
                        put("favorite", n["star"] == "true"); put("url", n["url"])
                        put("hasFile", n["file"].isNotBlank())
                        if (textAccess is AccessDecision.Allowed) put("text", n["text"].take(2000))
                    })
                }
            }
        }.toString()
        ToolResult(json, "Материалов: ${filtered.size}", if (textAccess is AccessDecision.Redacted) "redacted" else "ok", untrustedSource = "materials")
    },
    writeTool(
        name = "material_upsert",
        domain = ToolDomain.STUDY,
        description = "Создать материал или новую версию существующего материала (rootId).",
        schema = """{"type":"object","properties":{"rootId":{"type":"string"},"title":{"type":"string"},"subject":{"type":"string"},"text":{"type":"string"},"url":{"type":"string"},"date":{"type":"string"},"slot":{"type":"integer"},"favorite":{"type":"boolean"}},"required":["title"]}"""
    ) { callId, args, ctx ->
        val title = args.reqStr("title")
        val url = args.str("url").orEmpty()
        if (url.isNotBlank() && !url.startsWith("https://")) {
            return@writeTool PlanResult.Invalid("Ссылка материала должна начинаться с https://")
        }
        val newId = UUID.randomUUID().toString()
        val rootId = args.str("rootId")?.takeIf(String::isNotBlank) ?: newId
        val note = Note("materials", newId, title, mapOf(
            "subject" to args.str("subject").orEmpty(),
            "text" to args.str("text").orEmpty().take(250_000),
            "url" to url,
            "date" to (args.str("date").orEmpty()),
            "slot" to (args.int("slot")?.toString().orEmpty()),
            "star" to (args.bool("favorite") ?: false).toString(),
            "root" to rootId,
            "previous" to if (rootId == newId) "" else rootId
        ))
        PlanResult.Ready(listOf(
            plannedAction(callId, "material_upsert", "Сохранить материал «$title»", note["subject"],
                PendingOperation.PutNote(note), before = if (rootId == newId) "Новый материал" else "Новая версия", after = title)
        ))
    },
    writeTool(
        name = "material_delete",
        domain = ToolDomain.STUDY,
        description = "Удалить запись материала по id.",
        schema = """{"type":"object","properties":{"id":{"type":"string"}},"required":["id"]}"""
    ) { callId, args, ctx ->
        val id = args.reqStr("id")
        val old = ctx.studentNotes(ctx.book.notes.first(), "materials").firstOrNull { it.id == id }
            ?: return@writeTool PlanResult.Invalid("Материал не найден")
        PlanResult.Ready(listOf(
            plannedAction(callId, "material_delete", "Удалить материал «${old.title}»", old["subject"],
                PendingOperation.DeleteNote("materials", id), before = old.title, after = "Удалено", risk = ActionRisk.HIGH_RISK)
        ))
    },

    // ---- READER ----
    readTool(
        name = "list_reader_history",
        domain = ToolDomain.STUDY,
        description = "История модуля «Чтение и озвучка» (текст защищён настройкой ai.allowPersonalRecords)."
    ) { _, ctx ->
        val rows = ctx.studentNotes(ctx.book.notes.first(), "reader")
        val access = AiPrivacyPolicy.checkRead(ctx.profile, ctx.registry, "reader", SensitiveCategory.PERSONAL_RECORDS)
        if (access is AccessDecision.Redacted) {
            return@readTool ToolResult(redactedJson(access, rows.size), access.reason, "redacted")
        }
        val json = buildJsonObject {
            putJsonArray("items") {
                rows.take(30).forEach { r ->
                    add(buildJsonObject {
                        put("id", r.id); put("title", r.title); put("line", r["line"])
                        put("textPreview", r["text"].take(400))
                    })
                }
            }
        }.toString()
        ToolResult(json, "Записей чтения: ${rows.size}", untrustedSource = "reader")
    },
    writeTool(
        name = "reader_delete_item",
        domain = ToolDomain.STUDY,
        description = "Удалить запись из истории чтения.",
        schema = """{"type":"object","properties":{"id":{"type":"string"}},"required":["id"]}"""
    ) { callId, args, ctx ->
        val id = args.reqStr("id")
        val old = ctx.studentNotes(ctx.book.notes.first(), "reader").firstOrNull { it.id == id }
            ?: return@writeTool PlanResult.Invalid("Запись не найдена")
        PlanResult.Ready(listOf(
            plannedAction(callId, "reader_delete_item", "Удалить из истории чтения «${old.title}»", "",
                PendingOperation.DeleteNote("reader", id), before = old.title, after = "Удалено", risk = ActionRisk.HIGH_RISK)
        ))
    }
)
