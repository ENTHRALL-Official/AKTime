package ru.aktime.feature.materials

import androidx.activity.compose.BackHandler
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
import kotlinx.coroutines.flow.*
import org.koin.compose.koinInject
import ru.aktime.core.common.MoscowClock
import ru.aktime.core.designsystem.*
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.files.*
import ru.aktime.core.model.*
import ru.aktime.core.preferences.*
import ru.aktime.core.navigation.*
import java.time.*
import java.util.UUID

private val wifi = Flag("materials.wifi","Скачивать материалы АКТ по Wi-Fi")
private val auto = Flag("materials.ocr","Распознавать фото при добавлении",false)
private val quota = NumberOption("materials.limit","Лимит копий, МБ",128,listOf(64,128,256,512))
internal const val MATERIAL_TEXT_LIMIT=250_000
internal fun materialText(value:String)=value.take(MATERIAL_TEXT_LIMIT)

internal fun versions(records: List<Note>, root:String):List<Note> = records.filter {
    it.module=="materials" && it.materialRoot()==root
}.sortedByDescending { it.updated }

internal fun matches(item:Note,q:String):Boolean {
    fun String.norm()=lowercase().replace('ё','е').filter(Char::isLetterOrDigit)
    val term=q.norm()
    return term.isBlank() || listOf(item.title,item["subject"],item["text"],item["url"],item["name"])
        .any { it.norm().contains(term) }
}

object Feature : ModuleFeature("materials","Материалы",Art.drawable.ic_menu_book,
    "Конспекты и версии файлов, включая фото доски","Учёба","projects",listOf(wifi,auto,quota)) {
    @Composable override fun Screen(key: ModuleKey) {
        val book=koinInject<Workbook>()
        val repo=koinInject<ScheduleRepository>()
        val all by book.notes.collectAsStateWithLifecycle(emptyList())
        val tasks by repo.tasks.collectAsStateWithLifecycle(emptyList())
        val p=LocalProfile.current
        val now by MoscowClock.minutes.collectAsStateWithLifecycle(MoscowClock.now())
        val today=now.toLocalDate()
        val lesson=LessonRef.parse(key.ref)
        val subject=lesson?.subject ?: key.ref.takeIf { it.startsWith("subject/") }?.removePrefix("subject/").orEmpty()
        val anchor=lesson?.date ?: today
        val weeks by remember(p.group,anchor) { repo.weeks(p.group,anchor.minusDays(7),anchor.plusDays(14)) }
            .collectAsStateWithLifecycle(emptyList())
        val slots=remember(weeks,p.subgroup,p.shortDays) {
            weeks.flatMap { week -> week.lessons.map { it.date }.distinct().flatMap { date ->
                week.slots(LocalDate.parse(date),p.subgroup,date in p.shortDays)
            } }.sortedWith(compareBy({it.date},{it.number}))
        }
        val records=remember(all) { all.filter { it.module=="materials" } }
        val latest=remember(records) { records.latestMaterials() }
        val nav=LocalNavigator.current
        val scope=rememberCoroutineScope()
        val ctx=LocalContext.current
        val current=slots.firstOrNull { it.current(now) }?.courses.orEmpty().map { it.title }
        var term by rememberSaveable { mutableStateOf("") }
        var view by rememberSaveable { mutableStateOf(if(lesson!=null) "К этой паре" else if(subject.isNotBlank()) "По предмету" else "Все") }
        var fav by rememberSaveable { mutableStateOf(false) }
        var target by rememberSaveable { mutableStateOf("") }
        var clearFocus by rememberSaveable { mutableStateOf(false) }
        var storage by rememberSaveable { mutableStateOf(false) }
        val incoming=key.ref.startsWith("https://") || key.ref.matches(localFileId)
        var edit by rememberSaveable { mutableStateOf(key.text.isNotBlank() || incoming) }
        val focus=if(clearFocus) null else records.find { it.id==key.ref }?.materialRoot()
        var report by rememberSaveable { mutableStateOf("") }
        var saving by remember { mutableStateOf(false) }
        BackHandler(enabled=(edit && !saving) || storage) {
            if(edit) edit=false else storage=false
        }
        val found by produceState<List<Note>>(emptyList(),latest,term,fav,current,focus,view,lesson,subject) {
            value=withContext(Dispatchers.Default) {
                latest.filter { note ->
                    if(focus!=null) note.materialRoot()==focus
                    else (!fav || note["star"]=="true") && matches(note,term) && when(view) {
                        "К этой паре" -> lesson?.matchesMaterial(note)==true
                        "По предмету" -> note["subject"].trim().equals(subject.trim(),true)
                        else -> true
                    }
                }.sortedWith(compareByDescending<Note> { it["subject"] in current }.thenByDescending { it.updated })
            }
        }

        if(edit) {
            Editor(records.find { it.id==target },key,slots,now,tasks,!saving,{ if(!saving) edit=false }) { item ->
                saving=true
                scope.launch {
                    try { book.put(item);edit=false;report="Материал сохранён" }
                    catch(e:CancellationException) { throw e }
                    catch(_:Exception) { report="Не удалось сохранить. Повторите." }
                    finally { saving=false }
                }
            }
            if(report.startsWith("Не удалось")) Text(report)
            return
        }
        if(storage) {
            val used by produceState(0L) { value=withContext(Dispatchers.IO) { usage(ctx) } }
            Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                DayHero(icon,"Материалы","Локальные копии","Использовано "+(used/1024)+" КБ · лимит "+p[quota]+" МБ")
                FileAction("К материалам") { storage=false }
            }
            return
        }

        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(16.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            item("header") {
                if(focus!=null) FileAction("К списку материалов") { clearFocus=true }
                else DayHero(icon,"Материалы",if(view=="Все") "Учебная библиотека" else subject,when(view) {
                    "К этой паре" -> lesson?.let { it.date.relativeTo(today)+" · "+lessonNumber(it.number) }.orEmpty()
                    "По предмету" -> "Все сохранённые материалы по предмету"
                    else -> "Конспекты, документы и ссылки по предметам"
                }) {
                    Button({ target="";edit=true;report="" }) { Text("Добавить материал") }
                }
                if(report.isNotBlank()) Text(report,Modifier.padding(top=8.dp))
            }
            if(focus==null) item("filters") {
                Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    if(subject.isNotBlank()) FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        (listOfNotNull(if(lesson!=null) "К этой паре" else null)+listOf("По предмету","Все")).forEach { type ->
                            FilterChip(view==type,{ view=type },{ Text(type) })
                        }
                    }
                    Field("Поиск по материалам",term) { term=it }
                    FilterChip(fav,{fav=!fav},{ Text("Избранное") })
                    if(found.isEmpty()) {
                        Text(when {
                            term.isNotBlank() || fav -> "По выбранным фильтрам ничего нет"
                            view=="К этой паре" -> "К этой паре пока ничего не сохранено"
                            else -> "Здесь появятся сохранённые материалы"
                        })
                        if(view=="К этой паре") FileAction("Показать материалы по предмету") { view="По предмету" }
                    }
                }
            }
            val groups=if(focus!=null || view!="Все") mapOf("" to found) else
                found.groupBy { it["subject"].ifBlank { "Без предмета" } }
            groups.forEach { (label,items) ->
                if(label.isNotBlank()) item("subject/$label") {
                    Text(label,style=MaterialTheme.typography.titleMedium)
                }
                items(items.size,key={items[it].materialRoot()},contentType={"material"}) { index ->
                    val note=items[index]
                    val history=versions(records,note.materialRoot())
                    key(note.id) {
                        Material(note,history,tasks,focus!=null,today,{ target=note.id;edit=true;report="" }) {
                            scope.launch {
                                try { book.put(it) }
                                catch(e:CancellationException) { throw e }
                                catch(_:Exception) { report="Не удалось сохранить. Повторите." }
                            }
                        }
                    }
                }
            }
            if(focus==null) item("more") {
                FlowRow {
                    FileAction("Методички АКТ") { nav.push(GuideKey("projects")) }
                    FileAction("Хранилище") { storage=true }
                }
            }
        }
    }
}

private val localFileId=Regex("[a-f0-9]{64}\\.[a-z0-9]+")
private fun lessonNumber(number:Int)=if(number==0) "Классный час" else "Пара $number"

@Composable private fun Material(note:Note,history:List<Note>,tasks:List<Assignment>,focused:Boolean,today:LocalDate,
                                 edit:()->Unit,save:(Note)->Unit) {
    val nav=LocalNavigator.current
    val readerEnabled="reader" !in LocalProfile.current[Opt.hidden]
    val ctx=LocalContext.current
    var opened by rememberSaveable(focused) { mutableStateOf(focused) }
    var showVersions by rememberSaveable { mutableStateOf(false) }
    var showText by rememberSaveable { mutableStateOf(false) }
    val access by produceState(true,note["source"],opened) {
        if(opened && note["source"].isNotBlank()) value=withContext(Dispatchers.IO) { sourceAvailable(ctx,note["source"]) }
    }
    val kind=when { note["file"].isNotEmpty() -> note["file"].substringAfterLast('.').uppercase()
        note["url"].isNotEmpty() -> "Ссылка"
        else -> "Конспект" }
    val updated=Instant.ofEpochMilli(note.updated).atZone(ZoneId.of("Europe/Moscow")).toLocalDate().toString()
    val subtitle=listOf(note["subject"],note["date"].ifBlank { updated }.displayDate(today),
        note["slot"].ifBlank { note["number"] }.toIntOrNull()?.let(::lessonNumber).orEmpty())
        .filter(String::isNotBlank).joinToString(" · ")
    Panel(Modifier.fillMaxWidth(),color=MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            DayBadge(kind)
            Text(note.title,style=MaterialTheme.typography.titleLarge,modifier=Modifier.semantics { heading() })
            if(subtitle.isNotBlank()) Text(subtitle,color=MaterialTheme.colorScheme.onSurfaceVariant)
            tasks.find { it.id.toString()==note["task"] }?.let { Text("Задание · "+it.title,style=MaterialTheme.typography.labelMedium) }
            if(!opened && note["text"].isNotBlank()) Text(note["text"].take(320),
                maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if(note["file"].isNotBlank()) OpenFile(note["file"],"Открыть файл")
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                val favorite=note["star"]=="true"
                FilterChip(favorite,{ save(note.change("star" to (!favorite).toString())) },
                    { Text(if(favorite) "В избранном" else "В избранное") })
                TextButton({opened=!opened}) { Text(if (opened) "Свернуть" else "Открыть") }
            }
            if (opened) {
                if(!access) Text("Исходный файл недоступен. Копия на месте. Выберите оригинал через «Новая версия».")
                if(note["text"].isNotBlank()) {
                    Text(if(showText || note["text"].length<=1200) note["text"] else note["text"].take(1200)+"…")
                    if(note["text"].length>1200) FileAction(if(showText) "Свернуть текст" else "Показать весь текст") { showText=!showText }
                }
                if(note["url"].isNotBlank()) {
                    androidx.compose.foundation.text.selection.SelectionContainer { Text(note["url"]) }
                    var failed by remember(note["url"]) { mutableStateOf(false) }
                    FileAction("Открыть ссылку") {
                        val uri=android.net.Uri.parse(note["url"])
                        failed=runCatching {
                            require(uri.scheme=="https" && !uri.host.isNullOrBlank() && uri.userInfo==null)
                            ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,uri))
                        }.isFailure
                    }
                    if(failed) Text("Не удалось открыть ссылку. Скопируйте адрес выше.")
                }
                if(readerEnabled && (note["text"].isNotBlank() || note["file"].isNotBlank())) FileAction("Режим чтения") {
                    nav.push(ModuleKey("reader",note["file"],note["text"].take(30000)))
                }
                if("ai" !in LocalProfile.current[Opt.hidden]) FileAction("Разобрать с ИИ") {
                    nav.push(ModuleKey("ai","material/${note.id}",note.title))
                }
                FileAction("Новая версия",action=edit)
                if(history.size>1) FileAction(if(showVersions) "Скрыть историю" else "История версий · ${history.size}") {
                    showVersions=!showVersions
                }
                if(showVersions) history.drop(1).forEachIndexed { i, old ->
                    Text("Версия ${history.size-i-1} · ${old.title}")
                    if(old["file"].isNotBlank()) OpenFile(old["file"],"Открыть эту версию")
                    if(old["text"].isNotBlank()) Text(old["text"].take(300))
                    FileAction("Восстановить как новую") {
                        save(old.copy(id=UUID.randomUUID().toString()).change("previous" to note.id,
                            "star" to note["star"],"root" to note.materialRoot()))
                    }
                }
            }
        }
    }
}

@Composable private fun Editor(note:Note?,key:ModuleKey,slots:List<Slot>,now:LocalDateTime,tasks:List<Assignment>,ready:Boolean,
                                cancel:()->Unit,save:(Note)->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val p=LocalProfile.current
    val lesson=LessonRef.parse(key.ref)
    var title by rememberSaveable { mutableStateOf(note?.title.orEmpty()) }
    var subject by rememberSaveable { mutableStateOf(note?.get("subject") ?: lesson?.subject ?: key.ref.substringAfter("subject/","")) }
    var text by rememberSaveable { mutableStateOf(note?.get("text") ?: materialText(key.text)) }
    var slot by rememberSaveable { mutableStateOf(note?.let { it["slot"].ifBlank { it["number"] } } ?: lesson?.number?.toString().orEmpty()) }
    var date by rememberSaveable { mutableStateOf(note?.get("date") ?: lesson?.date?.toString().orEmpty()) }
    var task by rememberSaveable { mutableStateOf(note?.get("task").orEmpty()) }
    var id by rememberSaveable { mutableStateOf(note?.get("file") ?: key.ref.takeIf { it.matches(localFileId) }.orEmpty()) }
    var source by rememberSaveable { mutableStateOf(note?.get("source").orEmpty()) }
    var name by rememberSaveable { mutableStateOf(note?.get("name").orEmpty()) }
    var url by rememberSaveable { mutableStateOf(note?.get("url") ?: key.ref.takeIf { it.startsWith("https://") }.orEmpty()) }
    var menu by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf("") }
    var downloading by remember { mutableStateOf(false) }
    fun use(file:StoredFile) {
        source=file.source;name=file.name;id=file.id;error=""
        if(title.isBlank()) title=name
    }
    val current=slots.find { it.current(now) }
    fun bind(s:Slot,course:Course) { date=s.date.toString();slot=s.number.toString();subject=course.title;menu="" }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        DayHero(Art.drawable.ic_menu_book,"Материалы",if(note==null) "Новый материал" else "Новая версия")
        Field("Название",title) { title=it }
        Field("Предмет",subject) { subject=it;date="";slot="" }
        current?.courses?.forEach { course ->
            FileAction("Сейчас · ${course.title}") { bind(current,course) }
        }
        FileAction(if(slot=="") "Выбрать пару" else date.displayDate(now.toLocalDate())+" · "+lessonNumber(slot.toIntOrNull() ?: 0)) { menu="slot" }
        if(tasks.isNotEmpty()) FileAction(tasks.find { it.id.toString()==task }?.title ?: "Связать с заданием") { menu="task" }
        Field("Конспект или распознанный текст",text,true) { text=it }
        Field("Ссылка HTTPS",url) { url=it }
        val valid=url.isBlank() || android.net.Uri.parse(url).let { it.scheme=="https" && !it.host.isNullOrBlank() && it.userInfo==null }
        if(!valid) Text("Укажите полную ссылку HTTPS без логина и пароля")
        if (valid && url.isNotBlank() && android.net.Uri.parse(url).host in setOf("arcotel.ru","www.arcotel.ru","sut.ru","www.sut.ru"))
            FileAction("Загрузить файл АКТ",!downloading) {
            downloading=true
            scope.launch {
                try { use(downloadGuide(context,url,p[wifi],p[quota])) }
                catch (e:Exception) { error=failure(e) }
                finally { downloading=false }
            }
        }
        PickFile("Выбрать документ, фото или аудио",p[quota]) { use(it) }
        if(id.isNotEmpty()) {
            Text(name)
            OpenFile(id)
            ExtractText(id,auto=p[auto] && text.isEmpty() && !isVoice(id)) { text=materialText(it) }
            FileAction("Убрать файл из записи") { id="";name="";source="" }
        }
        if(error.isNotBlank()) Text(error)
        FileAction("Сохранить",ready && valid && title.isNotBlank() && (id.isNotBlank() || text.isNotBlank() || url.isNotBlank())) {
            val newId=UUID.randomUUID().toString()
            save(Note("materials",newId,title.trim(),mapOf("text" to text,"subject" to subject,"date" to date,
                "slot" to slot,"task" to task,"file" to id,"name" to name,"source" to source,"url" to url,
                "star" to note?.get("star").orEmpty(),"previous" to note?.id.orEmpty(),
                "root" to note?.get("root").orEmpty().ifBlank { note?.id ?: newId })))
        }
        FileAction("Отмена",action=cancel)
    }
    if(menu.isNotEmpty()) AlertDialog(onDismissRequest={menu=""},title={Text(if(menu=="slot")"Пара" else "Задание")},
        confirmButton={TextButton({menu=""}) {Text("Закрыть")}},text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FileAction("Снять привязку") { if(menu=="slot") {slot="";date=""} else task="";menu="" }
                if(menu=="slot") {
                    if(slots.isEmpty()) Text("Загрузите неделю в расписании")
                    slots.forEach { s -> s.courses.forEach { c -> FileAction("${s.date} · № ${s.number} · ${c.title}") { bind(s,c) } } }
                } else tasks.forEach { t -> FileAction(t.title) {task=t.id.toString();menu=""} }
            }
        })
}
