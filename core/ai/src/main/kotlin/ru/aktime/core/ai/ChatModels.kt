package ru.aktime.core.ai

import kotlinx.serialization.Serializable
import ru.aktime.core.model.Assignment
import ru.aktime.core.model.Note
import ru.aktime.core.navigation.HomeScreenWidgetInfo

const val AI_CHAT_MODULE = "aiChats"

@Serializable
enum class ActionRisk { NORMAL, HIGH_RISK }

@Serializable
enum class ActionStatus { PENDING, APPLIED, SKIPPED, REJECTED, FAILED }

@Serializable
data class ToolStepSummary(
    val callId: String,
    val toolName: String,
    val domain: String,
    val status: String, // "ok" | "redacted" | "pending" | "error" | "applied" | "rejected"
    val summary: String,
    val rawArgsPreview: String = "",
    val rawResultPreview: String = ""
)

@Serializable
data class PlannedAction(
    val id: String,
    val callId: String,
    val toolName: String,
    val title: String,
    val summary: String,
    val before: String = "",
    val after: String = "",
    val risk: ActionRisk = ActionRisk.NORMAL,
    val reversible: Boolean = true,
    val riskNote: String = "",
    val payloadJson: String,
    val status: ActionStatus = ActionStatus.PENDING
)

@Serializable
data class PendingPlan(
    val id: String,
    val items: List<PlannedAction>,
    val resolved: Boolean = false
)

@Serializable
data class NavSuggestion(
    val id: String,
    val label: String,
    val targetType: String, // schedule_day | today | tasks | guide | settings | catalog | module_manager | configure_module | module | new_task
    val targetId: String = "",
    val ref: String = "",
    val text: String = "",
    val due: String = ""
)

@Serializable
data class UndoWidgetSnapshot(
    val widgetId: Int,
    val day: String,
    val theme: String,
    val accent: String,
    val opacity: Int,
    val highlight: Boolean,
    val teacher: Boolean,
    val endTime: Boolean
) {
    companion object {
        fun from(info: HomeScreenWidgetInfo) = UndoWidgetSnapshot(
            info.widgetId, info.day, info.theme, info.accent,
            info.opacity, info.highlight, info.teacher, info.endTime
        )
    }
}

@Serializable
data class UndoNoteKey(val module: String, val id: String)

@Serializable
data class UndoSnapshot(
    val batchId: String,
    val notesBefore: List<Note> = emptyList(),
    val createdNoteKeys: List<UndoNoteKey> = emptyList(),
    val tasksBefore: List<Assignment> = emptyList(),
    val createdTaskIds: List<Long> = emptyList(),
    val prefsBefore: Map<String, List<String>>? = null,
    val widgetsBefore: List<UndoWidgetSnapshot> = emptyList(),
    val undone: Boolean = false
) {
    val canUndo: Boolean get() = !undone && (
        notesBefore.isNotEmpty() || createdNoteKeys.isNotEmpty() ||
            tasksBefore.isNotEmpty() || createdTaskIds.isNotEmpty() ||
            prefsBefore != null || widgetsBefore.isNotEmpty()
    )
}

@Serializable
data class ChatMessage(
    val id: String,
    val role: String, // "user" | "assistant" | "tool"
    val content: String = "",
    val reasoning: String = "",
    val toolCalls: List<LlmToolCall> = emptyList(),
    val toolCallId: String? = null,
    val toolSteps: List<ToolStepSummary> = emptyList(),
    val pendingPlan: PendingPlan? = null,
    val navSuggestions: List<NavSuggestion> = emptyList(),
    val undoSnapshot: UndoSnapshot? = null,
    val contextLabel: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

@Serializable
data class ChatThread(
    val id: String,
    val title: String,
    val messages: List<ChatMessage> = emptyList(),
    val updated: Long = System.currentTimeMillis()
)
