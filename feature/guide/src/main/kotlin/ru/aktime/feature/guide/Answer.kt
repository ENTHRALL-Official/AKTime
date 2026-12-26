package ru.aktime.feature.guide

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.catch
import org.koin.compose.koinInject
import ru.aktime.core.designsystem.*
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.guide.*
import ru.aktime.core.model.*
import ru.aktime.core.navigation.*
import ru.aktime.core.preferences.*
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId

internal fun GuideAnswer.evidence() = section + if(page>0) " · PDF, стр. $page" else ""
internal fun GuideAnswer.link() = url + if(page>0 && type=="pdf") "#page=$page" else ""

@Composable internal fun Answer(a:GuideAnswer,all:List<GuideAnswer>,repo:GuideRepository,book:Workbook) {
    val context=LocalContext.current
    val nav=LocalNavigator.current
    val profile=LocalProfile.current
    val tasksEnabled=LocalRegistry.current.enabled(profile).any { it.id=="tasks" }
    val scope=rememberCoroutineScope()
    val pulse=rememberPulse()
    var confirm by rememberSaveable(a.id) { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable(a.id) { mutableStateOf(emptyList<String>()) }
    var loading by remember { mutableStateOf(false) }
    val outdated=a.needsReview(LocalDate.now(ZoneId.of("Europe/Moscow")))
    fun operate(action:suspend ()->Unit) {
        if(loading) return
        pulse()
        scope.launch {
            loading=true
            try { action() }
            catch(e:CancellationException) { throw e }
            catch(_:IOException) { message="Не удалось получить проверенную копию. Проверьте сеть, свободное место и повторите." }
            catch(_:Exception) { message="Не удалось выполнить действие. Попробуйте ещё раз." }
            finally { loading=false }
        }
    }
    fun open(intent:Intent) {
        try { context.startActivity(intent) }
        catch(_:Exception) { message="Не найдено приложение для открытия. Попробуйте другой просмотрщик." }
    }
    fun site(url:String) {
        if(isGuideUrl(url.substringBefore('#'))) open(Intent(Intent.ACTION_VIEW,Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
        else message="Ссылка недоступна. Проверьте страницу раздела АКТ."
    }
    val mime=if(a.type=="docx") "application/vnd.openxmlformats-officedocument.wordprocessingml.document" else "application/pdf"
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { target ->
        if(target!=null) operate {
            val original=repo.local(a.documentId) ?: throw IOException()
            withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(original)?.use { input ->
                    context.contentResolver.openOutputStream(target)?.use { output -> input.copyTo(output) } ?: throw IOException()
                } ?: throw IOException()
            }
            message="Файл сохранён"
        }
    }
    LaunchedEffect(a.id) {
        try { repo.visit(a.id) }
        catch(e:CancellationException) { throw e }
        catch(_:Exception) { message="Не удалось сохранить историю." }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(start=16.dp,end=16.dp,bottom=24.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Heading(a.title)
        if(outdated) {
            Panel(Modifier.fillMaxWidth(),border=BorderStroke(1.dp,MaterialTheme.colorScheme.outline)) {
                Column(Modifier.padding(16.dp)) {
                    Text("Требуется уточнение",style=MaterialTheme.typography.titleMedium)
                    Text(a.warning.ifBlank { "Срок проверки истёк. Сверьте сведения с АКТ." })
                    Text("Сохранённая редакция от ${a.checked}. Проверьте условия, сроки и суммы перед обращением.")
                }
            }
        }
        Text(a.answer,style=MaterialTheme.typography.bodyLarge)
            if(a.steps.isNotEmpty()) Text("Сначала · "+a.steps.first(),style=MaterialTheme.typography.titleMedium)
            Text(if(a.savedOriginal) "Ответ и копия доступны без сети" else "Текст ответа доступен без сети",style=MaterialTheme.typography.labelMedium)
        Text(a.scope,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
        if(a.official) {
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text(a.sourceTitle,style=MaterialTheme.typography.titleMedium)
                    var expand by rememberSaveable(a.id) { mutableStateOf(false) }
                        TextButton({expand=!expand}) { Text(if(expand) "Свернуть источник" else "Сведения об источнике") }
                        if(expand) Text(a.evidence())
                    Button({site(a.link())},Modifier.fillMaxWidth().heightIn(min=48.dp)) { Text("Открыть оригинал") }
                    if(a.type!="html") {
                        if(a.savedOriginal) {
                            Text(if(a.archived) "Сохранена предыдущая редакция" else "Оригинал доступен офлайн")
                            OutlinedButton({operate {
                                val uri=repo.local(a.documentId) ?: throw IOException()
                                open(Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                            }},enabled=!loading) { Text("Открыть копию") }
                        }
                        if(!a.savedOriginal || a.archived) OutlinedButton({ operate {
                            repo.download(a.documentId)
                            if(a.form) message="Бланк загружен. Откройте копию или сохраните файл для заполнения."
                        }},enabled=!loading) {
                            Text(if(a.form)"Скачать бланк" else "Загрузить оригинал")
                        }
                        if(a.savedOriginal) OutlinedButton({export.launch("AKT-${a.documentId}.${a.type}")},
                            enabled=!loading) { Text("Сохранить в файлы") }
                        if("reader" !in profile[Opt.hidden]) OutlinedButton({operate {
                            val uri=repo.local(a.documentId)?.toString() ?: a.url
                            nav.push(ModuleKey("reader",ref=uri))
                        }},enabled=!loading) { Text("Режим чтения") }
                    }
                    if(expand) { Text("${a.publisher} · ${a.revision}\nПроверено ${a.checked} · следующая проверка до ${a.expires}",
                        style=MaterialTheme.typography.bodySmall)
                    if(a.verified!="") Text("Копия совпала · "+a.verified)
                    if(a.sourceUrl!=a.url || outdated) TextButton({site(a.sourceUrl)}) { Text("Страница раздела АКТ") }
                    TextButton({operate {
                        message=if(repo.refresh(a.documentId)) "Содержимое совпадает с проверенной редакцией."
                            else "Источник не подтверждён. Проверьте страницу АКТ или повторите позже."
                    }},enabled=!loading) { Text("Проверить источник") } }
                    if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        } else Text("Подсказка AKTime",
            style=MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FilterChip(a.favorite,{operate { repo.favorite(a.id) }},
                {Text(if(a.favorite) "В избранном" else "В избранное")},Modifier.heightIn(min=48.dp))
            FilterChip(a.saved,{operate { repo.save(a.id) }},
                {Text(if(a.saved) "Ответ сохранён" else "Сохранить офлайн")},Modifier.heightIn(min=48.dp))
            if("ai" !in profile[Opt.hidden]) OutlinedButton({ nav.push(ModuleKey("ai","guide/${a.id}",a.title)) },
                Modifier.heightIn(min=48.dp)) { Text("Спросить ИИ") }
        }
        if(a.saved) Text("Короткий ответ отмечен в разделе «Офлайн». Оригинал загружается отдельно.")
        if(a.steps.isNotEmpty()) {
            Section("Что сделать")
            a.steps.forEachIndexed { i,text ->
                val id=a.actionIds[i]
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(id in selected,{ add ->
                        selected=if(add)selected+id else selected-id
                    },Modifier.semantics { contentDescription=text })
                    Text(text,Modifier.weight(1f))
                }
            }
            if(tasksEnabled) {
                Button({confirm="tasks"},enabled=selected.isNotEmpty() && !loading) {Text("Добавить в дела")}
            }
        }
        if(a.contact.isNotBlank()) {
            Section("Куда обратиться")
            Text(listOf(a.contact,a.address).filter(String::isNotBlank).joinToString("\n"))
            if(a.phone.isNotBlank()) OutlinedButton({ confirm="call" }) {Text("Набрать ${a.phone}")}
        }
        val links=a.related.mapNotNull { id -> all.find { it.id==id } }
        if(links.isNotEmpty()) Section("Связанные вопросы")
        links.forEach { other ->
            QuestionRow(other.title,"") {nav.push(GuideKey(other.topicId,other.id))}
        }
    }

    if(confirm!="") {
        val importing=confirm=="tasks"
        val steps=a.actionIds.zip(a.steps).filter { it.first in selected }
        AlertDialog(onDismissRequest={confirm=""},title={Text(if(importing)"Добавить в задания?" else "Открыть набор номера?")},
            text={Text(if(importing)steps.joinToString("\n") { it.second } else a.contact+" · "+a.phone,
                Modifier.verticalScroll(rememberScrollState()))},
            dismissButton={TextButton({confirm=""}) {Text("Отмена")}},
            confirmButton={TextButton({
                confirm=""
                if(importing) operate {
                    steps.forEach { (id,label) ->
                        book.importTask("guide/${a.id}/$id",Assignment(title=label,notes=a.sourceTitle+" · "+a.evidence()+"\n"+a.link()))
                    }
                    selected=emptyList()
                    message="Пункты в заданиях. Повторные записи пропущены."
                } else open(Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",a.phone,null)))
            }) { Text(if(importing)"Добавить" else "Продолжить") }})
    }
    if(message!="") AlertDialog(onDismissRequest={message=""},text={Text(message)},
        confirmButton={TextButton({message=""}) { Text("Готово") }})
}
