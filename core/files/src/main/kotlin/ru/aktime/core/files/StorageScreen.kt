package ru.aktime.core.files

import android.content.Context
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.InputStream
import java.io.IOException
import kotlinx.coroutines.*

private fun Context.size(value: Long) = Formatter.formatShortFileSize(this, value)

@Composable
internal fun packState(pack: Pack, verify: Boolean = false): PackageState? {
    val context = LocalContext.current
    val revision by pack.revision.collectAsState()
    return key(pack) {
        val state by produceState<PackageState?>(null, revision) {
            value = pack.status(context, verify)
        }
        state
    }
}

@Composable
internal fun PackageActions(pack: Pack, state: PackageState, afterInstall: (() -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(afterInstall)
    var progress by remember(pack) { mutableFloatStateOf(0f) }
    var work by remember(pack) { mutableStateOf<Job?>(null) }
    var message by remember(pack) { mutableStateOf("") }
    var confirm by remember(pack) { mutableStateOf(false) }
    var removing by remember(pack) { mutableStateOf(false) }
    fun start(remove: Boolean = false, local: (() -> InputStream)? = null) {
        if (work != null) return
        message = ""
        progress = 0f
        removing = remove
        work = scope.launch {
            try {
                if (remove) pack.remove(context) else {
                    pack.install(context,local) { progress = it }
                    latest?.invoke()
                }
            } catch (e: CancellationException) { throw e }
            catch (_: IOException) {
                message = when {
                    remove -> "Не удалось освободить место"
                    local != null -> "Проверьте файл и версию пакета"
                    else -> "Не удалось загрузить пакет. Повторите или выберите ZIP с устройства."
                }
            } catch (e: Exception) { message = failure(e) }
            finally { work = null }
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) start { context.contentResolver.openInputStream(uri) ?: throw IOException() }
    }
    when {
        removing && work != null -> Text("Удаляем…")
        work != null -> {
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            Text(if (progress >= .99f) "Проверка…" else "Загрузка · ${(progress*100).toInt()} %")
            FileAction("Отменить") { work?.cancel() }
        }
        else -> {
            if (!state.ready) {
                val action = when {
                    message.isNotEmpty() -> "Повторить"
                    afterInstall != null -> "Скачать и распознать"
                    state.used > 0 -> "Догрузить"
                    else -> "Скачать"
                }
                FileAction("$action · ${context.size(state.download.toLong())}") { start() }
                if (afterInstall == null || message.isNotEmpty()) {
                    TextButton(onClick = {
                        runCatching { open.launch(arrayOf("application/zip","application/x-zip-compressed")) }
                            .onFailure { message = failure(it) }
                    }) { Text("Установить из ZIP") }
                }
            }
            if (afterInstall == null && state.used > 0) {
                FileAction("Удалить · ${context.size(state.used)}") { confirm = true }
            }
        }
    }
    if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error)
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Удалить «${pack.title}»?") },
        text = { Text("Освободится ${context.size(state.used)}. Документы, записи и текст сохранятся. Пакет можно скачать снова.") },
        confirmButton = { TextButton(onClick = { confirm = false; start(remove=true) }) { Text("Удалить") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Отмена") } }
    )
}

private data class StorageInfo(val apk: Long, val materials: Long, val databases: Long, val free: Long)

@Composable
private fun SizeRow(label: String, size: Long) {
    Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f).padding(end=12.dp))
        Text(LocalContext.current.size(size),fontWeight = FontWeight.Medium)
    }
}

@Composable
fun StorageScreen() {
    val context = LocalContext.current
    val text = packState(Pack.TEXT,true)
    val speech = packState(Pack.VOICE,true)
    val info by produceState<StorageInfo?>(null,text,speech) {
        value = withContext(Dispatchers.IO) {
            StorageInfo(File(context.applicationInfo.sourceDir).length(),usage(context),
                context.getDatabasePath("sample").parentFile?.bytesOnDisk() ?: 0L, context.filesDir.usableSpace)
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        info?.let {
            Text("Свободно ${context.size(it.free)}", style = MaterialTheme.typography.titleLarge)
            SizeRow("Приложение (APK)",it.apk)
            SizeRow("Мои файлы",it.materials)
            SizeRow("Базы данных",it.databases)
            if (text != null && speech != null) SizeRow("Распознавание",text.used+speech.used)
        }
        HorizontalDivider()
        Text("Офлайн-пакеты", style = MaterialTheme.typography.titleLarge)
        Text("Скачайте только нужное. Файлы обрабатываются на телефоне и останутся при удалении пакета.",
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        for (pack in Pack.entries) key(pack) {
            val state = if (pack == Pack.TEXT) text else speech
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(pack.title, style = MaterialTheme.typography.titleMedium)
                    Text(if (pack == Pack.TEXT) "Русский и английский" else "Расшифровка аудиозаписей")
                    if (state == null) Text("Проверка…") else {
                        Text(when {
                            state.ready -> "Доступно офлайн"
                            state.used > 0 -> "Установлено частично · ${context.size(state.used)}"
                            else -> "Не установлен"
                        },color = if (state.ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        PackageActions(pack,state)
                    }
                }
            }
        }
    }
}
