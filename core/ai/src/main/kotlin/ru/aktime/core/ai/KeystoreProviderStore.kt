package ru.aktime.core.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class ProviderStorePayload(
    val version: Int = 1,
    val activeId: String? = null,
    val profiles: List<ProviderProfile> = emptyList()
)

interface CipherEnvelope {
    fun encrypt(plain: ByteArray): ByteArray
    fun decrypt(sealed: ByteArray): ByteArray
}

interface ProviderStore {
    val profiles: Flow<List<MaskedProviderProfile>>
    val activeProfileId: Flow<String?>
    suspend fun upsert(profile: ProviderProfile)
    suspend fun delete(id: String)
    suspend fun setActive(id: String)
    suspend fun getActive(): ProviderProfile?
    suspend fun getById(id: String): ProviderProfile?
    suspend fun clearAll()
}

private val storeJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
private val magicBytes = byteArrayOf('A'.code.toByte(), 'K'.code.toByte(), 'A'.code.toByte(), 'I'.code.toByte())
private const val FORMAT_VERSION: Byte = 1

class EncryptedFileProviderStore(
    private val file: File,
    private val envelope: CipherEnvelope
) : ProviderStore {
    private val mutex = Mutex()
    private val state = MutableStateFlow(loadInitial())

    override val profiles: Flow<List<MaskedProviderProfile>> =
        state.asStateFlow().map { payload -> payload.profiles.map { it.masked() } }
    override val activeProfileId: Flow<String?> =
        state.asStateFlow().map { it.activeId }

    private fun loadInitial(): ProviderStorePayload {
        if (!file.isFile) return ProviderStorePayload()
        return runCatching {
            val raw = file.readBytes()
            val plain = unwrap(envelope, raw)
            storeJson.decodeFromString<ProviderStorePayload>(plain.decodeToString())
        }.getOrElse { ProviderStorePayload() }
    }

    private suspend fun update(transform: (ProviderStorePayload) -> ProviderStorePayload) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val next = transform(state.value)
                persist(next)
                state.value = next
            }
        }

    private fun persist(payload: ProviderStorePayload) {
        val plain = storeJson.encodeToString(payload).toByteArray(Charsets.UTF_8)
        val sealed = wrap(envelope, plain)
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        try {
            FileOutputStream(temp).use { out ->
                out.write(sealed)
                out.fd.sync()
            }
            if (file.exists() && !file.delete()) {
                // Keep atomic fallback on platforms where rename overwrites existing file.
            }
            check(temp.renameTo(file)) { "Не удалось сохранить профили провайдеров" }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    override suspend fun upsert(profile: ProviderProfile) {
        validateProviderBaseUrl(profile.effectiveBaseUrl())
        require(profile.id.isNotBlank())
        require(profile.name.isNotBlank()) { "Укажите название профиля" }
        require(profile.model.isNotBlank()) { "Укажите ID модели" }
        update { current ->
            val cleaned = profile.copy(
                name = profile.name.trim(),
                baseUrl = profile.baseUrl.trim(),
                model = profile.model.trim(),
                apiKey = profile.apiKey.trim()
            )
            val list = current.profiles.filterNot { it.id == cleaned.id } + cleaned
            val active = current.activeId?.takeIf { id -> list.any { it.id == id } } ?: cleaned.id
            current.copy(profiles = list, activeId = active)
        }
    }

    override suspend fun delete(id: String) = update { current ->
        val list = current.profiles.filterNot { it.id == id }
        val active = current.activeId?.takeIf { activeId -> list.any { it.id == activeId } }
            ?: list.firstOrNull()?.id
        current.copy(profiles = list, activeId = active)
    }

    override suspend fun setActive(id: String) = update { current ->
        if (current.profiles.any { it.id == id }) current.copy(activeId = id) else current
    }

    override suspend fun getActive(): ProviderProfile? = mutex.withLock {
        val current = state.value
        current.profiles.firstOrNull { it.id == current.activeId } ?: current.profiles.firstOrNull()
    }

    override suspend fun getById(id: String): ProviderProfile? = mutex.withLock {
        state.value.profiles.firstOrNull { it.id == id }
    }

    override suspend fun clearAll() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (file.exists()) file.delete()
            state.value = ProviderStorePayload()
        }
    }

    companion object {
        private fun wrap(envelope: CipherEnvelope, plain: ByteArray): ByteArray {
            val body = envelope.encrypt(plain)
            return ByteArray(magicBytes.size + 1 + body.size).also { out ->
                System.arraycopy(magicBytes, 0, out, 0, magicBytes.size)
                out[magicBytes.size] = FORMAT_VERSION
                System.arraycopy(body, 0, out, magicBytes.size + 1, body.size)
            }
        }

        private fun unwrap(envelope: CipherEnvelope, raw: ByteArray): ByteArray {
            require(raw.size > magicBytes.size + 1) { "Invalid provider store header" }
            for (i in magicBytes.indices) require(raw[i] == magicBytes[i]) { "Invalid provider store magic" }
            require(raw[magicBytes.size] == FORMAT_VERSION) { "Unsupported provider store version" }
            return envelope.decrypt(raw.copyOfRange(magicBytes.size + 1, raw.size))
        }
    }
}

class AndroidKeystoreEnvelope(private val alias: String = "aktime_ai_providers_v1") : CipherEnvelope {
    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    override fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        require(iv.size in 12..16)
        val encrypted = cipher.doFinal(plain)
        return ByteArray(1 + iv.size + encrypted.size).also { out ->
            out[0] = iv.size.toByte()
            System.arraycopy(iv, 0, out, 1, iv.size)
            System.arraycopy(encrypted, 0, out, 1 + iv.size, encrypted.size)
        }
    }

    override fun decrypt(sealed: ByteArray): ByteArray {
        require(sealed.size > 17)
        val ivSize = sealed[0].toInt() and 0xFF
        require(ivSize in 12..16 && sealed.size > 1 + ivSize + 16)
        val iv = sealed.copyOfRange(1, 1 + ivSize)
        val ciphertext = sealed.copyOfRange(1 + ivSize, sealed.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }
}

fun createAndroidProviderStore(context: Context): ProviderStore =
    EncryptedFileProviderStore(
        file = File(context.noBackupFilesDir, "ai_providers.enc"),
        envelope = AndroidKeystoreEnvelope()
    )

class InMemoryProviderStore : ProviderStore {
    private val state = MutableStateFlow(ProviderStorePayload())
    override val profiles: Flow<List<MaskedProviderProfile>> =
        state.asStateFlow().map { p -> p.profiles.map { it.masked() } }
    override val activeProfileId: Flow<String?> = state.asStateFlow().map { it.activeId }

    override suspend fun upsert(profile: ProviderProfile) {
        validateProviderBaseUrl(profile.effectiveBaseUrl())
        val current = state.value
        val list = current.profiles.filterNot { it.id == profile.id } + profile
        val active = current.activeId?.takeIf { id -> list.any { it.id == id } } ?: profile.id
        state.value = current.copy(profiles = list, activeId = active)
    }

    override suspend fun delete(id: String) {
        val current = state.value
        val list = current.profiles.filterNot { it.id == id }
        val active = current.activeId?.takeIf { a -> list.any { it.id == a } } ?: list.firstOrNull()?.id
        state.value = current.copy(profiles = list, activeId = active)
    }

    override suspend fun setActive(id: String) {
        val current = state.value
        if (current.profiles.any { it.id == id }) state.value = current.copy(activeId = id)
    }

    override suspend fun getActive(): ProviderProfile? {
        val c = state.value
        return c.profiles.firstOrNull { it.id == c.activeId } ?: c.profiles.firstOrNull()
    }

    override suspend fun getById(id: String): ProviderProfile? =
        state.value.profiles.firstOrNull { it.id == id }

    override suspend fun clearAll() {
        state.value = ProviderStorePayload()
    }
}
