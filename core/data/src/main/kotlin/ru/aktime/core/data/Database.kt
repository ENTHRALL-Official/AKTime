package ru.aktime.core.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(primaryKeys = ["id","program"])
data class CatalogRow(val id: String, val name: String, val program: Boolean)

@Entity(primaryKeys = ["groupId", "monday"])
data class WeekRow(val groupId: String, val monday: String, val updated: Long, val json: String)

@Entity
data class TaskRow(@PrimaryKey(autoGenerate = true) val id: Long, val title: String,
                   val subject: String, val notes: String, val due: String?, val done: Boolean)

@Entity(primaryKeys = ["module","id"])
data class NotebookRow(val module: String,val id: String,val title: String,val fields: String,val updated: Long)

@Entity
data class ImportRow(@PrimaryKey val source: String, val taskId: Long)

@Dao
interface AkDao {
    @Query("SELECT * FROM NotebookRow ORDER BY updated DESC, id")
    fun notes(): Flow<List<NotebookRow>>
    @Query("SELECT * FROM NotebookRow WHERE module = :module AND id = :id")
    suspend fun note(module: String, id: String): NotebookRow?
    @Query("SELECT * FROM NotebookRow WHERE module = :module")
    suspend fun notesOf(module: String): List<NotebookRow>
    @Upsert suspend fun putNote(note: NotebookRow)
    @Query("DELETE FROM NotebookRow WHERE module = :module AND id = :id")
    suspend fun deleteNote(module: String, id: String)
    @Query("SELECT taskId FROM ImportRow INNER JOIN TaskRow ON TaskRow.id = ImportRow.taskId WHERE source=:source")
    suspend fun imported(source: String): Long?
    @Upsert suspend fun track(row: ImportRow)
    @Query("SELECT * FROM ImportRow") suspend fun imports():List<ImportRow>
    @Insert suspend fun addTask(task: TaskRow): Long
    @Query("SELECT * FROM WeekRow WHERE groupId = :group AND monday = :date")
    suspend fun previous(group: String,date: String): WeekRow?
    @Query("DELETE FROM NotebookRow WHERE module IN ('changes','snapshots') AND updated < :cutoff")
    suspend fun trim(cutoff: Long)
    @Query("SELECT * FROM CatalogRow WHERE program = 0 ORDER BY name")
    fun groups(): Flow<List<CatalogRow>>
    @Query("SELECT COUNT(*) FROM CatalogRow")
    suspend fun count(): Int
    @Query("DELETE FROM CatalogRow")
    suspend fun clearCatalog()
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun add(items: List<CatalogRow>)
    @Query("SELECT * FROM WeekRow WHERE groupId = :group AND monday BETWEEN :start AND :end ORDER BY monday")
    fun weeks(group: String, start: String, end: String): Flow<List<WeekRow>>
    @Query("SELECT updated FROM WeekRow WHERE groupId = :group AND monday = :date")
    suspend fun updated(group: String, date: String): Long?
    @Upsert suspend fun put(row: WeekRow)
    @Query("SELECT * FROM TaskRow ORDER BY id DESC")
    fun tasks(): Flow<List<TaskRow>>
    @Upsert suspend fun save(task: TaskRow)
    @Query("DELETE FROM TaskRow WHERE id = :id")
    suspend fun remove(id: Long)
}

@Database(entities = [CatalogRow::class, WeekRow::class, TaskRow::class, NotebookRow::class, ImportRow::class], version = 2)
abstract class AkDatabase : RoomDatabase() {
    abstract fun dao(): AkDao
    companion object {
        val migration = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS NotebookRow (module TEXT NOT NULL, id TEXT NOT NULL, title TEXT NOT NULL, fields TEXT NOT NULL, updated INTEGER NOT NULL, PRIMARY KEY(module,id))")
                db.execSQL("CREATE TABLE IF NOT EXISTS ImportRow (source TEXT NOT NULL, taskId INTEGER NOT NULL, PRIMARY KEY(source))")
            }
        }
        fun open(context: Context) = Room.databaseBuilder(context, AkDatabase::class.java, "college.db").addMigrations(migration).build()
    }
}
