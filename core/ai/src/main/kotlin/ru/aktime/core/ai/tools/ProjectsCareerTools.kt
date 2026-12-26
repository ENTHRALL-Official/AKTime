package ru.aktime.core.ai.tools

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
import ru.aktime.core.ai.isoDate
import ru.aktime.core.ai.plannedAction
import ru.aktime.core.ai.readTool
import ru.aktime.core.ai.redactedJson
import ru.aktime.core.ai.reqStr
import ru.aktime.core.ai.str
import ru.aktime.core.ai.writeTool
import ru.aktime.core.model.Note

private val thesisChecklist = listOf("Тема утверждена", "План согласован", "Текст проверен", "Источники оформлены", "Презентация готова", "Защита")
private val projectKinds = listOf("Курсовая работа", "Курсовой проект", "Дипломный проект")
private val jobStages = listOf("Планирую", "Отправил", "Собеседование", "Предложение", "Отказ")

fun projectsCareerTools(): List<AiTool> = listOf(
    // ---- THESIS ----
    readTool(
        name = "list_thesis_projects",
        domain = ToolDomain.PROJECTS_CAREER,
        description = "Список курсовых и дипломных проектов, этапы и замечания (текст/замечания защищены приватностью)."
    ) { _, ctx ->
        val notes = ctx.book.notes.first()
        val projects = ctx.studentNotes(notes, "thesis")
        val access = AiPrivacyPolicy.checkRead(ctx.profile, ctx.registry, "thesis", SensitiveCategory.PERSONAL_RECORDS)
        if (access is AccessDecision.Redacted) {
            return@readTool ToolResult(redactedJson(access, projects.size), access.reason, "redacted")
        }
        val comments = ctx.studentNotes(notes, "comments")
        val versions = ctx.studentNotes(notes, "versions")
        val json = buildJsonObject {
            putJsonArray("projects") {
                projects.forEach { p ->
                    val pc = comments.filter { it["parent"] == p.id }
                    val pv = versions.filter { it["parent"] == p.id }
                    add(buildJsonObject {
                        put("id", p.id); put("title", p.title); put("kind", p["kind"]); put("goal", p["goal"])
                        put("meetingDate", p["date"]); put("meeting", p["meeting"])
                        put("textPreview", p["text"].take(800)); put("sources", p["sources"].take(400))
                        putJsonArray("milestones") {
                            thesisChecklist.forEach { s -> add(buildJsonObject { put("step", s); put("done", p[s] == "1") }) }
                        }
                        put("versionsCount", pv.size)
                        putJsonArray("comments") {
                            pc.forEach { c ->
                                add(buildJsonObject {
                                    put("id", c.id); put("title", c.title); put("section", c["section"])
                                    put("done", c["done"] == "true"); put("fixedIn", c["fixedIn"])
                                })
                            }
                        }
                    })
                }
            }
        }.toString()
        ToolResult(json, "Проектов: ${projects.size}", untrustedSource = "thesis")
    },
    writeTool(
        name = "thesis_upsert",
        domain = ToolDomain.PROJECTS_CAREER,
        description = "Создать или изменить тему курсовой/диплома.",
        schema = """{"type":"object","properties":{"id":{"type":"string"},"title":{"type":"string"},"kind":{"type":"string","enum":["Курсовая работа","Курсовой проект","Дипломный проект"]},"goal":{"type":"string"},"meetingDate":{"type":"string"},"meeting":{"type":"string"}},"required":["title"]}"""
    ) { callId, args, ctx ->
        val id = args.str("id")?.takeIf(String::isNotBlank) ?: UUID.randomUUID().toString()
        val old = ctx.studentNotes(ctx.book.notes.first(), "thesis").firstOrNull { it.id == id }
        val kind = args.str("kind") ?: old?.get("kind")?.ifBlank { projectKinds.first() } ?: projectKinds.first()
        if (kind !in projectKinds) return@writeTool PlanResult.Invalid("Неверный вид проекта")
        val title = args.reqStr("title")
        val meetingDate = args.isoDate("meetingDate")?.toString() ?: old?.get("date").orEmpty()
        val note = Note("thesis", id, title, (old?.fields.orEmpty()) + mapOf(
            "kind" to kind,
            "goal" to (args.str("goal") ?: old?.get("goal").orEmpty()),
            "date" to meetingDate,
            "meeting" to (args.str("meeting") ?: old?.get("meeting").orEmpty())
        ))
        PlanResult.Ready(listOf(
            plannedAction(callId, "thesis_upsert",
                if (old == null) "Создать проект «$title»" else "Изменить проект «$title»",
                kind, PendingOperation.PutNote(note),
                before = old?.title ?: "Нет записи", after = "$kind · $title"
            )
        ))
    },
    writeTool(
        name = "thesis_set_milestone",
        domain = ToolDomain.PROJECTS_CAREER,
        description = "Отметить этап курсовой/диплома выполненным или нет.",
        schema = """{"type":"object","properties":{"projectId":{"type":"string"},"step":{"type":"string","enum":["Тема утверждена","План согласован","Текст проверен","Источники оформлены","Презентация готова","Защита"]},"done":{"type":"boolean"}},"required":["projectId","step","done"]}"""
    ) { callId, args, ctx ->
        val pid = args.reqStr("projectId")
        val step = args.reqStr("step")
        val done = args.bool("done") ?: return@writeTool PlanResult.Invalid("Укажите done")
        if (step !in thesisChecklist) return@writeTool PlanResult.Invalid("Неизвестный этап")
        val old = ctx.studentNotes(ctx.book.notes.first(), "thesis").firstOrNull { it.id == pid }
            ?: return@writeTool PlanResult.Invalid("Проект не найден")
        val next = old.change(step to if (done) "1" else "0")
        PlanResult.Ready(listOf(
            plannedAction(callId, "thesis_set_milestone", "Этап «$step»", old.title,
                PendingOperation.PutNote(next), before = if (old[step] == "1") "Готово" else "Не готово",
                after = if (done) "Готово" else "Не готово")
        ))
    },
    writeTool(
        name = "thesis_comment_upsert",
        domain = ToolDomain.PROJECTS_CAREER,
        description = "Добавить замечание к проекту или отметить существующее исправленным.",
        schema = """{"type":"object","properties":{"commentId":{"type":"string"},"projectId":{"type":"string"},"section":{"type":"string"},"comment":{"type":"string"},"done":{"type":"boolean"}}}"""
    ) { callId, args, ctx ->
        val notes = ctx.book.notes.first()
        val cid = args.str("commentId")
        if (cid != null) {
            val old = ctx.studentNotes(notes, "comments").firstOrNull { it.id == cid }
                ?: return@writeTool PlanResult.Invalid("Замечание не найдено")
            val done = args.bool("done") ?: true
            val next = old.change("done" to done.toString())
            PlanResult.Ready(listOf(
                plannedAction(callId, "thesis_comment_upsert", "Статус замечания «${old.title.take(40)}»", "",
                    PendingOperation.PutNote(next), before = old["done"], after = done.toString())
            ))
        } else {
            val pid = args.reqStr("projectId")
            ctx.studentNotes(notes, "thesis").firstOrNull { it.id == pid }
                ?: return@writeTool PlanResult.Invalid("Проект не найден")
            val section = args.str("section").orEmpty()
            val comment = args.reqStr("comment")
            val title = listOf(section, comment).filter(String::isNotBlank).joinToString(" · ")
            val note = Note("comments", UUID.randomUUID().toString(), title, mapOf("parent" to pid, "section" to section, "done" to "false"))
            PlanResult.Ready(listOf(
                plannedAction(callId, "thesis_comment_upsert", "Добавить замечание", title,
                    PendingOperation.PutNote(note), before = "Нет", after = title)
            ))
        }
    },
    writeTool(
        name = "thesis_delete",
        domain = ToolDomain.PROJECTS_CAREER,
        description = "Удалить проект курсовой/диплома.",
        schema = """{"type":"object","properties":{"id":{"type":"string"}},"required":["id"]}"""
    ) { callId, args, ctx ->
        val id = args.reqStr("id")
        val old = ctx.studentNotes(ctx.book.notes.first(), "thesis").firstOrNull { it.id == id }
            ?: return@writeTool PlanResult.Invalid("Проект не найден")
        PlanResult.Ready(listOf(
            plannedAction(callId, "thesis_delete", "Удалить проект «${old.title}»", old["kind"],
                PendingOperation.DeleteNote("thesis", id), before = old.title, after = "Удалено", risk = ActionRisk.HIGH_RISK)
        ))
    },

    // ---- CAREER ----
    readTool(
        name = "list_career_data",
        domain = ToolDomain.PROJECTS_CAREER,
        description = "Портфолио и вакансии модуля «Первая работа» (защищено ai.allowCareer)."
    ) { _, ctx ->
        val notes = ctx.book.notes.first()
        val portfolio = ctx.studentNotes(notes, "career")
        val jobs = ctx.studentNotes(notes, "jobs")
        val access = AiPrivacyPolicy.checkRead(ctx.profile, ctx.registry, "career", SensitiveCategory.CAREER)
        if (access is AccessDecision.Redacted) {
            return@readTool ToolResult(redactedJson(access, portfolio.size + jobs.size), access.reason, "redacted")
        }
        val json = buildJsonObject {
            putJsonArray("portfolio") {
                portfolio.forEach { n ->
                    add(buildJsonObject {
                        put("id", n.id); put("title", n.title); put("problem", n["problem"])
                        put("role", n["role"]); put("result", n["result"]); put("skills", n["skills"])
                        put("publicInResume", n["public"] == "1")
                    })
                }
            }
            putJsonArray("jobs") {
                jobs.forEach { j ->
                    add(buildJsonObject {
                        put("id", j.id); put("title", j.title); put("company", j["company"])
                        put("stage", j["stage"]); put("active", j["active"] == "1"); put("text", j["text"].take(600))
                    })
                }
            }
        }.toString()
        ToolResult(json, "Портфолио: ${portfolio.size}, вакансий: ${jobs.size}", untrustedSource = "career")
    },
    writeTool(
        name = "portfolio_upsert",
        domain = ToolDomain.PROJECTS_CAREER,
        description = "Добавить или изменить пример работы в портфолио.",
        schema = """{"type":"object","properties":{"id":{"type":"string"},"title":{"type":"string"},"problem":{"type":"string"},"role":{"type":"string"},"result":{"type":"string"},"skills":{"type":"string"},"publicInResume":{"type":"boolean"}},"required":["title"]}"""
    ) { callId, args, ctx ->
        val id = args.str("id")?.takeIf(String::isNotBlank) ?: UUID.randomUUID().toString()
        val old = ctx.studentNotes(ctx.book.notes.first(), "career").firstOrNull { it.id == id }
        val title = args.reqStr("title")
        val pub = args.bool("publicInResume") ?: (old?.get("public") == "1")
        val note = Note("career", id, title, (old?.fields.orEmpty()) + mapOf(
            "problem" to (args.str("problem") ?: old?.get("problem").orEmpty()),
            "role" to (args.str("role") ?: old?.get("role").orEmpty()),
            "result" to (args.str("result") ?: old?.get("result").orEmpty()),
            "skills" to (args.str("skills") ?: old?.get("skills").orEmpty()),
            "public" to if (pub) "1" else "0"
        ))
        PlanResult.Ready(listOf(
            plannedAction(callId, "portfolio_upsert",
                if (old == null) "Добавить пример «$title»" else "Обновить пример «$title»",
                if (pub) "Включён в резюме PDF" else "Черновик",
                PendingOperation.PutNote(note), before = old?.title ?: "Нет записи", after = title
            )
        ))
    },
    writeTool(
        name = "job_upsert",
        domain = ToolDomain.PROJECTS_CAREER,
        description = "Добавить или изменить вакансию и этап отклика.",
        schema = """{"type":"object","properties":{"id":{"type":"string"},"title":{"type":"string"},"company":{"type":"string"},"text":{"type":"string"},"stage":{"type":"string","enum":["Планирую","Отправил","Собеседование","Предложение","Отказ"]},"active":{"type":"boolean"}},"required":["title"]}"""
    ) { callId, args, ctx ->
        val notes = ctx.book.notes.first()
        val id = args.str("id")?.takeIf(String::isNotBlank) ?: UUID.randomUUID().toString()
        val old = ctx.studentNotes(notes, "jobs").firstOrNull { it.id == id }
        val stage = args.str("stage") ?: old?.get("stage")?.ifBlank { jobStages.first() } ?: jobStages.first()
        if (stage !in jobStages) return@writeTool PlanResult.Invalid("Неверный этап отклика")
        val makeActive = args.bool("active") ?: (old == null)
        val title = args.reqStr("title")
        val note = Note("jobs", id, title, (old?.fields.orEmpty()) + mapOf(
            "company" to (args.str("company") ?: old?.get("company").orEmpty()),
            "text" to (args.str("text") ?: old?.get("text").orEmpty()),
            "stage" to stage,
            "active" to if (makeActive) "1" else "0"
        ))
        val batch = if (makeActive) {
            ctx.studentNotes(notes, "jobs").filter { it.id != id && it["active"] == "1" }.map { it.change("active" to "0") } + note
        } else listOf(note)
        PlanResult.Ready(listOf(
            plannedAction(callId, "job_upsert",
                if (old == null) "Добавить вакансию «$title»" else "Обновить вакансию «$title»",
                stage, PendingOperation.PutNotes(batch),
                before = old?.let { "${it.title} · ${it["stage"]}" } ?: "Нет записи",
                after = "$title · $stage"
            )
        ))
    },
    writeTool(
        name = "career_delete",
        domain = ToolDomain.PROJECTS_CAREER,
        description = "Удалить пример портфолио или вакансию.",
        schema = """{"type":"object","properties":{"module":{"type":"string","enum":["career","jobs"]},"id":{"type":"string"}},"required":["module","id"]}"""
    ) { callId, args, ctx ->
        val mod = args.reqStr("module")
        if (mod !in setOf("career", "jobs")) return@writeTool PlanResult.Invalid("module: career или jobs")
        val id = args.reqStr("id")
        val old = ctx.studentNotes(ctx.book.notes.first(), mod).firstOrNull { it.id == id }
            ?: return@writeTool PlanResult.Invalid("Запись не найдена")
        PlanResult.Ready(listOf(
            plannedAction(callId, "career_delete", "Удалить «${old.title}»", mod,
                PendingOperation.DeleteNote(mod, id), before = old.title, after = "Удалено", risk = ActionRisk.HIGH_RISK)
        ))
    }
)
