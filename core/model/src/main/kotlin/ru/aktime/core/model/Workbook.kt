package ru.aktime.core.model

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

@Serializable
data class Note(val module: String, val id: String, val title: String,
                val fields: Map<String,String> = emptyMap(), val updated: Long = System.currentTimeMillis()) {
    operator fun get(key: String): String = fields[key].orEmpty()
    fun change(vararg pairs: Pair<String,String>) =
        copy(fields = fields + pairs, updated = System.currentTimeMillis())
}

interface Workbook {
    val notes: Flow<List<Note>>
    suspend fun put(note: Note)
    suspend fun updateNote(seed: Note, transform: (Note) -> Note) {
        val current = notes.first().find { it.module == seed.module && it.id == seed.id }
        put(transform(current ?: seed))
    }
    suspend fun putAll(notes: List<Note>) { notes.forEach { put(it) } }
    suspend fun remove(module: String, id: String)
    suspend fun removeAll(module: String, ids: List<String>) { ids.forEach { remove(module,it) } }
    suspend fun importedTask(source:String):Long? = null
    suspend fun importTask(source: String, task: Assignment): Long
}

@Serializable
data class StudyCopy(val tasks:List<Assignment>,val records:List<Note>,val imports:Map<String,Long>,
    val settings:Map<String,List<String>>,val files:List<String> = emptyList(),val version:Int=1)

interface CopyStore {
    suspend fun snapshot(settings:Map<String,List<String>>):StudyCopy
    suspend fun restoreMissing(copy:StudyCopy)
}
