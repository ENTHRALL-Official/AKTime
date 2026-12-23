package ru.aktime.core.guide

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate

@Serializable
internal data class Catalog(val edition: Int, val answers: List<GuideAnswer>, val rooms: List<GuideRoom>) {
    fun checkContents() {
        require(edition > 0 && rooms.isNotEmpty())
        val ids = answers.map { it.id }.toSet()
        require(ids.size == answers.size)
        require(guideTopics.keys == answers.map { it.topicId }.toSet())
        require(answers.count { it.official } >= 40)
        require(answers.map { it.title }.distinct().size == answers.size)
        answers.forEach { a ->
            require(a.id.isNotBlank() && a.title.isNotBlank() && a.answer.isNotBlank())
            require(a.documentId.matches(Regex("[a-z0-9-]+")))
            require(a.related.all { it != a.id && it in ids })
            require(a.actionIds.size == a.steps.size && a.actionIds.distinct().size == a.actionIds.size)
            if (a.official) {
                require(a.section.isNotBlank() && a.scope.isNotBlank() && a.steps.isNotEmpty())
                require(a.checksum.matches(Regex("[0-9a-f]{64}")))
                require(a.type in setOf("pdf", "docx", "html") && a.page >= 0)
                require(!a.form || a.type != "html")
                require(isGuideUrl(a.url) && isGuideUrl(a.sourceUrl))
                require(LocalDate.parse(a.checked) <= LocalDate.parse(a.expires))
                if (a.yearEnd.isNotBlank()) require(LocalDate.parse(a.yearEnd) >= LocalDate.parse(a.checked))
            } else require(a.id.matches(Regex("help-[0-9]{2,}")) && a.type == "app" && a.url.isEmpty())
        }
        answers.groupBy { it.documentId }.values.forEach { group ->
            require(group.all { it.url == group.first().url && it.checksum == group.first().checksum })
        }
        require(rooms.distinctBy { it.number }.size == rooms.size)
    }
}

@Entity(tableName = "guide_answers", indices = [Index("document")])
internal data class AnswerRow(
    @PrimaryKey val id: String, val edition: Int, val ordinal: Int,
    val document: String, val searchTerms: String, val payload: String
)
@Entity(tableName = "guide_rooms")
internal data class ClassroomRow(@PrimaryKey val number: String, val payload: String)
@Entity(tableName = "guide_marks")
internal data class Mark(@PrimaryKey val id: String, val favorite: Boolean = false,
    val recent: Long = 0, val saved: Boolean = false)
@Entity(tableName = "guide_checks")
internal data class SourceCheck(
    @PrimaryKey val document: String,
    val checksum: String, val attempted: Long = 0, val verified: String = "",
    val etag: String = "", val modified: String = "", val warning: String = ""
)
@Entity(tableName = "guide_originals")
internal data class CopyRow(@PrimaryKey val document: String, val filename: String)

@Dao
internal interface GuideDao {
    @Query("SELECT * FROM guide_answers ORDER BY ordinal") fun entries(): Flow<List<AnswerRow>>
    @Query("SELECT * FROM guide_rooms ORDER BY number") fun rooms(): Flow<List<ClassroomRow>>
    @Query("SELECT * FROM guide_checks") fun checks(): Flow<List<SourceCheck>>
    @Query("SELECT * FROM guide_marks") fun marks(): Flow<List<Mark>>
    @Query("SELECT * FROM guide_originals") fun copies(): Flow<List<CopyRow>>
    @Query("SELECT edition FROM guide_answers LIMIT 1") suspend fun edition(): Int?
    @Query("SELECT * FROM guide_marks WHERE id=:id") suspend fun mark(id: String): Mark?
    @Query("SELECT * FROM guide_checks WHERE document=:id") suspend fun checked(id: String): SourceCheck?
    @Query("SELECT * FROM guide_originals WHERE document=:id") suspend fun copy(id: String): CopyRow?
    @Query("SELECT payload FROM guide_answers WHERE document=:id ORDER BY ordinal LIMIT 1")
    suspend fun payload(id: String): String?
    @Query("DELETE FROM guide_answers") suspend fun clearAnswers()
    @Query("DELETE FROM guide_rooms") suspend fun clearRooms()
    @Insert suspend fun insertAnswers(rows: List<AnswerRow>)
    @Insert suspend fun insertRooms(rows: List<ClassroomRow>)
    @Upsert suspend fun putMark(row: Mark)
    @Upsert suspend fun putCheck(row: SourceCheck)
    @Upsert suspend fun putCopy(row: CopyRow)
}

@Database(
    entities = [AnswerRow::class, ClassroomRow::class, Mark::class, SourceCheck::class, CopyRow::class],
    version = 1, exportSchema = true
)
internal abstract class GuideDatabase : RoomDatabase() {
    abstract fun dao(): GuideDao
}

internal suspend fun GuideDatabase.install(catalog: Catalog) {
    catalog.checkContents()
    val answers = catalog.answers.mapIndexed { i, a ->
        AnswerRow(a.id, catalog.edition, i, a.documentId,
            words(a.title + " " + a.keywords).joinToString(" "), Json.encodeToString(a))
    }
    val rooms = catalog.rooms.map { ClassroomRow(it.number, Json.encodeToString(it)) }
    withTransaction {
        val d = dao()
        if ((d.edition() ?: 0) >= catalog.edition) return@withTransaction
        // Personal state and originals have separate keys and survive a catalog replacement.
        d.clearAnswers()
        d.clearRooms()
        d.insertAnswers(answers)
        d.insertRooms(rooms)
    }
}
