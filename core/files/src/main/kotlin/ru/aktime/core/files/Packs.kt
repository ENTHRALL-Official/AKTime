package ru.aktime.core.files

import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal const val TESS = "https://jitpack.io/cz/adaptech/tesseract4android/tesseract4android/4.9.0/tesseract4android-4.9.0.aar"
internal const val CENTRAL = "https://repo.maven.apache.org/maven2/"
internal const val VOSK = CENTRAL + "com/alphacephei/vosk-android/0.3.75/vosk-android-0.3.75.aar"
internal const val JNA = CENTRAL + "net/java/dev/jna/jna/5.18.1/jna-5.18.1.aar"
internal const val LANG = "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/4.1.0/"
internal const val SPEECH = "https://alphacephei.com/vosk/models/$MODEL.zip"

internal data class Piece(val source: String, val name: String, val start: Int,
    val packed: Int, val size: Int, val sha: String)
internal data class ModelFile(val name: String, val size: Int, val sha: String)

private val languages = listOf(
    Piece(LANG+"eng.traineddata", "eng.traineddata", 0, 4113088, 4113088, "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2"),
    Piece(LANG+"rus.traineddata", "rus.traineddata", 0, 3861738, 3861738, "e16e5e036cce1d9ec2b00063cf8b54472625b9e14d893a169e2b0dedeb4df225")
)
internal val voiceArchive = Piece(SPEECH, "$MODEL.zip", 0, 46236750, 46236750, CHECKSUM)
private val abi by lazy {
    Build.SUPPORTED_ABIS.firstOrNull { it in nativeFiles && Process.is64Bit() == it.contains("64") }
        ?: error("Нет версии для этого процессора")
}

internal enum class Pack(val title: String) {
    TEXT("Фото и PDF"), VOICE("Русская речь");

    val lock = Mutex()
    val revision = MutableStateFlow(0)
    fun files() = nativeFiles.getValue(abi).filter { (it.source == TESS) == (this == TEXT) } +
        if (this == TEXT) languages else emptyList()

    fun data(context: Context) = File(context.noBackupFilesDir, if (this == TEXT) "ocr" else MODEL)
    fun native(context: Context) = File(context.noBackupFilesDir, "recognition/$abi/$name")
    fun target(context: Context, part: Piece) = File(
        if (part.source.startsWith(LANG)) File(data(context), "tessdata") else native(context), part.name)

    suspend fun missing(context: Context, verify: Boolean): List<Piece> {
        val parts = files().filterNot { part ->
            target(context, part).valid(part.size, part.sha, verify)
        }
        return if (this == VOICE && !modelReady(data(context), verify)) parts + voiceArchive else parts
    }

    // Interrupted writes may survive a process kill. The pack mutex excludes an active install.
    fun discardStaging(context: Context) {
        if (this == VOICE) {
            File(context.noBackupFilesDir, "$MODEL.install").deleteRecursively()
            File(context.noBackupFilesDir, "$MODEL.zip.part").delete()
        }
        for (part in files()) {
            val target = target(context,part)
            File(target.parentFile,target.name+".part").delete()
        }
    }

    suspend fun remove(context: Context) = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                // Only the two recognition directories belong to this action.
                discardStaging(context)
                val code = native(context).deleteRecursively()
                val files = data(context).deleteRecursively()
                check(code && files) { "Не удалось удалить все файлы" }
            } finally { revision.update { it+1 } }
        }
    }
}

internal suspend fun File.valid(size: Int, sha: String, verify: Boolean = true): Boolean {
    if (!isFile || length() != size.toLong()) return false
    if (!verify) return true
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().use { input ->
        val buffer = ByteArray(65536)
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().hex() == sha
}

private suspend fun modelReady(dir: File, verify: Boolean) =
    File(dir, "ready").let { it.length() == 64L && it.readText() == CHECKSUM } &&
        modelFiles.all { File(dir, it.name).valid(it.size, it.sha, verify) }

// The generated Java bindings resolve only known libraries validated under the pack lock.
internal object NativeBridge {
    private val paths = ConcurrentHashMap<String, String>()
    suspend fun prepare(context: Context, pack: Pack) {
        check(pack.missing(context, true).isEmpty()) { "Проверьте пакет в настройках хранилища" }
        pack.files().filter { it.name.endsWith(".so") }.forEach {
            val file = pack.target(context, it)
            check(file.setReadOnly())
            paths[it.name] = file.absolutePath
        }
    }
    @JvmStatic fun path(name: String): String = paths.getValue(System.mapLibraryName(name))
    @JvmStatic fun load(name: String) = System.load(path(name))
}

internal data class PackageState(val used: Long, val download: Int) {
    val ready get() = download == 0
}
internal fun File.bytesOnDisk(): Long = if (!isDirectory) length() else walkTopDown().filter { it.isFile }.sumOf { it.length() }

internal suspend fun Pack.status(context: Context, verify: Boolean = false) = withContext(Dispatchers.IO) {
    lock.withLock {
        discardStaging(context)
        PackageState(native(context).bytesOnDisk()+data(context).bytesOnDisk(), missing(context, verify).sumOf { it.packed })
    }
}
internal fun neededPack(id: String) = when (id.substringAfterLast('.')) {
    "pdf","png","jpg","webp" -> Pack.TEXT
    else -> if (isVoice(id)) Pack.VOICE else null
}
