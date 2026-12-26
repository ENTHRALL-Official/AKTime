package ru.aktime.core.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import ru.aktime.core.model.Assignment
import ru.aktime.core.model.Note
import ru.aktime.core.navigation.HomeScreenWidgetPatch

val opJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

@Serializable
data class WidgetPatchDto(
    val day: String? = null,
    val theme: String? = null,
    val accent: String? = null,
    val opacity: Int? = null,
    val highlight: Boolean? = null,
    val teacher: Boolean? = null,
    val endTime: Boolean? = null
) {
    fun toBridge() = HomeScreenWidgetPatch(day, theme, accent, opacity, highlight, teacher, endTime)
}

@Serializable
sealed interface PendingOperation {
    @Serializable @SerialName("put_note")
    data class PutNote(val note: Note) : PendingOperation

    @Serializable @SerialName("put_notes")
    data class PutNotes(val notes: List<Note>) : PendingOperation

    @Serializable @SerialName("delete_note")
    data class DeleteNote(val module: String, val id: String) : PendingOperation

    @Serializable @SerialName("delete_notes")
    data class DeleteNotes(val module: String, val ids: List<String>) : PendingOperation

    @Serializable @SerialName("upsert_task")
    data class UpsertTask(val task: Assignment) : PendingOperation

    @Serializable @SerialName("delete_task")
    data class DeleteTask(val taskId: Long) : PendingOperation

    @Serializable @SerialName("set_module_enabled")
    data class SetModuleEnabled(val moduleId: String, val enabled: Boolean) : PendingOperation

    @Serializable @SerialName("set_options")
    data class SetOptions(val values: Map<String, String?>) : PendingOperation

    @Serializable @SerialName("set_nav_layout")
    data class SetNavigationLayout(
        val hidden: Set<String>? = null,
        val pins: String? = null,
        val order: String? = null,
        val start: String? = null,
        val catalogTab: Boolean? = null
    ) : PendingOperation

    @Serializable @SerialName("set_weekday_label")
    data class SetWeekdayLabel(val dayOfWeek: Int, val label: String) : PendingOperation

    @Serializable @SerialName("reset_weekday_labels")
    data object ResetWeekdayLabels : PendingOperation

    @Serializable @SerialName("set_short_day")
    data class SetShortDay(val date: String, val enabled: Boolean) : PendingOperation

    @Serializable @SerialName("set_subgroup")
    data class SetSubgroup(val subgroup: Int) : PendingOperation

    @Serializable @SerialName("change_group")
    data class ChangeGroup(val groupId: String, val groupName: String, val subgroup: Int? = null) : PendingOperation

    @Serializable @SerialName("update_widget")
    data class UpdateWidget(val widgetId: Int, val patch: WidgetPatchDto) : PendingOperation

    @Serializable @SerialName("pin_widget")
    data class PinWidget(val day: String, val patch: WidgetPatchDto = WidgetPatchDto()) : PendingOperation

    @Serializable @SerialName("guide_toggle")
    data class GuideToggle(val answerId: String, val kind: String) : PendingOperation // "favorite" | "save"

    @Serializable @SerialName("check_app_update")
    data object CheckAppUpdate : PendingOperation

    @Serializable @SerialName("remove_pack")
    data class RemovePack(val packId: String) : PendingOperation
}

fun encodeOp(op: PendingOperation): String = opJson.encodeToString(PendingOperation.serializer(), op)
fun decodeOp(payload: String): PendingOperation = opJson.decodeFromString(PendingOperation.serializer(), payload)
