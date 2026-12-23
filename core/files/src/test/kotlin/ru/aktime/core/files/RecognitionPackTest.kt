package ru.aktime.core.files

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.EOFException
import java.io.File

class RecognitionPackTest {
    @Test fun partialAndFullHttpResponses() = runBlocking {
        val data = ByteArray(143000) { (it % 191).toByte() }
        val expected = data.copyOfRange(99342, 100022)
        for (skip in listOf(0,99342)) {
            val stream = if (skip == 0) expected.inputStream() else data.inputStream()
            val progress = mutableListOf<Int>()
            assertArrayEquals(expected,stream.readSection(skip,expected.size) { progress += it })
            assertEquals(expected.size,progress.last())
        }
        assertTrue(runCatching { data.inputStream().readSection(data.size-1,5) {} }.exceptionOrNull() is EOFException)
    }

    @Test fun onlyRecognitionNeedsAPack() {
        listOf("png","jpg","webp","pdf").forEach { assertEquals(Pack.TEXT,neededPack("a.$it")) }
        listOf("m4a","mp3","ogg","flac","wav").forEach { assertEquals(Pack.VOICE,neededPack("a.$it")) }
        listOf("txt","html","docx").forEach { assertNull(neededPack("a.$it")) }
    }

    @Test fun shaAndSizeMustMatch() = runBlocking {
        val f = File.createTempFile("pack","temp")
        try {
            val sha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
            f.writeText("abc")
            assertTrue(f.valid(3,sha))
            assertFalse(f.valid(4,sha))
            f.writeText("cba")
            assertFalse(f.valid(3,sha))
        } finally { f.delete() }
    }

    @Test fun allArchitecturesHaveCompleteBindings() {
        assertEquals(setOf("arm64-v8a","armeabi-v7a","x86","x86_64"),nativeFiles.keys)
        for (files in nativeFiles.values) {
            assertEquals(setOf("libvosk.so","libjnidispatch.so","libtesseract.so","libjpeg.so","libpngx.so","libleptonica.so"),
                files.map { it.name }.toSet())
            assertTrue(files.all { it.sha.matches(Regex("[a-f0-9]{64}")) && it.packed > 0 && it.size > 0 })
            assertTrue(files.all { part -> sources(part.source).all { it.startsWith("https://") } })
        }
    }
}
