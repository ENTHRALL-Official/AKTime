package ru.aktime.core.files

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class PackTest {
    private val app get() = ApplicationProvider.getApplicationContext<Context>()
    private val assets get() = InstrumentationRegistry.getInstrumentation().context.assets

    @Test fun packageValidationAndRemoval() = runBlocking {
        val pack = Pack.TEXT
        val local = { assets.open("AKTime-text-x86_64.zip") }
        org.junit.Assume.assumeTrue(assets.list("").orEmpty().contains("AKTime-text-x86_64.zip") &&
            android.os.Build.SUPPORTED_ABIS.first()=="x86_64")
        pack.remove(app)
        try {
            val before = pack.status(app)
            assertFalse(before.ready)
            pack.install(app,local)
            assertTrue(pack.status(app,true).ready)
            val part = pack.files().first()
            val native = pack.target(app,part)
            assertFalse(native.canWrite())
            assertTrue(native.delete())
            native.writeBytes(ByteArray(part.size))
            assertFalse(pack.status(app,true).ready)
            assertTrue(runCatching { NativeBridge.prepare(app,pack) }.isFailure)
            pack.install(app,local)
            assertTrue(pack.status(app,true).ready)
            assertFalse(pack.target(app,part).canWrite())
            pack.remove(app)
            assertEquals(before,pack.status(app))
        } finally { pack.remove(app) }
    }

    @Test fun refuseCorruptAndTraversal() = runBlocking {
        val pack = Pack.TEXT
        pack.remove(app)
        for (name in listOf("../bad.so",pack.files().first().name)) {
            val bytes = ByteArrayOutputStream()
            ZipOutputStream(bytes).use {
                it.putNextEntry(ZipEntry(name))
                it.write(ByteArray(pack.files().first().size))
                it.closeEntry()
            }
            assertTrue(runCatching { pack.install(app, { bytes.toByteArray().inputStream() }) }.isFailure)
            assertEquals(0L,pack.status(app).used)
        }
    }
}
