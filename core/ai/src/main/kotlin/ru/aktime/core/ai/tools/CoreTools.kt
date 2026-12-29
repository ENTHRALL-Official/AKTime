package ru.aktime.core.ai.tools

import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import ru.aktime.core.ai.AiTool
import ru.aktime.core.ai.NavSuggestion
import ru.aktime.core.ai.PROPOSE_ACTIONS_TOOL
import ru.aktime.core.ai.ToolDomain
import ru.aktime.core.ai.ToolKind
import ru.aktime.core.ai.ToolResult
import ru.aktime.core.ai.ToolSpec
import ru.aktime.core.ai.bool
import ru.aktime.core.ai.isoDate
import ru.aktime.core.ai.readTool
import ru.aktime.core.ai.reqStr
import ru.aktime.core.ai.str
import ru.aktime.core.ai.strList
import ru.aktime.core.guide.GuideSearch
import ru.aktime.core.guide.guideTopics
import ru.aktime.core.model.Assignment
import ru.aktime.core.model.monday
import ru.aktime.core.model.onDate
import ru.aktime.core.model.ordered
import ru.aktime.core.model.slots
import ru.aktime.core.model.upcoming
import ru.aktime.core.navigation.ModuleFeature
import ru.aktime.core.preferences.Choice
import ru.aktime.core.preferences.Flag
import ru.aktime.core.preferences.Hidden
import ru.aktime.core.preferences.NumberOption
import ru.aktime.core.preferences.Opt
import ru.aktime.core.preferences.Order
import ru.aktime.core.study.through
import java.time.LocalDate
import java.util.UUID

fun coreTools(): List<AiTool> = listOf(
    object : AiTool {
        override val spec = ToolSpec(
            name = "list_tool_domains",
            domain = ToolDomain.CORE,
            kind = ToolKind.META,
            description = "Список доменов инструментов (настройки, неделя/виджеты, учёба, проекты/работа, студ. жизнь, система). Вызови load_tools, чтобы подключить нужные.",
            parametersJsonSchema = """{"type":"object","properties":{}}"""
        )
        override suspend fun read(args: JsonObject, ctx: ru.aktime.core.ai.ToolContext): ToolResult {
            val json = buildJsonObject {
                putJsonArray("domains") {
                    ToolDomain.entries.filter { it != ToolDomain.CORE }.forEach { d ->
                        add(buildJsonObject {
                            put("id", d.id)
                            put("title", d.title)
                            put("description", d.description)
                        })
                    }
                }
            }.toString()
            return ToolResult(json, "Показаны домены инструментов")
        }
    },
    object : AiTool {
        override val spec = ToolSpec(
            name = "load_tools",
            domain = ToolDomain.CORE,
            kind = ToolKind.META,
            description = "Подключить специализированные инструменты выбранных доменов в текущем ходе.",
            parametersJsonSchema = """{"type":"object","properties":{"domains":{"type":"array","items":{"type":"string","enum":["settings_nav","schedule_week","study","projects_career","student_life","system"]}}},"required":["domains"]}"""
        )
        override suspend fun read(args: JsonObject, ctx: ru.aktime.core.ai.ToolContext): ToolResult {
            val ids = args.strList("domains").orEmpty()
            val loaded = ids.mapNotNull { id -> ToolDomain.entries.firstOrNull { it.id == id && it != ToolDomain.CORE } }.toSet()
            if (loaded.isEmpty()) {
                return ToolResult("""{"error":"No valid domains specified"}""", "Домены не найдены", "error")
            }
            val json = buildJsonObject {
                putJsonArray("loaded") { loaded.forEach { add(kotlinx.serialization.json.JsonPrimitive(it.id)) } }
            }.toString()
            return ToolResult(json, "Подключено: ${loaded.joinToString { it.title }}", loadedDomains = loaded)
        }
    },
    readTool(
        name = "get_app_state",
        domain = ToolDomain.CORE,
        description = "Текущее состояние AKTime: группа, подгруппа, время (МСК), включённые и скрытые модули, нижняя панель, стартовый экран, режим приватности."
    ) { _, ctx ->
        val p = ctx.profile
        val r = ctx.registry
        val enabled = r.enabled(p).map { it.id }.toSet()
        val json = buildJsonObject {
            put("now", ctx.now.withSecond(0).withNano(0).toString())
            put("groupId", p.group)
            put("groupName", p.name)
            put("subgroup", p.subgroup)
            put("startScreen", r.start(p).id)
            put("globalPrivacy", p[Opt.privacy])
            put("keepBusyForHidden", p[Opt.keepBusy])
            put("catalogTabVisible", r.showsCatalogTab(p))
            putJsonArray("visibleTabs") {
                r.visible(p).forEach { add(buildJsonObject { put("id", it.id); put("title", it.title) }) }
            }
            putJsonArray("modules") {
                r.available.forEach { f ->
                    add(buildJsonObject {
                        put("id", f.id)
                        put("title", f.title)
                        put("enabled", f.id in enabled)
                        put("required", f.isRequired)
                        put("pinned", f.id in r.visible(p).map { it.id })
                        if (f is ModuleFeature) {
                            put("category", f.category)
                            put("description", f.description)
                            put("sensitiveHidden", p[f.sensitive])
                        }
                    })
                }
            }
        }.toString()
        ToolResult(json, "Состояние AKTime: ${p.name.ifBlank { "группа не выбрана" }}")
    },
    readTool(
        name = "list_settings",
        domain = ToolDomain.CORE,
        description = "Живой список настроек AKTime и всех 18 модулей с текущими значениями, допустимыми вариантами и путём в меню.",
        schema = """{"type":"object","properties":{"moduleId":{"type":"string","description":"ID модуля из get_app_state (например settings, ai, schedule) или не передавайте для всех"},"query":{"type":"string"}}}"""
    ) { args, ctx ->
        val moduleId = args.str("moduleId")
        val q = args.str("query")?.lowercase().orEmpty()
        val p = ctx.profile
        val features = ctx.registry.all.filter { moduleId == null || it.id == moduleId }
        val json = buildJsonObject {
            putJsonArray("options") {
                features.flatMap { f -> f.settings.map { f to it } }
                    .distinctBy { it.second.id }
                    .filter { (f, opt) ->
                        q.isEmpty() || listOf(f.id, f.title, opt.id, opt.title).any { it.lowercase().contains(q) }
                    }
                    .forEach { (f, opt) ->
                        add(buildJsonObject {
                            put("id", opt.id)
                            put("title", opt.title)
                            put("owner", f.id)
                            put("menuPath", settingMenuPath(f.title, opt.id, f is ModuleFeature))
                            put("current", p.rawValue(opt))
                            put("default", opt.default.toString())
                            when (opt) {
                                is Flag -> put("type", "boolean")
                                is Choice -> {
                                    put("type", "choice")
                                    putJsonArray("values") {
                                        val items = if (opt == Opt.start) ctx.registry.visible(p).map { it.id to it.title }
                                        else opt.items.toList()
                                        items.forEach { (v, l) -> add(buildJsonObject { put("value", v); put("label", l) }) }
                                    }
                                }
                                is NumberOption -> {
                                    put("type", "number")
                                    putJsonArray("values") { opt.values.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
                                }
                                is Order -> put("type", "order_csv")
                                is Hidden -> put("type", "set_csv")
                            }
                        })
                    }
            }
        }.toString()
        ToolResult(json, "Прочитаны настройки (${moduleId ?: "все"})")
    },
    readTool(
        name = "search_guide",
        domain = ToolDomain.CORE,
        description = "Поиск по справочнику АКТ и подсказкам AKTime (help-01..help-21).",
        schema = """{"type":"object","properties":{"query":{"type":"string"},"topicId":{"type":"string"}},"required":["query"]}"""
    ) { args, ctx ->
        val query = args.reqStr("query")
        val topicId = args.str("topicId")
        val all = ctx.guide.answers.first().filter { topicId == null || it.topicId == topicId }
        val hits = GuideSearch(all).find(query).take(8)
        val json = buildJsonObject {
            putJsonArray("results") {
                hits.forEach { a ->
                    add(buildJsonObject {
                        put("id", a.id)
                        put("topicId", a.topicId)
                        put("topicTitle", guideTopics[a.topicId].orEmpty())
                        put("title", a.title)
                        put("summary", a.answer.take(300))
                        put("official", a.official)
                        put("needsReview", a.needsReview(ctx.today))
                    })
                }
            }
        }.toString()
        ToolResult(json, "Найдено ответов справочника: ${hits.size}", untrustedSource = "akt_guide")
    },
    readTool(
        name = "get_guide_answer",
        domain = ToolDomain.CORE,
        description = "Получить полный ответ из справочника АКТ по идентификатору.",
        schema = """{"type":"object","properties":{"questionId":{"type":"string"}},"required":["questionId"]}"""
    ) { args, ctx ->
        val id = args.reqStr("questionId")
        val a = ctx.guide.answers.first().firstOrNull { it.id == id }
            ?: return@readTool ToolResult("""{"error":"Answer not found"}""", "Ответ не найден", "error")
        val json = buildJsonObject {
            put("id", a.id)
            put("title", a.title)
            put("answer", a.answer)
            putJsonArray("steps") { a.steps.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
            put("scope", a.scope)
            put("sourceTitle", a.sourceTitle)
            put("sourceUrl", a.sourceUrl)
            put("checked", a.checked)
            put("expires", a.expires)
            put("needsReview", a.needsReview(ctx.today))
            put("contact", a.contact)
            put("phone", a.phone)
            put("address", a.address)
            put("favorite", a.favorite)
            put("savedOffline", a.saved)
        }.toString()
        ToolResult(json, "Ответ справочника: ${a.title}", untrustedSource = "akt_guide")
    },
    readTool(
        name = "get_schedule",
        domain = ToolDomain.CORE,
        description = "Расписание текущей группы/подгруппы за диапазон дат (макс. 31 день). Если данных нет — укажи missingMondays.",
        schema = """{"type":"object","properties":{"dateFrom":{"type":"string"},"dateTo":{"type":"string"}}}"""
    ) { args, ctx ->
        val from = args.isoDate("dateFrom") ?: ctx.today
        val to = args.isoDate("dateTo") ?: from
        val dates = from.through(to, 31)
        if (dates.isEmpty()) return@readTool ToolResult("""{"error":"dateTo must be >= dateFrom"}""", "Неверный диапазон дат", "error")
        if (ctx.profile.group.isBlank()) {
            return@readTool ToolResult("""{"error":"Группа не выбрана"}""", "Группа не выбрана", "error")
        }
        val weeks = ctx.repo.weeks(ctx.profile.group, dates.first(), dates.last()).first()
        val missing = dates.filter { weeks.onDate(it) == null }.map { it.monday().toString() }.distinct()
        val json = buildJsonObject {
            put("group", ctx.profile.name)
            put("subgroup", ctx.profile.subgroup)
            putJsonArray("missingMondays") { missing.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
            putJsonArray("days") {
                dates.forEach { day ->
                    val week = weeks.onDate(day)
                    val slots = week?.slots(day, ctx.profile.subgroup, day.toString() in ctx.profile.shortDays)
                    add(buildJsonObject {
                        put("date", day.toString())
                        put("loaded", week != null)
                        ctx.profile.weekdayLabel(day.dayOfWeek)?.let { put("weekdayLabel", it) }
                        if (slots != null) {
                            putJsonArray("lessons") {
                                slots.forEach { slot ->
                                    add(buildJsonObject {
                                        put("number", slot.number)
                                        put("start", slot.bell?.start?.toString().orEmpty())
                                        put("end", slot.bell?.end?.toString().orEmpty())
                                        putJsonArray("courses") {
                                            slot.courses.forEach { c ->
                                                add(buildJsonObject {
                                                    put("title", c.title)
                                                    putJsonArray("variants") {
                                                        c.variants.forEach { v ->
                                                            add(buildJsonObject {
                                                                v.subgroup?.let { put("subgroup", it) }
                                                                put("teacher", v.teacher)
                                                                put("room", v.room)
                                                                put("building", v.building)
                                                                put("kind", v.kind)
                                                            })
                                                        }
                                                    }
                                                })
                                            }
                                        }
                                    })
                                }
                            }
                        }
                    })
                }
            }
        }.toString()
        ToolResult(json, "Расписание ${dates.first()} — ${dates.last()}", untrustedSource = "schedule")
    },
    readTool(
        name = "get_next_lesson",
        domain = ToolDomain.CORE,
        description = "Ближайшая текущая или следующая пара студента."
    ) { _, ctx ->
        if (ctx.profile.group.isBlank()) {
            return@readTool ToolResult("""{"error":"Группа не выбрана"}""", "Группа не выбрана", "error")
        }
        val weeks = ctx.repo.weeks(ctx.profile.group, ctx.today, ctx.today.plusDays(14)).first()
        val next = weeks.upcoming(ctx.now, ctx.profile.subgroup, ctx.profile.shortDays, true)
            ?: return@readTool ToolResult("""{"found":false}""", "Ближайшая пара не найдена в кэше")
        val json = buildJsonObject {
            put("found", true)
            put("date", next.date.toString())
            put("number", next.number)
            put("start", next.bell?.start?.toString().orEmpty())
            put("end", next.bell?.end?.toString().orEmpty())
            put("current", next.current(ctx.now))
            putJsonArray("courses") {
                next.courses.forEach { c ->
                    add(buildJsonObject {
                        put("title", c.title)
                        put("rooms", c.variants.map { it.room }.filter(String::isNotBlank).distinct().joinToString(" / "))
                        put("teachers", c.variants.map { it.teacher }.filter(String::isNotBlank).distinct().joinToString(" / "))
                    })
                }
            }
        }.toString()
        ToolResult(json, "Ближайшая пара: ${next.date} №${next.number}", untrustedSource = "schedule")
    },
    readTool(
        name = "refresh_schedule",
        domain = ToolDomain.CORE,
        description = "Загрузить свежие недели расписания с arcotel.ru для текущей группы.",
        schema = """{"type":"object","properties":{"mondays":{"type":"array","items":{"type":"string"}}}}"""
    ) { args, ctx ->
        if (ctx.profile.group.isBlank()) {
            return@readTool ToolResult("""{"ok":false,"error":"Группа не выбрана"}""", "Группа не выбрана", "error")
        }
        val raw = args.strList("mondays").orEmpty()
        val mondays = if (raw.isEmpty()) listOf(ctx.today.monday(), ctx.today.monday().plusWeeks(1))
        else raw.mapNotNull { runCatching { LocalDate.parse(it).monday() }.getOrNull() }.distinct().take(6)
        val ok = ctx.repo.refresh(ctx.profile.group, mondays, force = true)
        val json = buildJsonObject {
            put("ok", ok)
            putJsonArray("mondays") { mondays.forEach { add(kotlinx.serialization.json.JsonPrimitive(it.toString())) } }
        }.toString()
        ToolResult(json, if (ok) "Расписание обновлено" else "Не все недели удалось загрузить", if (ok) "ok" else "error")
    },
    readTool(
        name = "list_tasks",
        domain = ToolDomain.CORE,
        description = "Список учебных заданий студента.",
        schema = """{"type":"object","properties":{"includeDone":{"type":"boolean"},"subject":{"type":"string"},"overdueOnly":{"type":"boolean"}}}"""
    ) { args, ctx ->
        val includeDone = args.bool("includeDone") ?: false
        val subject = args.str("subject")?.lowercase()
        val overdueOnly = args.bool("overdueOnly") ?: false
        val items = ctx.repo.tasks.first().ordered("due", !includeDone).filter { t ->
            (subject == null || t.subject.lowercase().contains(subject)) &&
                (!overdueOnly || (!t.done && t.due != null && t.due!! < ctx.today.toString()))
        }
        val json = buildJsonObject {
            putJsonArray("tasks") {
                items.forEach { t ->
                    add(buildJsonObject {
                        put("id", t.id)
                        put("title", t.title)
                        put("subject", t.subject)
                        put("notes", t.notes)
                        put("due", t.due.orEmpty())
                        put("done", t.done)
                        put("priority", t.priority)
                        putJsonArray("steps") { t.steps.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
                        put("checkedCount", t.checked.size)
                        put("material", t.material)
                    })
                }
            }
        }.toString()
        ToolResult(json, "Заданий: ${items.size}", untrustedSource = "tasks")
    },
    object : AiTool {
        override val spec = ToolSpec(
            name = "suggest_navigation",
            domain = ToolDomain.CORE,
            kind = ToolKind.NAVIGATE,
            description = "Предложить пользователю кнопку перехода на экран AKTime (не уводит из чата автоматически). НЕ используй вместо создания/изменения данных: если просят создать задачу, сначала подключи домен study и вызови task_upsert. Для targetType=new_task: ref — предмет (необязательно), text — только короткое название самой задачи (например «Прибраться», без слов «Перейти к созданию»), due — дата ГГГГ-ММ-ДД.",
            parametersJsonSchema = """{"type":"object","properties":{"label":{"type":"string"},"targetType":{"type":"string","enum":["schedule_day","today","tasks","guide","settings","catalog","module_manager","configure_module","module","new_task"]},"targetId":{"type":"string"},"ref":{"type":"string"},"text":{"type":"string"},"due":{"type":"string","description":"Срок для targetType=new_task в формате ГГГГ-ММ-ДД"}},"required":["label","targetType"]}"""
        )
        override suspend fun read(args: JsonObject, ctx: ru.aktime.core.ai.ToolContext): ToolResult {
            val label = args.reqStr("label")
            val type = args.reqStr("targetType")
            val rawDue = args.str("due")?.trim().orEmpty()
            val normalizedDue = when (rawDue.lowercase()) {
                "" -> ""
                "today", "сегодня" -> ctx.today.toString()
                "tomorrow", "завтра" -> ctx.today.plusDays(1).toString()
                else -> runCatching { LocalDate.parse(rawDue).toString() }.getOrDefault("")
            }
            val suggestion = NavSuggestion(
                id = UUID.randomUUID().toString(),
                label = label,
                targetType = type,
                targetId = args.str("targetId").orEmpty(),
                ref = args.str("ref").orEmpty(),
                text = args.str("text").orEmpty(),
                due = normalizedDue
            )
            return ToolResult(
                buildJsonObject {
                    put("suggested", true)
                    put("label", label)
                    put("targetType", type)
                    if (normalizedDue.isNotBlank()) put("due", normalizedDue)
                }.toString(),
                "Предложен переход: $label",
                navSuggestion = suggestion
            )
        }
    },
    object : AiTool {
        override val spec = ToolSpec(
            name = PROPOSE_ACTIONS_TOOL,
            domain = ToolDomain.CORE,
            kind = ToolKind.META,
            description = "Собрать несколько изменяющих вызовов в одну карточку подтверждения пользователя. Каждый элемент: {tool, args}.",
            parametersJsonSchema = """{"type":"object","properties":{"actions":{"type":"array","items":{"type":"object","properties":{"tool":{"type":"string"},"args":{"type":"object"}},"required":["tool","args"]}}},"required":["actions"]}"""
        )
    }
)

private fun settingMenuPath(ownerTitle: String, optionId: String, isModule: Boolean): String = when {
    optionId.startsWith("look.") -> "Настройки → Внешний вид"
    optionId.startsWith("nav.") -> "Настройки → Вкладки и модули"
    optionId.startsWith("today.") -> "Настройки → Сегодня"
    optionId.startsWith("schedule.") -> "Настройки → Пары"
    optionId.startsWith("tasks.") -> "Настройки → Задания"
    optionId.startsWith("alerts.") -> "Настройки → Управление модулями → параметры модуля (тишина)"
    isModule -> "Настройки → Управление модулями → $ownerTitle → шестерёнка"
    else -> "Настройки → $ownerTitle"
}
