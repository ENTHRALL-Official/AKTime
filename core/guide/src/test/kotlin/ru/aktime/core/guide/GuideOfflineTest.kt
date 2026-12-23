package ru.aktime.core.guide

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class GuideOfflineTest {
    private val context get()=ApplicationProvider.getApplicationContext<Context>()
    private fun bundle()=Json.decodeFromString<Catalog>(context.assets.open("akt-guide.json").bufferedReader().use { it.readText() })
    @Test fun searchAndIntegrity() {
        val bundle=bundle()
        bundle.checkContents()
        val search=GuideSearch(bundle.answers)
        val cases=mapOf("ОБЩАГА" to "dorm","Общежите" to "dorm","общага!" to "dorm",
            "хвост" to "exams","не-сдал" to "exams","ДОЛГ" to "exams","пересдача" to "exams",
            "договор на практику" to "practice","курсач" to "projects","стипуха" to "support")
        for((query,topic) in cases) {
            val results=search.find(query)
            assertTrue("$query · "+results.map { it.id },results.take(4).any { it.topicId==topic })
        }
        assertEquals(search.find("отчет").map { it.id },search.find("отчёт").map { it.id })
        assertTrue(search.find("фщмцлвэж").isEmpty())
        assertEquals(16,bundle.answers.count { !it.official })
        assertEquals(10,bundle.answers.filter { it.official }.map { it.topicId }.distinct().size)
        assertTrue(bundle.rooms.any { it.number.isNotBlank() })
        assertTrue(runCatching { bundle.copy(answers=bundle.answers+bundle.answers.first()).checkContents() }.isFailure)
        val broken=bundle.answers.first().copy(related=listOf("lost"))
        assertTrue(runCatching { bundle.copy(answers=listOf(broken)+bundle.answers.drop(1)).checkContents() }.isFailure)
    }

    @Test fun firstOfflineAndNewEditionKeepMarks()=runBlocking {
        val db=Room.inMemoryDatabaseBuilder(context,GuideDatabase::class.java).build()
        var requests=0
        val guide=LocalGuide(context,db,SourceClient { _,_-> requests++;throw IOException() })
        try {
            val first=guide.answers.first().first { it.id=="practice-submit" }
            assertEquals(0,requests)
            assertTrue(guide.rooms.first().isNotEmpty())
            assertFalse(first.savedOriginal)
            assertFalse(first.needsReview(LocalDate.parse(first.checked)))
            assertTrue(first.needsReview(LocalDate.parse(first.expires).plusDays(1)))
            assertTrue(first.copy(yearEnd="2026-01-01").needsReview(LocalDate.parse("2026-02-12")))
            guide.favorite(first.id)
            guide.save(first.id)
            guide.visit(first.id)
            assertFalse(guide.refresh(first.documentId))
            val old=guide.answers.first().filter { it.documentId==first.documentId }
            assertTrue(old.all { it.stale && it.warning.isNotBlank() })
            assertEquals(first.answer,old.first { it.id==first.id }.answer)
            val seed=bundle()
            val next=seed.copy(edition=seed.edition+1,answers=seed.answers.map {
                if(it.documentId==first.documentId) it.copy(version="2",checksum="b".repeat(64)) else it })
            db.install(next)
            db.install(seed)
            val row=guide.answers.first().first { it.id==first.id }
            assertEquals("2",row.version)
            assertTrue(row.favorite && row.recent!=0L && row.saved && !row.savedOriginal)
            assertEquals("",row.warning)
            assertEquals(row.actionIds,first.actionIds)
            assertEquals(1,requests)
            assertTrue(runCatching { db.install(next.copy(edition=3,answers=emptyList())) }.isFailure)
            assertEquals(row,guide.answers.first().first { it.id==first.id })
        } finally { db.close() }
    }
    @Test fun changedAndUnavailableSourcesAreRejected() {
        val pdf="%PDF-1.4\ntest\n%%EOF".encodeToByteArray()
        val a=bundle().answers.first { it.type=="pdf" }.let { it.copy(checksum=sha256(pdf),sourceUrl=it.url) }
        val cases=listOf(Resource(404),Resource(301),Resource(304),Resource(403),Resource(200),
            Resource(200,"<html><input type=password>".encodeToByteArray()),
            Resource(200,"%PDF-1.4".encodeToByteArray()),Resource(200,"%PDF-1.4\nrevision\n%%EOF".encodeToByteArray()))
        for(r in cases) assertThrows(Unverified::class.java) { SourceClient { _,_ -> r }.verify(a,null) }
        val valid=SourceClient { _,_ -> Resource(200,pdf) }
        assertArrayEquals(pdf,valid.verify(a,null).bytes)
        val conditional=SourceCheck(a.documentId,a.checksum,verified=a.checked,etag="tag")
        val same=SourceClient { _,p -> assertEquals("tag",p?.etag);Resource(304) }
        assertEquals(304,same.verify(a,conditional).code)
        val form=bundle().answers.first { it.form }
        assertThrows(Unverified::class.java) { SourceClient { _,_ -> Resource(200,"<html><title>Нет документа</title></html>".encodeToByteArray()) }.verify(form,null) }
        for(url in listOf("https://arcotel.ru/","https://arcotel.ru@invalid.test/file","http://arcotel.ru/file","file:///tmp/doc"))
            assertFalse(isGuideUrl(url))
    }
}
