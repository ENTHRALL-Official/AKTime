package ru.aktime.core.ai.tools

import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import ru.aktime.core.ai.ActionRisk
import ru.aktime.core.ai.AiTool
import ru.aktime.core.ai.PendingOperation
import ru.aktime.core.ai.PlanResult
import ru.aktime.core.ai.ToolDomain
import ru.aktime.core.ai.ToolResult
import ru.aktime.core.ai.plannedAction
import ru.aktime.core.ai.readTool
import ru.aktime.core.ai.reqStr
import ru.aktime.core.ai.writeTool

fun systemTools(): List<AiTool> = listOf(
    readTool(
        name = "get_storage_status",
        domain = ToolDomain.SYSTEM,
        description = "Состояние офлайн-пакетов распознавания («Фото и PDF», «Русская речь») и размер локальных копий материалов."
    ) { _, ctx ->
        val packs = ctx.packs.listPacks()
        val materials = ctx.packs.materialsBytes()
        val json = buildJsonObject {
            put("materialsBytes", materials)
            putJsonArray("packs") {
                packs.forEach { p ->
                    add(buildJsonObject {
                        put("id", p.id); put("title", p.title); put("ready", p.ready)
                        put("usedBytes", p.usedBytes); put("missingBytes", p.missingBytes)
                    })
                }
            }
        }.toString()
        ToolResult(json, "Пакетов: ${packs.size}, материалы: ${materials / 1024} КБ")
    },
    readTool(
        name = "get_update_status",
        domain = ToolDomain.SYSTEM,
        description = "Проверить текущее состояние обновления AKTime с GitHub Releases."
    ) { _, ctx ->
        val info = ctx.updates.current()
        val json = buildJsonObject {
            put("state", info.state)
            info.latestVersion?.let { put("latestVersion", it) }
            info.percent?.let { put("percent", it) }
            info.error?.let { put("error", it) }
        }.toString()
        ToolResult(json, "Статус обновления: ${info.state}")
    },
    readTool(
        name = "explain_backup",
        domain = ToolDomain.SYSTEM,
        description = "Безопасная справка о резервной копии StudyArchive (без паролей и ключей)."
    ) { _, _ ->
        val json = buildJsonObject {
            put("path", "Настройки → Резервная копия")
            put("encryption", "AES-256-GCM + PBKDF2-HMAC-SHA256 (600 000 итераций)")
            put("includes", "Задания, записи модулей, вложения и настройки akPreferences")
            put("excludes", "API-ключи провайдеров ИИ, история чатов ИИ (aiChats), кэш расписания и офлайн-пакеты")
        }.toString()
        ToolResult(json, "Справка по резервной копии")
    },
    writeTool(
        name = "guide_toggle_flag",
        domain = ToolDomain.SYSTEM,
        description = "Переключить избранное (favorite) или офлайн-сохранение (save) у ответа справочника АКТ.",
        schema = """{"type":"object","properties":{"answerId":{"type":"string"},"kind":{"type":"string","enum":["favorite","save"]}},"required":["answerId","kind"]}"""
    ) { callId, args, ctx ->
        val answerId = args.reqStr("answerId")
        val kind = args.reqStr("kind")
        if (kind !in setOf("favorite", "save")) return@writeTool PlanResult.Invalid("kind: favorite или save")
        val a = ctx.guide.answers.first().firstOrNull { it.id == answerId }
            ?: return@writeTool PlanResult.Invalid("Ответ справочника не найден")
        val cur = if (kind == "favorite") a.favorite else a.saved
        PlanResult.Ready(listOf(
            plannedAction(callId, "guide_toggle_flag",
                if (kind == "favorite") "Избранное: «${a.title.take(36)}»" else "Офлайн-ответ: «${a.title.take(36)}»",
                if (cur) "Снять отметку" else "Поставить отметку",
                PendingOperation.GuideToggle(answerId, kind),
                before = if (cur) "Включено" else "Выключено",
                after = if (cur) "Выключено" else "Включено",
                reversible = false
            )
        ))
    },
    writeTool(
        name = "check_app_update",
        domain = ToolDomain.SYSTEM,
        description = "Запустить проверку нового релиза AKTime на GitHub (установка выполняется только вручную пользователем).",
        schema = """{"type":"object","properties":{}}"""
    ) { callId, _, _ ->
        PlanResult.Ready(listOf(
            plannedAction(callId, "check_app_update", "Проверить обновление AKTime", "Запрос последнего выпуска на GitHub",
                PendingOperation.CheckAppUpdate, after = "Проверка в фоновом цикле", reversible = false)
        ))
    },
    writeTool(
        name = "delete_offline_pack",
        domain = ToolDomain.SYSTEM,
        description = "Удалить офлайн-пакет распознавания TEXT или VOICE (НЕОБРАТИМО, потребуется повторная загрузка).",
        schema = """{"type":"object","properties":{"packId":{"type":"string","enum":["TEXT","VOICE"]}},"required":["packId"]}"""
    ) { callId, args, ctx ->
        val packId = args.reqStr("packId").uppercase()
        if (packId !in setOf("TEXT", "VOICE")) return@writeTool PlanResult.Invalid("packId: TEXT или VOICE")
        val info = ctx.packs.listPacks().firstOrNull { it.id == packId }
            ?: return@writeTool PlanResult.Invalid("Пакет не найден")
        PlanResult.Ready(listOf(
            plannedAction(callId, "delete_offline_pack",
                "Удалить офлайн-пакет «${info.title}»",
                "Освободит ${info.usedBytes / 1024} КБ. Сами материалы останутся.",
                PendingOperation.RemovePack(packId),
                before = "${info.usedBytes / 1024} КБ на диске",
                after = "Удалён",
                risk = ActionRisk.HIGH_RISK,
                reversible = false,
                riskNote = "Необратимое действие — для возврата потребуется снова скачать пакет."
            )
        ))
    }
)
