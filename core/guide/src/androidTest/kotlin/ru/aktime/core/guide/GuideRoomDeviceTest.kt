package ru.aktime.core.guide

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class GuideRoomDeviceTest {
    @Test fun packagedAndIndexedWithoutNetwork()=runBlocking {
        val context=ApplicationProvider.getApplicationContext<Context>()
        val db=Room.inMemoryDatabaseBuilder(context,GuideDatabase::class.java).build()
        try {
            val repo=LocalGuide(context,db,SourceClient { _,_ ->throw IOException() })
            val card=repo.answers.first().first { it.id=="practice-contract" }
            repo.favorite(card.id)
            repo.save(card.id)
            assertTrue(repo.answers.first().first { it.id==card.id }.favorite)
            assertTrue(db.dao().entries().first().any { "договор" in it.searchTerms })
            assertTrue(repo.rooms.first().size>=40)
            assertFalse(repo.refresh(card.documentId))
            assertTrue(repo.answers.first().first { it.id==card.id }.saved)
        } finally { db.close() }
    }
}
