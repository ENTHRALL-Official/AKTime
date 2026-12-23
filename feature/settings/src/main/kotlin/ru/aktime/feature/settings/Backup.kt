package ru.aktime.feature.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.*
import org.koin.compose.koinInject
import ru.aktime.core.files.localFile
import ru.aktime.core.model.*
import ru.aktime.core.preferences.*

@Composable internal fun BackupScreen(options:List<Option<*>>) {
    val prefs=koinInject<Personalization>()
    val store=koinInject<Workbook>() as? CopyStore ?: return
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var secret by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<Pair<Uri,StudyCopy>?>(null) }
    var settings by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    fun run(action:suspend (CharArray)->String) {
        val password=secret.toCharArray()
        busy=true
        scope.launch {
            try { status=withContext(Dispatchers.IO) { action(password) } }
            catch(e:CancellationException) { throw e }
            catch(e:Exception) {
                status=if(e.message=="task collision") "В телефоне есть другие версии заданий. Записи оставлены без изменений."
                else "Проверьте пароль, доступ к файлу и свободное место. Копия должна быть создана в AKTime."
            } finally { password.fill(' ');busy=false }
        }
    }
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if(uri!=null) run { password ->
            val snapshot=store.snapshot(prefs.exportSettings())
            val refs=Regex("[a-f0-9]{64}[.][a-z0-9]{2,5}")
            val ids=(snapshot.records.flatMap { it.fields.values+it.id }+snapshot.tasks.map { it.material })
                .flatMap { text -> refs.findAll(text).map { it.value } }.distinct()
                .filter { runCatching { localFile(context,it).isFile }.getOrDefault(false) }
            require(ids.size<=2048 && ids.sumOf { localFile(context,it).length() }<=512L*1024*1024)
            checkNotNull(context.contentResolver.openOutputStream(uri,"wt")).use { out ->
                StudyArchive.export(out,password,snapshot.copy(files=ids)) { localFile(context,it).readBytes() }
            }
            "Копия создана · файлов ${ids.size}"
        }
    }
    val open=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) run { password ->
            val data=checkNotNull(context.contentResolver.openInputStream(uri)).use {
                StudyArchive.read(it,password) { _,_-> }
            }
            withContext(Dispatchers.Main) { pending=uri to data }
            "Копия проверена"
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text("Задания, записи модулей, вложения и настройки. Расписание загружается заново. Доступ к группам остаётся на телефоне.")
        OutlinedTextField(secret,{secret=it.take(256)},Modifier.fillMaxWidth(),enabled=!busy,
            label={Text("Пароль от 12 символов")},singleLine=true,visualTransformation=PasswordVisualTransformation())
        Text("Сохраните пароль отдельно. Восстановить его нельзя.",style=MaterialTheme.typography.bodyMedium)
        Button({ export.launch("AKTime.aktime") },enabled=!busy && secret.length>=12) {Text("Создать копию")}
        OutlinedButton({open.launch(arrayOf("*/*"))},enabled=!busy && secret.length>=12) {Text("Проверить и восстановить")}
        if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if(status.isNotEmpty()) Text(status)
    }
    pending?.let { (uri,data) ->
        AlertDialog(onDismissRequest={pending=null},title={Text("Добавить недостающие записи?")},
            text={Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Задания · ${data.tasks.size}\nЗаписи · ${data.records.size}\nФайлы · ${data.files.size}")
                Text("Существующие записи сохранятся.")
                Row { Checkbox(settings,{ settings=it });Text("Заменить настройки и группу из копии") }
            }},
            dismissButton={TextButton({pending=null}){Text("Отмена")}},
            confirmButton={TextButton({
                pending=null
                val restoreOptions=settings
                run { password ->
                    val dir=java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(),"verified").toFile()
                    try {
                        val verified=checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                            StudyArchive.read(input,password) { id,bytes ->
                                localFile(context,id)
                                File(dir,id).writeBytes(bytes)
                            }
                        }
                        require(verified==data)
                        data.files.forEach { id ->
                            val dest=localFile(context,id)
                            if(!dest.exists()) {
                                dest.parentFile?.mkdirs()
                                java.nio.file.Files.move(File(dir,id).toPath(),dest.toPath())
                            }
                        }
                        store.restoreMissing(verified)
                        if(restoreOptions) prefs.importSettings(verified.settings,options)
                        "Восстановление завершено"
                    } finally { dir.deleteRecursively() }
                }
            }) {Text("Добавить")}})
    }
}
