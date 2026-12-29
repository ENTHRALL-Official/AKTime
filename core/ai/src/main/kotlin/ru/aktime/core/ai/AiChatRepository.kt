package ru.aktime.core.ai

import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import ru.aktime.core.model.Note
import ru.aktime.core.model.Workbook

private val chatJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
private const val MAX_MESSAGES_PER_THREAD = 120
private const val MAX_THREADS = 40

class AiChatRepository(private val book: Workbook) {
    val threads: Flow<List<ChatThread>> = book.notes.map { rows ->
        rows.filter { it.module == AI_CHAT_MODULE }
            .mapNotNull { note ->
                runCatching { chatJson.decodeFromString<ChatThread>(note["json"]) }.getOrNull()
            }
            .sortedByDescending { it.updated }
    }

    suspend fun get(id: String): ChatThread? = threads.first().firstOrNull { it.id == id }

    fun newThread(title: String = "Новый чат"): ChatThread =
        ChatThread(id = UUID.randomUUID().toString(), title = title.trim().ifBlank { "Новый чат" })

    suspend fun save(thread: ChatThread) {
        val trimmed = thread.copy(
            title = thread.title.trim().ifBlank { "Новый чат" }.take(80),
            messages = trimMessages(thread.messages),
            updated = System.currentTimeMillis()
        )
        val note = Note(
            module = AI_CHAT_MODULE,
            id = trimmed.id,
            title = trimmed.title,
            fields = mapOf("json" to chatJson.encodeToString(trimmed)),
            updated = trimmed.updated
        )
        book.put(note)
        val all = threads.first()
        if (all.size > MAX_THREADS) {
            val stale = all.drop(MAX_THREADS).map { it.id }
            book.removeAll(AI_CHAT_MODULE, stale)
        }
    }

    suspend fun delete(id: String) {
        book.remove(AI_CHAT_MODULE, id)
    }

    suspend fun clearAll() {
        val ids = threads.first().map { it.id }
        if (ids.isNotEmpty()) book.removeAll(AI_CHAT_MODULE, ids)
    }

    private fun trimMessages(messages: List<ChatMessage>): List<ChatMessage> {
        if (messages.size <= MAX_MESSAGES_PER_THREAD) return messages
        val keep = messages.takeLast(MAX_MESSAGES_PER_THREAD)
        // Avoid starting history with an orphaned tool message lacking its assistant tool_call parent.
        val firstSafe = keep.indexOfFirst { it.role == "user" }
        return if (firstSafe > 0) keep.drop(firstSafe) else keep
    }
}
