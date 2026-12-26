package ru.aktime.core.ai.tools

import java.time.DayOfWeek
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import ru.aktime.core.ai.ActionRisk
import ru.aktime.core.ai.AiTool
import ru.aktime.core.ai.PendingOperation
import ru.aktime.core.ai.PlanResult
import ru.aktime.core.ai.ToolDomain
import ru.aktime.core.ai.ToolResult
import ru.aktime.core.ai.bool
import ru.aktime.core.ai.int
import ru.aktime.core.ai.isoDate
import ru.aktime.core.ai.plannedAction
import ru.aktime.core.ai.readTool
import ru.aktime.core.ai.reqStr
import ru.aktime.core.ai.str
import ru.aktime.core.ai.strList
import ru.aktime.core.ai.writeTool
import ru.aktime.core.model.search
import ru.aktime.core.navigation.busyModules
import ru.aktime.core.preferences.Choice
import ru.aktime.core.preferences.Flag
import ru.aktime.core.preferences.Hidden
import ru.aktime.core.preferences.NumberOption
import ru.aktime.core.preferences.Opt
import ru.aktime.core.preferences.Order
import ru.aktime.core.preferences.WEEKDAY_LABEL_LIMIT
import ru.aktime.core.preferences.limitWeekdayLabel

fun settingsNavTools(): List<AiTool> = listOf(
    readTool(
        name = "list_catalog_groups",
        domain = ToolDomain.SETTINGS_NAV,
        description = "Поиск учебных групп АКТ в локальном каталоге.",
        schema = """{"type":"object","properties":{"query":{"type":"string"}}}"""
    ) { args, ctx ->
        val query = args.str("query").orEmpty()
        val found = ctx.repo.groups.first().search(query).take(30)
        val json = buildJsonObject {
            putJsonArray("groups") {
                found.forEach { g -> add(buildJsonObject { put("id", g.id); put("name", g.name) }) }
            }
        }.toString()
        ToolResult(json, "Найдено групп: ${found.size}", untrustedSource = "catalog")
    },
    readTool(
        name = "get_navigation_layout",
        domain = ToolDomain.SETTINGS_NAV,
        description = "Текущие вкладки нижней панели, порядок, закреплённые, стартовый экран и скрытые виджеты «Сегодня»."
    ) { _, ctx ->
        val p = ctx.profile
        val r = ctx.registry
        val json = buildJsonObject {
            put("pins", p[Opt.pins])
            put("tabOrder", p[Opt.tabs])
            put("start", r.start(p).id)
            put("catalogTab", r.showsCatalogTab(p))
            putJsonArray("visibleTabs") { r.visible(p).forEach { add(kotlinx.serialization.json.JsonPrimitive(it.id)) } }
            putJsonArray("hiddenModules") { p[Opt.hidden].sorted().forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
            putJsonArray("hiddenWidgets") { p[Opt.widgets].sorted().forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
            put("widgetOrder", p[Opt.order])
        }.toString()
        ToolResult(json, "Прочитана конфигурация навигации")
    },
    readTool(
        name = "get_weekday_labels",
        domain = ToolDomain.SETTINGS_NAV,
        description = "Пользовательские подписи дней недели (1=Пн .. 7=Вс)."
    ) { _, ctx ->
        val labels = ctx.profile.weekdayLabels()
        val json = buildJsonObject {
            DayOfWeek.entries.forEach { d -> put(d.value.toString(), labels[d].orEmpty()) }
        }.toString()
        ToolResult(json, "Подписи дней недели: ${labels.size}")
    },
    readTool(
        name = "get_short_days",
        domain = ToolDomain.SETTINGS_NAV,
        description = "Список сокращённых дней (пары по 75 минут)."
    ) { _, ctx ->
        val json = buildJsonObject {
            putJsonArray("dates") { ctx.profile.shortDays.sorted().forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
        }.toString()
        ToolResult(json, "Сокращённых дней: ${ctx.profile.shortDays.size}")
    },
    readTool(
        name = "refresh_catalog",
        domain = ToolDomain.SETTINGS_NAV,
        description = "Обновить список групп с сайта АКТ."
    ) { _, ctx ->
        val ok = ctx.repo.refreshCatalog()
        ToolResult("""{"ok":$ok}""", if (ok) "Каталог групп обновлён" else "Не удалось обновить каталог", if (ok) "ok" else "error")
    },
    writeTool(
        name = "set_module_enabled",
        domain = ToolDomain.SETTINGS_NAV,
        description = "Включить или отключить дополнительный модуль AKTime (требует подтверждения).",
        schema = """{"type":"object","properties":{"moduleId":{"type":"string"},"enabled":{"type":"boolean"}},"required":["moduleId","enabled"]}"""
    ) { callId, args, ctx ->
        val id = args.reqStr("moduleId")
        val enabled = args.bool("enabled") ?: return@writeTool PlanResult.Invalid("Укажите enabled (true/false)")
        val feature = ctx.registry.available.firstOrNull { it.id == id }
            ?: return@writeTool PlanResult.Invalid("Модуль «$id» не найден")
        if (feature.isRequired && !enabled) {
            return@writeTool PlanResult.Invalid("Обязательный модуль «${feature.title}» нельзя отключить")
        }
        val wasEnabled = feature.isRequired || id !in ctx.profile[Opt.hidden]
        val isBusyHide = !enabled && id in busyModules
        val riskNote = if (isBusyHide) {
            if (ctx.profile[Opt.keepBusy]) "Записи сохранятся и продолжат учитываться в плане недели (можно изменить в «Вкладки и модули»)."
            else "Записи сохранятся, но перестанут учитываться при расчёте занятости!"
        } else ""
        PlanResult.Ready(listOf(
            plannedAction(
                callId = callId,
                toolName = "set_module_enabled",
                title = "${if (enabled) "Включить" else "Отключить"} модуль «${feature.title}»",
                summary = if (enabled) "Модуль появится в каталоге." else "Записи модуля останутся в базе.",
                op = PendingOperation.SetModuleEnabled(id, enabled),
                before = if (wasEnabled) "Включён" else "Отключён",
                after = if (enabled) "Включён" else "Отключён",
                risk = if (isBusyHide) ActionRisk.HIGH_RISK else ActionRisk.NORMAL,
                riskNote = riskNote
            )
        ))
    },
    writeTool(
        name = "set_option",
        domain = ToolDomain.SETTINGS_NAV,
        description = "Изменить любую настройку Option<*> (look.*, nav.*, today.*, schedule.*, tasks.*, alerts.*, <moduleId>.*).",
        schema = """{"type":"object","properties":{"optionId":{"type":"string"},"value":{"type":"string"}},"required":["optionId","value"]}"""
    ) { callId, args, ctx ->
        val optId = args.reqStr("optionId")
        val value = args.reqStr("value")
        val option = ctx.registry.all.flatMap { it.settings }.firstOrNull { it.id == optId }
            ?: return@writeTool PlanResult.Invalid("Настройка «$optId» не найдена (проверьте через list_settings)")
        val valid = when (option) {
            is Flag -> value.toBooleanStrictOrNull() != null
            is Choice -> option == Opt.start || option.items.any { it.first == value }
            is NumberOption -> value.toIntOrNull()?.let { it in option.values } == true
            is Order, is Hidden -> true
        }
        if (!valid) return@writeTool PlanResult.Invalid("Недопустимое значение «$value» для «${option.title}»")
        PlanResult.Ready(listOf(
            plannedAction(
                callId = callId,
                toolName = "set_option",
                title = "Настройка «${option.title}»",
                summary = optId,
                op = PendingOperation.SetOptions(mapOf(optId to value)),
                before = ctx.profile.rawValue(option),
                after = value
            )
        ))
    },
    writeTool(
        name = "reset_options",
        domain = ToolDomain.SETTINGS_NAV,
        description = "Сбросить указанные настройки (optionIds) к значениям по умолчанию.",
        schema = """{"type":"object","properties":{"optionIds":{"type":"array","items":{"type":"string"}}},"required":["optionIds"]}"""
    ) { callId, args, ctx ->
        val ids = args.strList("optionIds").orEmpty()
        if (ids.isEmpty()) return@writeTool PlanResult.Invalid("Укажите хотя бы один optionId")
        val known = ctx.registry.all.flatMap { it.settings }.associateBy { it.id }
        val unknown = ids.filter { it !in known }
        if (unknown.isNotEmpty()) return@writeTool PlanResult.Invalid("Неизвестные настройки: ${unknown.joinToString()}")
        val before = ids.joinToString("; ") { "$it=${ctx.profile.rawValue(known.getValue(it))}" }
        val after = ids.joinToString("; ") { "$it=${known.getValue(it).default}" }
        PlanResult.Ready(listOf(
            plannedAction(
                callId = callId,
                toolName = "reset_options",
                title = "Сбросить настройки (${ids.size})",
                summary = ids.joinToString(),
                op = PendingOperation.SetOptions(ids.associateWith { null }),
                before = before,
                after = after
            )
        ))
    },
    writeTool(
        name = "set_navigation_layout",
        domain = ToolDomain.SETTINGS_NAV,
        description = "Изменить закреплённые вкладки (макс. 5 с учётом обязательных), порядок, стартовый экран и вкладку «Модули».",
        schema = """{"type":"object","properties":{"pins":{"type":"array","items":{"type":"string"}},"tabOrder":{"type":"array","items":{"type":"string"}},"startScreen":{"type":"string"},"catalogTab":{"type":"boolean"}}}"""
    ) { callId, args, ctx ->
        val pins = args.strList("pins")
        val order = args.strList("tabOrder")
        val start = args.str("startScreen")
        val catalogTab = args.bool("catalogTab")
        val p = ctx.profile
        val mandatory = ctx.registry.mandatory.map { it.id }.filter { it != "catalog" || (catalogTab ?: p[Opt.catalogTab]) }
        if (pins != null && (pins + mandatory).distinct().size > 5) {
            return@writeTool PlanResult.Invalid("На нижней панели может быть не более 5 вкладок")
        }
        val before = "pins=[${p[Opt.pins]}], order=[${p[Opt.tabs]}], start=${ctx.registry.start(p).id}, catalogTab=${p[Opt.catalogTab]}"
        val after = "pins=[${pins?.joinToString(",") ?: p[Opt.pins]}], order=[${order?.joinToString(",") ?: p[Opt.tabs]}], start=${start ?: ctx.registry.start(p).id}, catalogTab=${catalogTab ?: p[Opt.catalogTab]}"
        PlanResult.Ready(listOf(
            plannedAction(
                callId = callId,
                toolName = "set_navigation_layout",
                title = "Обновить нижнюю панель",
                summary = "Закреплённые вкладки, порядок и стартовый экран",
                op = PendingOperation.SetNavigationLayout(
                    pins = pins?.joinToString(","),
                    order = order?.joinToString(","),
                    start = start,
                    catalogTab = catalogTab
                ),
                before = before,
                after = after
            )
        ))
    },
    writeTool(
        name = "set_widget_layout",
        domain = ToolDomain.SETTINGS_NAV,
        description = "Настроить скрытые виджеты и порядок карточек на экране «Сегодня».",
        schema = """{"type":"object","properties":{"hiddenWidgetIds":{"type":"array","items":{"type":"string"}},"widgetOrder":{"type":"array","items":{"type":"string"}}}}"""
    ) { callId, args, ctx ->
        val hidden = args.strList("hiddenWidgetIds")
        val order = args.strList("widgetOrder")
        val values = buildMap<String, String?> {
            if (hidden != null) put(Opt.widgets.id, hidden.joinToString(","))
            if (order != null) put(Opt.order.id, order.joinToString(","))
        }
        if (values.isEmpty()) return@writeTool PlanResult.Invalid("Укажите hiddenWidgetIds или widgetOrder")
        PlanResult.Ready(listOf(
            plannedAction(
                callId = callId,
                toolName = "set_widget_layout",
                title = "Порядок и видимость виджетов «Сегодня»",
                summary = values.keys.joinToString(),
                op = PendingOperation.SetOptions(values),
                before = "hidden=[${ctx.profile[Opt.widgets].joinToString()}], order=[${ctx.profile[Opt.order]}]",
                after = values.entries.joinToString { "${it.key}=[${it.value.orEmpty()}]" }
            )
        ))
    },
    writeTool(
        name = "set_weekday_label",
        domain = ToolDomain.SETTINGS_NAV,
        description = "Задать или сбросить (пустая строка) подпись дня недели (1=Пн .. 7=Вс, до 30 символов).",
        schema = """{"type":"object","properties":{"dayOfWeek":{"type":"integer","minimum":1,"maximum":7},"label":{"type":"string"}},"required":["dayOfWeek","label"]}"""
    ) { callId, args, ctx ->
        val dayNum = args.int("dayOfWeek") ?: return@writeTool PlanResult.Invalid("Укажите dayOfWeek от 1 до 7")
        if (dayNum !in 1..7) return@writeTool PlanResult.Invalid("dayOfWeek должен быть от 1 до 7")
        val raw = args.str("label").orEmpty().limitWeekdayLabel()
        val day = DayOfWeek.of(dayNum)
        val before = ctx.profile.weekdayLabel(day).orEmpty().ifBlank { "—" }
        PlanResult.Ready(listOf(
            plannedAction(
                callId = callId,
                toolName = "set_weekday_label",
                title = "Подпись дня недели ($dayNum)",
                summary = if (raw.isEmpty()) "Сбросить подпись" else "Установить «$raw» (лимит $WEEKDAY_LABEL_LIMIT)",
                op = PendingOperation.SetWeekdayLabel(dayNum, raw),
                before = before,
                after = raw.ifBlank { "—" }
            )
        ))
    },
    writeTool(
        name = "set_short_day",
        domain = ToolDomain.SETTINGS_NAV,
        description = "Добавить или убрать сокращённый день (пары по 75 минут).",
        schema = """{"type":"object","properties":{"date":{"type":"string"},"enabled":{"type":"boolean"}},"required":["date","enabled"]}"""
    ) { callId, args, ctx ->
        val date = args.isoDate("date") ?: return@writeTool PlanResult.Invalid("Укажите дату ГГГГ-ММ-ДД")
        val enabled = args.bool("enabled") ?: return@writeTool PlanResult.Invalid("Укажите enabled")
        val iso = date.toString()
        PlanResult.Ready(listOf(
            plannedAction(
                callId = callId,
                toolName = "set_short_day",
                title = if (enabled) "Отметить сокращённый день $iso" else "Убрать сокращённый день $iso",
                summary = "Пары по 75 минут",
                op = PendingOperation.SetShortDay(iso, enabled),
                before = if (iso in ctx.profile.shortDays) "Сокращённый" else "Обычный",
                after = if (enabled) "Сокращённый" else "Обычный"
            )
        ))
    },
    writeTool(
        name = "set_subgroup",
        domain = ToolDomain.SETTINGS_NAV,
        description = "Сменить подгруппу студента (0 — обе, 1 — первая, 2 — вторая).",
        schema = """{"type":"object","properties":{"subgroup":{"type":"integer","enum":[0,1,2]}},"required":["subgroup"]}"""
    ) { callId, args, ctx ->
        val sub = args.int("subgroup") ?: return@writeTool PlanResult.Invalid("Укажите subgroup (0, 1 или 2)")
        if (sub !in 0..2) return@writeTool PlanResult.Invalid("Допустимы только 0, 1 или 2")
        fun label(s: Int) = if (s == 0) "Обе" else "Подгруппа $s"
        PlanResult.Ready(listOf(
            plannedAction(
                callId = callId,
                toolName = "set_subgroup",
                title = "Сменить подгруппу",
                summary = label(sub),
                op = PendingOperation.SetSubgroup(sub),
                before = label(ctx.profile.subgroup),
                after = label(sub)
            )
        ))
    },
    writeTool(
        name = "change_group",
        domain = ToolDomain.SETTINGS_NAV,
        description = "Сменить учебную группу (сначала найди groupId/groupName через list_catalog_groups). Высокий риск.",
        schema = """{"type":"object","properties":{"groupId":{"type":"string"},"groupName":{"type":"string"},"subgroup":{"type":"integer","enum":[0,1,2]}},"required":["groupId","groupName"]}"""
    ) { callId, args, ctx ->
        val groupId = args.reqStr("groupId")
        val groupName = args.reqStr("groupName")
        val sub = args.int("subgroup")
        if (sub != null && sub !in 0..2) return@writeTool PlanResult.Invalid("subgroup должен быть 0, 1 или 2")
        PlanResult.Ready(listOf(
            plannedAction(
                callId = callId,
                toolName = "change_group",
                title = "Сменить группу на «$groupName»",
                summary = "Переключит расписание, виджеты и фильтры личных записей.",
                op = PendingOperation.ChangeGroup(groupId, groupName, sub),
                before = ctx.profile.name.ifBlank { "не выбрана" },
                after = groupName + (sub?.let { " · ${if (it == 0) "Обе" else "Подгруппа $it"}" }.orEmpty()),
                risk = ActionRisk.HIGH_RISK,
                riskNote = "Изменится активное расписание для всей недели и виджетов."
            )
        ))
    }
)
