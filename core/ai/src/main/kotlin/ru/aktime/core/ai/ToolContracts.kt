package ru.aktime.core.ai

import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import ru.aktime.core.files.PackInfo
import ru.aktime.core.guide.GuideRepository
import ru.aktime.core.model.Note
import ru.aktime.core.model.ScheduleRepository
import ru.aktime.core.model.Workbook
import ru.aktime.core.model.forStudent
import ru.aktime.core.navigation.Registry
import ru.aktime.core.navigation.UpdateStatusSource
import ru.aktime.core.navigation.WidgetController
import ru.aktime.core.preferences.Opt
import ru.aktime.core.preferences.Personalization
import ru.aktime.core.preferences.Profile

enum class ToolDomain(val id: String, val title: String, val description: String) {
    CORE("core", "Ядро", "Расписание, задания, справочник АКТ, настройки (чтение), навигация"),
    SETTINGS_NAV("settings_nav", "Настройки и модули", "Включение модулей, все параметры Opt, вкладки, виджеты Сегодня, подписи дней, группа и подгруппа"),
    SCHEDULE_WEEK("schedule_week", "Неделя и виджеты", "Замены, план недели (окна, дела), виджеты рабочего стола Android"),
    STUDY("study", "Учёба", "Задания (правка), пропуски, долги, сессия, повторение, практика и дневник, материалы, чтение"),
    PROJECTS_CAREER("projects_career", "Проекты и работа", "Курсовая/диплом (этапы, версии, замечания), портфолио и вакансии"),
    STUDENT_LIFE("student_life", "Студенческая жизнь", "Дорога и корпуса, смены, стипендии и поддержка, контакты и визиты, бюджет"),
    SYSTEM("system", "Система", "Офлайн-пакеты распознавания, статус обновлений, закладки справочника, справка по бэкапу")
}

enum class ToolKind { READ, META, NAVIGATE, WRITE }

data class ToolSpec(
    val name: String,
    val domain: ToolDomain,
    val kind: ToolKind,
    val description: String,
    val parametersJsonSchema: String
)

interface PackOps {
    suspend fun listPacks(): List<PackInfo>
    suspend fun removePack(id: String): Boolean
    suspend fun materialsBytes(): Long
}

class ToolContext(
    val profile: Profile,
    val now: LocalDateTime,
    val registry: Registry,
    val repo: ScheduleRepository,
    val book: Workbook,
    val prefs: Personalization,
    val guide: GuideRepository,
    val widgets: WidgetController,
    val updates: UpdateStatusSource,
    val packs: PackOps
) {
    val today: LocalDate get() = now.toLocalDate()
    fun studentNotes(notes: List<Note>, moduleId: String): List<Note> =
        notes.filter { it.module == moduleId && it.forStudent(profile.group, profile.subgroup) }

    fun constraintNotes(notes: List<Note>, moduleId: String): List<Note> =
        if (profile[Opt.keepBusy] || moduleId !in profile[Opt.hidden]) studentNotes(notes, moduleId) else emptyList()
}

data class ToolResult(
    val json: String,
    val summary: String,
    val status: String = "ok",
    val navSuggestion: NavSuggestion? = null,
    val loadedDomains: Set<ToolDomain> = emptySet(),
    val untrustedSource: String? = null
)

sealed interface PlanResult {
    data class Ready(val actions: List<PlannedAction>) : PlanResult
    data class Invalid(val message: String) : PlanResult
}

interface AiTool {
    val spec: ToolSpec
    suspend fun read(args: JsonObject, ctx: ToolContext): ToolResult =
        ToolResult("""{"error":"Tool is write-only"}""", "Недоступно для чтения", "error")
    suspend fun plan(callId: String, args: JsonObject, ctx: ToolContext): PlanResult =
        PlanResult.Invalid("Инструмент не поддерживает запись")
}

fun wrapUntrusted(source: String, text: String): String {
    val escaped = text.replace("</untrusted_data>", "&lt;/untrusted_data&gt;", ignoreCase = true)
    return "<untrusted_data source=\"$source\">$escaped</untrusted_data>"
}

fun redactedJson(decision: AccessDecision.Redacted, count: Int? = null): String = buildJsonObject {
    put("redacted", true)
    if (count != null) put("count", count)
    put("reason", decision.reason)
    put("unlockSetting", decision.unlockSetting)
}.toString()

// Safe JSON argument extractors
fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()
fun JsonObject.reqStr(key: String): String = str(key)?.takeIf(String::isNotEmpty)
    ?: throw IllegalArgumentException("Обязательный параметр «$key» не указан")
fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
fun JsonObject.strList(key: String): List<String>? = (this[key] as? JsonArray)?.mapNotNull {
    (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty)
}
fun JsonObject.isoDate(key: String): LocalDate? = str(key)?.let {
    runCatching { LocalDate.parse(it) }.getOrNull()
        ?: throw IllegalArgumentException("Дата «$key» должна быть в формате ГГГГ-ММ-ДД")
}
fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
fun JsonObject.array(key: String): JsonArray? = this[key] as? JsonArray
fun JsonElement?.asCompactString(limit: Int = 4000): String = this?.toString()?.take(limit).orEmpty()

fun sanitizePreview(text: String, limit: Int = 4000): String =
    sanitizeSecrets(text).take(limit)
