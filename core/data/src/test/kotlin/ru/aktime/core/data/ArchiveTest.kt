package ru.aktime.core.data

import java.io.ByteArrayOutputStream
import org.junit.Test
import org.junit.Assert.*
import ru.aktime.core.model.*

class ArchiveTest {
    @Test fun encryptionRoundTrip() {
        val password="archive fixture 2026".toCharArray()
        val id="ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad.txt"
        val data=StudyCopy(listOf(Assignment(3,"Зачёт")), listOf(Note("materials","file","Книга")),emptyMap(),emptyMap(),listOf(id))
        val archive=ByteArrayOutputStream().also { StudyArchive.export(it,password,data) { "abc".toByteArray() } }.toByteArray()
        assertEquals(data,StudyArchive.read(archive.inputStream(),password) { name,bytes ->
            assertEquals(id,name)
            assertEquals("abc",bytes.decodeToString())
        })
        assertTrue(runCatching { StudyArchive.read(archive.inputStream(),"different password".toCharArray()) { _,_ -> fail() } }.isFailure)
        archive[archive.lastIndex]=(archive.last()+1).toByte()
        assertTrue(runCatching { StudyArchive.read(archive.inputStream(),password) { _,_ -> fail() } }.isFailure)
    }
}
