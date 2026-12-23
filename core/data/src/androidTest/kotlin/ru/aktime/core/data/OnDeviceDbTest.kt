package ru.aktime.core.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnDeviceDbTest {
    @Test fun upsertAndReadBack() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AkDatabase::class.java).build()
        try {
            val dao = db.dao()
            dao.add(listOf(CatalogRow("1","РПО-62",false),CatalogRow("2","Программа",true)))
            assertEquals(1,dao.groups().first().size)
            dao.put(WeekRow("1","2026-12-14",1L,"a"))
            dao.put(WeekRow("1","2026-12-14",2L,"b"))
            assertEquals("b",dao.weeks("1","2026-12-14","2026-12-21").first().single().json)
        } finally { db.close() }
    }
}
