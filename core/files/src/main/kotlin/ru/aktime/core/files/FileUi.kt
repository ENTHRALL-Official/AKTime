package ru.aktime.core.files

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import ru.aktime.core.designsystem.rememberPulse

@Composable
fun Field(label: String, value: String, multiple: Boolean = false, change: (String) -> Unit) {
    OutlinedTextField(value=value,onValueChange={ change(it.take(if (multiple) 30000 else 500)) },
        label={ Text(label) },modifier=Modifier.fillMaxWidth(),singleLine=!multiple,
        minLines=if (multiple) 2 else 1,maxLines=if (multiple) 8 else 1)
}
@Composable
fun FileAction(title: String, enabled: Boolean = true, action: () -> Unit) {
    val pulse = rememberPulse()
    OutlinedButton(onClick={ pulse(); action() },enabled=enabled, modifier = Modifier.fillMaxWidth().heightIn(min=48.dp)) {
        Text(title)
    }
}

@Composable
fun PickFile(label: String, quotaMb: Int = 128, images: Boolean = false, onPicked: (StoredFile) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(onPicked)
    val launch = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            error = ""
            try {
                runCatching { context.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                val file = storeFile(context,uri,quotaMb)
                require(!images || file.mime.startsWith("image/")) { "Выберите фотографию JPG, PNG или WebP" }
                latest(file)
            } catch (e: CancellationException) { throw e }
              catch (e: Throwable) { error = failure(e) }
            finally { busy=false }
        }
    }
    FileAction(if (busy) "Читаем…" else label,!busy) {
        runCatching { launch.launch(arrayOf(if (images) "image/*" else "*/*")) }.onFailure { error = failure(it) }
    }
    if (error.isNotBlank()) Text(error)
}

@Composable
fun OpenFile(id: String, label: String = "Открыть") {
    val context = LocalContext.current
    var error by remember(id) { mutableStateOf("") }
    FileAction(label) { runCatching { openOriginal(context,id) }.onFailure { error = failure(it) } }
    if (error.isNotBlank()) Text(error)
}

@Composable
fun ExtractText(id: String, action: String = "Распознать", auto: Boolean = false, onText: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by rememberSaveable(id) { mutableStateOf("") }
    var busy by remember(id) { mutableStateOf(false) }
    val latest by rememberUpdatedState(onText)
    val pack = neededPack(id)
    val status = pack?.let { packState(it) }
    if (pack != null && status == null) {
        Text("Проверяем пакет…")
        return
    }
    val download = status?.ready == false
    fun read() {
        if (busy) return
        busy = true
        error = ""
        scope.launch {
            try {
                latest(readText(context,id))
            } catch (_: TimeoutCancellationException) { error="Не удалось разобрать запись. Попробуйте короткий фрагмент." }
              catch (e: CancellationException) { throw e }
              catch (e: Throwable) { error=failure(e) }
            finally { busy=false }
        }
    }
    LaunchedEffect(id) { if (auto && !download) read() }
    if (pack != null && status != null && download) {
        Text("${pack.title} · Распознавание на устройстве")
        PackageActions(pack, status, afterInstall = ::read)
    } else {
        FileAction(when {
            busy -> "Обработка…"
            error.isNotEmpty() -> "Повторить"
            else -> action
        },!busy) { read() }
    }
    if (error.isNotBlank()) Text(error)
}

@Composable
fun PickText(label: String, onText: (String) -> Unit) {
    var id by rememberSaveable { mutableStateOf("") }
    PickFile(label) { id = it.id }
    if (id.isNotEmpty()) ExtractText(id,auto=true) { id=""; onText(it) }
}

@Composable
fun ExportPdf(name: String, title: String, lines: List<String>) = ExportPaper(name,Paper(title,lines))

@Composable
fun ExportPaper(name: String, paper: Paper, word: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val extension = if (word) "docx" else "pdf"
    val mime = if (word) "application/vnd.openxmlformats-officedocument.wordprocessingml.document" else "application/pdf"
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri ->
        if (uri != null) scope.launch {
            busy=true
            status=""
            try {
                withContext(Dispatchers.IO) {
                    val temp = java.io.File.createTempFile("draft",".$extension",context.cacheDir)
                    try {
                        temp.outputStream().buffered().use { out ->
                            if (word) writeDocx(context,paper,out) else writePdf(context,paper,out)
                        }
                        val output = context.contentResolver.openOutputStream(uri) ?: error("Нет доступа к папке")
                        output.use { out -> temp.inputStream().use { it.copyTo(out) } }
                    } finally { temp.delete() }
                }
                status="Файл сохранён"
            } catch (e: CancellationException) { throw e }
              catch (e: Throwable) { status=failure(e) }
            finally { busy=false }
        }
    }
    FileAction(if (busy) "Сохраняем…" else "Сохранить ${extension.uppercase()}",!busy) {
        val safe = name.substringBeforeLast('.').filter { it.isLetterOrDigit() || it in " -_" }.take(70).ifBlank { "AKTime" }
        runCatching { launcher.launch("$safe.$extension") }.onFailure { status=failure(it) }
    }
    if (status.isNotBlank()) Text(status)
}
