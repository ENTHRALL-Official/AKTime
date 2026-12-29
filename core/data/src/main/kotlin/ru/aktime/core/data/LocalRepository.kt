package ru.aktime.core.data

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*
import kotlinx.serialization.json.Json
import ru.aktime.core.model.*
import ru.aktime.core.network.ScheduleSource
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

class LocalRepository(
    private val db: AkDatabase, private val source: ScheduleSource,
    private val seed: () -> String
) : ScheduleRepository, Workbook, CopyStore {
    private val dao = db.dao()
    private val permits = Semaphore(2)
    private val teacherWeeks = ConcurrentHashMap<Pair<String, LocalDate>, Pair<Long, Week>>()
    private val pending = ConcurrentHashMap<Pair<String, LocalDate>, CompletableDeferred<Boolean>>()

    override val notes = dao.notes().map { rows ->
        rows.map { it.toNote() }
    }.flowOn(Dispatchers.Default)

    private fun NotebookRow.toNote() = Note(module, id, title, Json.decodeFromString(fields), updated)

    override suspend fun put(note: Note) {
        require(note.id.isNotBlank() && note.module.isNotBlank())
        dao.putNote(NotebookRow(note.module,note.id,note.title,Json.encodeToString(note.fields),note.updated))
    }
    override suspend fun putAll(notes: List<Note>) = db.withTransaction { notes.forEach { put(it) } }
    override suspend fun updateNote(seed: Note, transform: (Note) -> Note) = db.withTransaction {
        put(transform(dao.note(seed.module, seed.id)?.toNote() ?: seed))
    }
    override suspend fun remove(module: String,id: String) = dao.deleteNote(module,id)
    override suspend fun removeAll(module: String,ids: List<String>) = db.withTransaction { ids.forEach { remove(module,it) } }
    override suspend fun importedTask(source:String) = dao.imported(source)
    override suspend fun importTask(source: String, task: Assignment) = db.withTransaction {
        require(source.isNotBlank() && task.title.isNotBlank())
        dao.imported(source) ?: dao.addTask(TaskRow(0,task.title.trim(),task.subject,task.notes,task.due,task.done))
            .also {
                dao.track(ImportRow(source,it))
                if(task.steps.isNotEmpty() || task.priority || task.material.isNotBlank()) save(task.copy(id=it))
            }
    }
    override val groups = dao.groups().map { rows -> rows.map { CatalogItem(it.id, it.name) } }
    override val tasks = combine(dao.tasks(),notes) { rows,records ->
        val extras=records.filter { it.module=="taskExtras" }.associateBy { it.id }
        rows.map { row ->
            val extra=extras[row.id.toString()]
            Assignment(row.id,row.title,row.subject,row.notes,row.due,row.done,
                priority=extra?.get("priority")=="true",
                steps=extra?.get("steps").orEmpty().lines().filter(String::isNotBlank),
                checked=extra?.get("checked").orEmpty().split(",").mapNotNull { it.toIntOrNull() }.toSet(),
                repeatWeeks=extra?.get("repeat")?.toIntOrNull() ?: 0,
                material=extra?.get("material").orEmpty())
        }
    }.distinctUntilChanged().flowOn(Dispatchers.Default)
    override fun weeks(group: String, start: LocalDate, end: LocalDate) =
        dao.weeks(group, start.monday().toString(), end.monday().toString())
            .map { rows -> rows.map { Json.decodeFromString<Week>(it.json) } }.flowOn(Dispatchers.Default)

    private suspend fun replaceCatalog(items: List<CatalogItem>, onlyEmpty: Boolean) {
        if (items.none { !it.program } || items.none { it.program }) error("Incomplete catalog")
        db.withTransaction {
            if (!onlyEmpty || dao.count() == 0) {
                dao.clearCatalog()
                dao.add(items.map { CatalogRow(it.id, it.name, it.program) })
            }
        }
    }
    suspend fun initialize() = withContext(Dispatchers.IO) {
        if (dao.count() == 0) replaceCatalog(Json.decodeFromString(seed()), true)
    }

    private suspend fun safely(block: suspend () -> Unit) = try {
        block()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        android.util.Log.w("AKTime", "Refresh failed: " + e.javaClass.simpleName)
        false
    }

    override suspend fun teacherWeek(group: String, monday: LocalDate, download: Boolean): Week? {
        val row = dao.previous(group, monday.toString())
        val cached = teacherWeeks[group to monday]
        val time = System.currentTimeMillis()
        teacherWeeks.entries.removeIf { time - it.value.first >= 21_600_000L }
        if (cached != null && time - cached.first < 21_600_000L && (row == null || cached.first > row.updated)) {
            return cached.second
        }
        if (!download || (row != null && time - row.updated in 0L until 21_600_000L)) {
            return row?.let { Json.decodeFromString<Week>(it.json) }
        }
        return permits.withPermit {
            source.week(group, monday).also {
                require(it.group == group && it.monday == monday.toString())
                teacherWeeks[group to monday] = System.currentTimeMillis() to it
            }
        }
    }

    override suspend fun refreshCatalog() = safely { replaceCatalog(source.catalog(), false) }

    private suspend fun refreshOne(group: String, date: LocalDate, force: Boolean): Boolean {
        val key = group to date
        val result = CompletableDeferred<Boolean>()
        pending.putIfAbsent(key, result)?.let { return it.await() }
        try {
            val success = safely {
                val updated = dao.updated(group, date.toString())
                if (!force && updated != null && System.currentTimeMillis() - updated in 0L until 21_600_000L) return@safely
                val week = permits.withPermit { source.week(group, date) }
                require(week.group == group && week.monday == date.toString())
                val row = WeekRow(group, week.monday, System.currentTimeMillis(), Json.encodeToString(week))
                db.withTransaction {
                    val old = dao.previous(group,week.monday)
                    if (old != null && old.json != row.json) {
                        val previous = Json.decodeFromString<Week>(old.json)
                        val diff = detectChanges(previous, week, row.updated)
                        val now = java.time.LocalDateTime.now(java.time.ZoneId.of("Europe/Moscow"))
                        dao.notesOf(attendanceModule).forEach { stored ->
                            val mark = stored.toNote()
                            val updatedMark = reconcileAttendance(mark, previous, week, now)
                            if (updatedMark != mark) put(updatedMark)
                        }
                        if (diff.isNotEmpty()) {
                            put(Note("snapshots","$group/${week.monday}/${old.updated}",week.monday,
                                mapOf("week" to old.json),old.updated))
                            diff.forEach { put(it) }
                        }
                    }
                    dao.trim(row.updated - 180L * 86_400_000)
                    dao.put(row)
                    put(Note("checked","$group/${week.monday}",week.monday,mapOf("group" to group,"compared" to (old!=null).toString()),row.updated))
                }
            }
            result.complete(success)
            return success
        } finally {
            pending.remove(key, result)
            result.complete(false)
        }
    }

    override suspend fun refresh(group: String, mondays: List<LocalDate>, force: Boolean) =
        withContext(Dispatchers.IO) {
            group.isNotEmpty() && mondays.map { it.monday() }.distinct().map { date ->
                async { refreshOne(group, date, force) }
            }.awaitAll().all { it }
        }

    override suspend fun saveAll(items:List<Assignment>) {
        db.withTransaction { items.forEach { save(it) } }
    }
    override suspend fun save(task: Assignment) {
        require(task.title.isNotBlank())
        db.withTransaction {
            val row=TaskRow(task.id,task.title.trim(),task.subject.trim(),task.notes.trim(),task.due,task.done)
            val id=if(task.id==0L) dao.addTask(row) else { dao.save(row);task.id }
            if(task.priority || task.steps.isNotEmpty() || task.repeatWeeks>0 || task.material.isNotEmpty())
                put(Note("taskExtras",id.toString(),"",mapOf("priority" to task.priority.toString(),
                    "steps" to task.steps.joinToString("\n"),"checked" to task.checked.joinToString(","),
                    "repeat" to task.repeatWeeks.toString(),"material" to task.material)))
            else dao.deleteNote("taskExtras",id.toString())
        }
    }
    override suspend fun remove(task: Assignment) {
        db.withTransaction { dao.remove(task.id);dao.deleteNote("taskExtras",task.id.toString()) }
    }

    private val transientModules=setOf("checked","changes","snapshots","digest","taskExtras","aiChats")
    override suspend fun snapshot(settings:Map<String,List<String>>):StudyCopy=db.withTransaction {
        val items=tasks.first()
        val ids=items.map { it.id }.toSet()
        StudyCopy(items,notes.first().filterNot { it.module in transientModules },
            dao.imports().filter { it.taskId in ids }.associate { it.source to it.taskId },settings)
    }

    override suspend fun restoreMissing(copy:StudyCopy) = db.withTransaction {
        val existing=tasks.first().associateBy { it.id }
        require(copy.tasks.all { it.id>0 && it.title.isNotBlank() && (it.due==null || runCatching { LocalDate.parse(it.due) }.isSuccess) })
        require(copy.tasks.map { it.id }.distinct().size==copy.tasks.size)
        // Не связываем импортированную запись с чужим заданием, даже если совпал числовой ключ.
        require(copy.tasks.none { it.id in existing && it!=existing[it.id] }) { "task collision" }
        val saved=notes.first().map { it.module to it.id }.toSet()
        copy.tasks.filter { it.id !in existing }.forEach { save(it) }
        copy.records.filter { it.module !in transientModules && (it.module to it.id) !in saved }.forEach { put(it) }
        val ids=copy.tasks.map { it.id }.toSet()
        copy.imports.filterValues { it in ids }.forEach { (source,id) ->
            if(dao.imported(source)==null) dao.track(ImportRow(source,id))
        }
    }

    companion object {
        fun create(context: Context, source: ScheduleSource) = LocalRepository(AkDatabase.open(context), source) {
            context.assets.open("catalog.json").bufferedReader().use { it.readText() }
        }
    }
}
