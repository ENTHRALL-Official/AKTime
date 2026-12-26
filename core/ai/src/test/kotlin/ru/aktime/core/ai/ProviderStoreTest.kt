package ru.aktime.core.ai

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProviderStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private class FakeEnvelope : CipherEnvelope {
        override fun encrypt(plain: ByteArray): ByteArray = plain.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        override fun decrypt(sealed: ByteArray): ByteArray = sealed.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
    }

    @Test fun persistsEncryptedAndMasksKeys() = runTest {
        val file = folder.root.resolve("ai_providers.enc")
        val store = EncryptedFileProviderStore(file, FakeEnvelope())
        val p = ProviderProfile("p1", "AITunnel", "aitunnel", "https://api.aitunnel.ru/v1/", "gpt-4o-mini", "sk-aitunnel-987654")
        store.upsert(p)
        val rawBytes = file.readBytes()
        assertFalse(rawBytes.decodeToString().contains("sk-aitunnel-987654"))
        val masked = store.profiles.first().single()
        assertEquals("••••7654", masked.keyMask)
        assertTrue(masked.hasKey)

        val reopened = EncryptedFileProviderStore(file, FakeEnvelope())
        assertEquals("sk-aitunnel-987654", reopened.getActive()?.apiKey)
        assertEquals("p1", reopened.activeProfileId.first())
        reopened.delete("p1")
        assertTrue(reopened.profiles.first().isEmpty())
    }

    @Test fun rejectsCorruptFileWithoutCrashing() = runTest {
        val file = folder.root.resolve("broken.enc")
        file.writeBytes(byteArrayOf(1, 2, 3, 4))
        val store = EncryptedFileProviderStore(file, FakeEnvelope())
        assertTrue(store.profiles.first().isEmpty())
    }

    @Test fun mirrorUrlSwitchesForAiTunnel() {
        val p = ProviderProfile("1", "AIT", "aitunnel", "https://api.aitunnel.ru/v1/", "gpt-4o-mini", "sk-1", useMirror = true)
        assertEquals("https://ru-api.aitunnel.ru/v1/", p.effectiveBaseUrl())
    }
}
