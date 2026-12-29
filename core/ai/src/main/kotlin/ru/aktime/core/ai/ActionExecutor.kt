package ru.aktime.core.ai

import java.time.DayOfWeek
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import ru.aktime.core.model.Assignment
import ru.aktime.core.model.Note
import ru.aktime.core.navigation.HomeScreenWidgetPatch
import ru.aktime.core.preferences.Opt
import ru.aktime.core.preferences.limitWeekdayLabel

data class ApplyBatchResult(
    val updatedPlan: PendingPlan,
    val undoSnapshot: UndoSnapshot?,
    val toolResults: List<ToolResult>
)

data class UndoResult(
    val ok: Boolean,
    val message: String,
    val snapshot: UndoSnapshot
)

object ActionExecutor {
    suspend fun applyBatch(
        plan: PendingPlan,
        selectedIds: Set<String>,
        ctx: ToolContext
    ): ApplyBatchResult {
        val allOptions = ctx.registry.all.flatMap { it.settings }
        val existingNotes = ctx.book.notes.first()
        val notesByKey = existingNotes.associateBy { it.module to it.id }
        val existingTasks = ctx.repo.tasks.first()
        val tasksById = existingTasks.associateBy { it.id }
        val widgetsBefore = runCatching { ctx.widgets.listWidgets() }.getOrDefault(emptyList())
            .associateBy { it.widgetId }

        val undoNotesBefore = mutableListOf<Note>()
        val undoCreatedNotes = mutableListOf<UndoNoteKey>()
        val undoTasksBefore = mutableListOf<Assignment>()
        val undoCreatedTaskIds = mutableListOf<Long>()
        var undoPrefsBefore: Map<String, List<String>>? = null
        val undoWidgetsBefore = mutableListOf<UndoWidgetSnapshot>()
        val guideReversals = mutableListOf<Pair<String, String>>()

        val updatedItems = mutableListOf<PlannedAction>()
        val toolOutputs = mutableListOf<ToolResult>()

        suspend fun capturePrefsOnce() {
            if (undoPrefsBefore == null) undoPrefsBefore = ctx.prefs.exportSettings()
        }

        for (item in plan.items) {
            if (item.id !in selectedIds) {
                updatedItems += item.copy(status = ActionStatus.SKIPPED)
                toolOutputs += ToolResult(
                    json = buildJsonObject {
                        put("status", "skipped_by_user")
                        put("actionId", item.id)
                        put("tool", item.toolName)
                    }.toString(),
                    summary = "Пропущено: ${item.title}",
                    status = "rejected"
                )
                continue
            }

            try {
                val op = decodeOp(item.payloadJson)
                var outcomeNote = "Применено"
                when (op) {
                    is PendingOperation.PutNote -> {
                        val key = op.note.module to op.note.id
                        val prev = notesByKey[key]
                        if (prev != null) undoNotesBefore += prev else undoCreatedNotes += UndoNoteKey(key.first, key.second)
                        ctx.book.put(op.note)
                    }
                    is PendingOperation.PutNotes -> {
                        op.notes.forEach { n ->
                            val key = n.module to n.id
                            val prev = notesByKey[key]
                            if (prev != null) undoNotesBefore += prev else undoCreatedNotes += UndoNoteKey(key.first, key.second)
                        }
                        ctx.book.putAll(op.notes)
                    }
                    is PendingOperation.DeleteNote -> {
                        notesByKey[op.module to op.id]?.let { undoNotesBefore += it }
                        ctx.book.remove(op.module, op.id)
                    }
                    is PendingOperation.DeleteNotes -> {
                        op.ids.forEach { id -> notesByKey[op.module to id]?.let { undoNotesBefore += it } }
                        ctx.book.removeAll(op.module, op.ids)
                    }
                    is PendingOperation.UpsertTask -> {
                        require(op.task.title.isNotBlank()) { "Пустое название задания" }
                        if (op.task.id == 0L) {
                            val beforeIds = ctx.repo.tasks.first().map { it.id }.toSet()
                            ctx.repo.save(op.task)
                            val added = ctx.repo.tasks.first().map { it.id }.toSet() - beforeIds
                            undoCreatedTaskIds += added
                        } else {
                            tasksById[op.task.id]?.let { undoTasksBefore += it }
                            ctx.repo.save(op.task)
                        }
                    }
                    is PendingOperation.DeleteTask -> {
                        val existing = tasksById[op.taskId] ?: error("Задание не найдено")
                        undoTasksBefore += existing
                        ctx.repo.remove(existing)
                    }
                    is PendingOperation.SetModuleEnabled -> {
                        val feature = ctx.registry.available.firstOrNull { it.id == op.moduleId }
                            ?: error("Модуль не найден: ${op.moduleId}")
                        require(!feature.isRequired || op.enabled) { "Обязательный модуль нельзя скрыть" }
                        capturePrefsOnce()
                        ctx.prefs.moduleEnabled(op.moduleId, op.enabled)
                    }
                    is PendingOperation.SetOptions -> {
                        capturePrefsOnce()
                        ctx.prefs.applyOptionsSnapshot(op.values, allOptions)
                    }
                    is PendingOperation.SetNavigationLayout -> {
                        capturePrefsOnce()
                        val cur = ctx.prefs.flow.first()
                        val nextHidden = op.hidden ?: cur[Opt.hidden]
                        val nextPins = op.pins ?: cur[Opt.pins]
                        val nextStart = op.start ?: cur[Opt.start]
                        val nextOrder = op.order ?: cur[Opt.tabs]
                        if (op.catalogTab != null) ctx.prefs.set(Opt.catalogTab, op.catalogTab)
                        ctx.prefs.configure(nextHidden, nextPins, nextStart, order = nextOrder)
                    }
                    is PendingOperation.SetWeekdayLabel -> {
                        capturePrefsOnce()
                        ctx.prefs.setWeekdayLabel(DayOfWeek.of(op.dayOfWeek.coerceIn(1, 7)), op.label.limitWeekdayLabel())
                    }
                    is PendingOperation.ResetWeekdayLabels -> {
                        capturePrefsOnce()
                        ctx.prefs.resetWeekdayLabels()
                    }
                    is PendingOperation.SetShortDay -> {
                        LocalDate.parse(op.date)
                        capturePrefsOnce()
                        ctx.prefs.setShortDay(op.date, op.enabled)
                    }
                    is PendingOperation.SetSubgroup -> {
                        require(op.subgroup in 0..2) { "Подгруппа должна быть 0, 1 или 2" }
                        capturePrefsOnce()
                        ctx.prefs.subgroup(op.subgroup)
                    }
                    is PendingOperation.ChangeGroup -> {
                        require(op.groupId.isNotBlank() && op.groupName.isNotBlank())
                        capturePrefsOnce()
                        val cur = ctx.prefs.flow.first()
                        ctx.prefs.choose(op.groupId, op.groupName, (op.subgroup ?: cur.subgroup).coerceIn(0, 2))
                    }
                    is PendingOperation.UpdateWidget -> {
                        widgetsBefore[op.widgetId]?.let { undoWidgetsBefore += UndoWidgetSnapshot.from(it) }
                        check(ctx.widgets.updateWidget(op.widgetId, op.patch.toBridge())) {
                            "Виджет ${op.widgetId} не найден"
                        }
                    }
                    is PendingOperation.PinWidget -> {
                        val started = ctx.widgets.requestPinWidget(op.day, op.patch.toBridge())
                        outcomeNote = if (started) "Запрос отправлен рабочему столу Android"
                        else "Лаунчер не поддерживает программное добавление — выберите виджет вручную"
                    }
                    is PendingOperation.GuideToggle -> {
                        when (op.kind) {
                            "favorite" -> ctx.guide.favorite(op.answerId)
                            "save" -> ctx.guide.save(op.answerId)
                            else -> error("Неизвестное действие справочника")
                        }
                        guideReversals += op.answerId to op.kind
                    }
                    is PendingOperation.CheckAppUpdate -> {
                        ctx.updates.triggerCheck()
                        outcomeNote = "Проверка обновлений запланирована"
                    }
                    is PendingOperation.RemovePack -> {
                        check(ctx.packs.removePack(op.packId)) { "Пакет не найден: ${op.packId}" }
                        outcomeNote = "Пакет удалён"
                    }
                }
                updatedItems += item.copy(status = ActionStatus.APPLIED)
                toolOutputs += ToolResult(
                    json = buildJsonObject {
                        put("status", "applied")
                        put("actionId", item.id)
                        put("tool", item.toolName)
                        put("note", outcomeNote)
                    }.toString(),
                    summary = "${item.title}: $outcomeNote",
                    status = "applied"
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: "Ошибка выполнения"
                updatedItems += item.copy(status = ActionStatus.FAILED)
                toolOutputs += ToolResult(
                    json = buildJsonObject {
                        put("status", "failed")
                        put("actionId", item.id)
                        put("tool", item.toolName)
                        put("error", msg)
                    }.toString(),
                    summary = "Ошибка: ${item.title} ($msg)",
                    status = "error"
                )
            }
        }

        // Encode guide reversals only if there is any reversible state; store regular snapshot directly.
        val snapshot = UndoSnapshot(
            batchId = UUID.randomUUID().toString(),
            notesBefore = undoNotesBefore.distinctBy { it.module to it.id },
            createdNoteKeys = undoCreatedNotes.distinct(),
            tasksBefore = undoTasksBefore.distinctBy { it.id },
            createdTaskIds = undoCreatedTaskIds.distinct(),
            prefsBefore = undoPrefsBefore,
            widgetsBefore = undoWidgetsBefore.distinctBy { it.widgetId },
            undone = false
        ).takeIf { it.canUndo }

        return ApplyBatchResult(
            updatedPlan = plan.copy(items = updatedItems, resolved = true),
            undoSnapshot = snapshot,
            toolResults = toolOutputs
        )
    }

    fun rejectBatch(plan: PendingPlan): ApplyBatchResult {
        val updated = plan.items.map { it.copy(status = ActionStatus.REJECTED) }
        val results = updated.map { item ->
            ToolResult(
                json = buildJsonObject {
                    put("status", "rejected_by_user")
                    put("actionId", item.id)
                    put("tool", item.toolName)
                }.toString(),
                summary = "Отклонено: ${item.title}",
                status = "rejected"
            )
        }
        return ApplyBatchResult(plan.copy(items = updated, resolved = true), null, results)
    }

    suspend fun undoBatch(snapshot: UndoSnapshot, ctx: ToolContext): UndoResult {
        if (!snapshot.canUndo) {
            return UndoResult(false, "Нечего отменять", snapshot)
        }
        val allOptions = ctx.registry.all.flatMap { it.settings }
        try {
            snapshot.createdNoteKeys.groupBy { it.module }.forEach { (module, keys) ->
                ctx.book.removeAll(module, keys.map { it.id })
            }
            if (snapshot.notesBefore.isNotEmpty()) ctx.book.putAll(snapshot.notesBefore)
            snapshot.createdTaskIds.forEach { id ->
                ctx.repo.tasks.first().firstOrNull { it.id == id }?.let { ctx.repo.remove(it) }
            }
            if (snapshot.tasksBefore.isNotEmpty()) ctx.repo.saveAll(snapshot.tasksBefore)
            snapshot.prefsBefore?.let { ctx.prefs.restoreRaw(it, allOptions) }
            snapshot.widgetsBefore.forEach { w ->
                ctx.widgets.updateWidget(
                    w.widgetId,
                    HomeScreenWidgetPatch(w.day, w.theme, w.accent, w.opacity, w.highlight, w.teacher, w.endTime)
                )
            }
            return UndoResult(true, "Изменения отменены", snapshot.copy(undone = true))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return UndoResult(false, "Не удалось полностью отменить: ${e.message}", snapshot)
        }
    }
}
