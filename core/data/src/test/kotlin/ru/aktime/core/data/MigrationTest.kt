package ru.aktime.core.data

import androidx.test.core.app.ApplicationProvider
import androidx.room.Room
import android.content.Context
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk=[35])
class MigrationTest {
    @Test fun keepVersionOneRows() = runBlocking {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val name="migration-"+java.util.UUID.randomUUID()+".db"
        try {
            context.openOrCreateDatabase(name,0,null).use { legacy ->
                legacy.execSQL("CREATE TABLE IF NOT EXISTS `CatalogRow` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `program` INTEGER NOT NULL, PRIMARY KEY(`id`, `program`))")
                legacy.execSQL("CREATE TABLE IF NOT EXISTS `WeekRow` (`groupId` TEXT NOT NULL, `monday` TEXT NOT NULL, `updated` INTEGER NOT NULL, `json` TEXT NOT NULL, PRIMARY KEY(`groupId`, `monday`))")
                legacy.execSQL("CREATE TABLE IF NOT EXISTS `TaskRow` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `subject` TEXT NOT NULL, `notes` TEXT NOT NULL, `due` TEXT, `done` INTEGER NOT NULL)")
                legacy.execSQL("INSERT INTO CatalogRow VALUES('g','КСК-61',0)")
                legacy.execSQL("INSERT INTO WeekRow VALUES('g','2026-12-14',42,'week payload')")
                legacy.execSQL("INSERT INTO TaskRow VALUES(7,'Отчёт','Базы данных','обоснование','2026-12-25',1)")
                legacy.version=1
            }
            val db=Room.databaseBuilder(context,AkDatabase::class.java,name).addMigrations(AkDatabase.migration).build()
            try {
                val dao=db.dao()
                assertEquals("КСК-61",dao.groups().first().single().name)
                assertEquals("week payload",dao.previous("g","2026-12-14")!!.json)
                assertEquals(TaskRow(7,"Отчёт","Базы данных","обоснование","2026-12-25",true),dao.tasks().first().single())
                dao.track(ImportRow("source",7))
                assertEquals(7L,dao.imported("source"))
                val ids=listOf("changes","inbox","catchup","planner","debts","exams","practice","materials","commute","shifts","thesis","review","support","contacts","budget","reader","board","teamwork","helpdesk","career")
                ids.forEach { dao.putNote(NotebookRow(it,"1","Запись","{}",1)) }
                assertEquals(ids.toSet(),dao.notes().first().map { it.module }.toSet())
            } finally { db.close() }
        } finally { context.deleteDatabase(name) }
        Unit
    }
}
