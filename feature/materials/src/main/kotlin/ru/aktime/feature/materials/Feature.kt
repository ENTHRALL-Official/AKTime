package ru.aktime.feature.materials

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
    it.module=="materials" && it["root"].ifBlank { it.id }==root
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
        val date=now.toLocalDate()
        val weeks by remember(p.group,date) { repo.weeks(p.group,date.minusDays(7),date.plusDays(14)) }
            .collectAsStateWithLifecycle(emptyList())
        val slots=remember(weeks,p.subgroup,p.shortDays) {
            weeks.flatMap { w -> w.lessons.map { it.date }.distinct().flatMap { iso ->
                w.slots(LocalDate.parse(iso),p.subgroup,iso in p.shortDays)
            } }.sortedWith(compareBy({it.date},{it.number}))
        }
        val records=remember(all) { all.filter { it.module=="materials" } }
        val nav=LocalNavigator.current
        val scope=rememberCoroutineScope()
        val ctx=LocalContext.current
        val current=slots.firstOrNull { it.current(now) }?.courses.orEmpty().map { it.title }
        var term by rememberSaveable { mutableStateOf(key.ref.substringAfter("subject/","")) }
        var fav by rememberSaveable { mutableStateOf(false) }
        var target by rememberSaveable { mutableStateOf("") }
        val incoming = key.ref.startsWith("https://") || key.ref.matches(Regex("[a-f0-9]{64}\\.[a-z0-9]+"))
        var edit by rememberSaveable { mutableStateOf(key.text.isNotBlank() || incoming) }
        val selected = records.find { it.id==key.ref }
        val focus = selected?.get("root")?.ifBlank { selected.id }
        androidx.activity.compose.BackHandler(enabled=edit) { edit=false }
        var report by rememberSaveable { mutableStateOf("") }
        val found by produceState<List<Note>>(emptyList(),records,term,fav,current,focus) {
            value=withContext(Dispatchers.Default) {
                records.groupBy { it["root"].ifBlank { it.id } }.values.mapNotNull { list ->
                    list.maxByOrNull { it.updated }?.takeIf { (!fav || it["star"]=="true") && matches(it,term) }
                }.sortedWith(compareByDescending<Note> { it["root"].ifBlank { it.id } == focus }
                    .thenByDescending { it["subject"] in current }.thenByDescending { it.updated })
            }
        }
        val used by produceState(0L,records,edit) { value=withContext(Dispatchers.IO) { usage(ctx) } }
        if (edit) {
            Editor(records.find { it.id==target },key,slots,now,tasks,{ edit=false }) { item ->
                scope.launch {
                    try { book.put(item);edit=false;report="Копия сохранена" }
                    catch (_: Exception) { report="Не удалось сохранить. Повторите." }
                }
            }
            if (report.startsWith("Не удалось")) Text(report)
            return
        }
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(16.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            item("action","action") {
                Field("Поиск по материалам",term) { term=it }
                FileAction(if(fav) "Показать все" else "Избранное") { fav=!fav }
                Button(onClick={ target="";edit=true;report="" },modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)) {
                    Text("Добавить материал")
                }
                Text("Локальные копии · ${used/1024} КБ из ${p[quota]} МБ")
                if(report.isNotBlank()) Text(report)
                FileAction("Методички АКТ") { nav.push(GuideKey("projects")) }
                if (found.isEmpty()) Text(if(term.isNotBlank()) "Попробуйте другое слово" else "Здесь появятся сохранённые материалы")
            }
            items(found.size,key={found[it].id},contentType={"material"}) { i ->
                val note=found[i]
                if(note["subject"] in current) Text("Сейчас",color=MaterialTheme.colorScheme.primary)
                else if(i==0 || found[i-1]["subject"] in current) Text("Недавние",style=MaterialTheme.typography.titleMedium)
                val root=note["root"].ifBlank { note.id }
                val history=versions(records,root)
                Material(note,history,tasks,root==focus,{target=note.id;edit=true;report=""}) {
                    scope.launch {
                        try { book.put(it) }
                        catch (_:Exception) { report="Не удалось сохранить. Повторите." }
                    }
                }
            }
        }
    }
}

@Composable private fun Material(note:Note,history:List<Note>,tasks:List<Assignment>,focused:Boolean,edit:()->Unit,save:(Note)->Unit) {
    val nav=LocalNavigator.current
    val readerEnabled="reader" !in LocalProfile.current[Opt.hidden]
    val ctx=LocalContext.current
    var opened by rememberSaveable(focused) { mutableStateOf(focused) }
    val access by produceState(true,note["source"],opened) {
        if(opened && note["source"].isNotBlank()) value=withContext(Dispatchers.IO) { sourceAvailable(ctx,note["source"]) }
    }
    val kind=when { note["file"].isNotEmpty() -> note["file"].substringAfterLast('.').uppercase()
        note["url"].isNotEmpty() -> "Ссылка"
        else -> "Конспект" }
    val subtitle=listOf(note["subject"],kind,note["date"].ifEmpty { Instant.ofEpochMilli(note.updated).atZone(ZoneId.of("Europe/Moscow")).toLocalDate().toString() },note["slot"].takeIf { it.isNotBlank() }?.let { "№ $it" },
        tasks.find { it.id.toString()==note["task"] }?.title).filterNot { it.isNullOrBlank() }.joinToString(" · ")
    Panel(Modifier.fillMaxWidth().clickable { opened=!opened }) {
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Text(note.title,style=MaterialTheme.typography.titleLarge)
            if(subtitle.isNotBlank()) Text(subtitle)
            Row(verticalAlignment=Alignment.CenterVertically) {
                Checkbox(note["star"]=="true",{ save(note.change("star" to it.toString())) },
                    Modifier.semantics { contentDescription="В избранное · ${note.title}" })
                TextButton({opened=!opened}) { Text(if (opened) "Свернуть" else "Открыть") }
            }
            if (opened) {
                Text("Версий · ${history.size}")
                if(!access) Text("Исходный файл недоступен. Копия на месте. Выберите оригинал через «Новая версия».")
                if(note["text"].isNotBlank()) Text(note["text"])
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
                if(note["file"].isNotBlank()) OpenFile(note["file"],"Открыть сохранённый файл")
                if(readerEnabled && (note["text"].isNotBlank() || note["file"].isNotBlank())) FileAction("Режим чтения") {
                    nav.push(ModuleKey("reader",note["file"],note["text"].take(30000)))
                }
                FileAction("Новая версия",action=edit)
                history.drop(1).forEachIndexed { i, old ->
                    Text("Версия ${history.size-i-1} · ${old.title}")
                    if(old["file"].isNotBlank()) OpenFile(old["file"],"Открыть эту версию")
                    if(old["text"].isNotBlank()) Text(old["text"].take(300))
                    FileAction("Восстановить как новую") {
                        save(old.copy(id=UUID.randomUUID().toString()).change("previous" to note.id,
                            "star" to note["star"],"root" to note["root"].ifBlank { note.id }))
                    }
                }
            }
        }
    }
}

@Composable private fun Editor(note:Note?,key:ModuleKey,slots:List<Slot>,now:LocalDateTime,tasks:List<Assignment>,
                                cancel:()->Unit,save:(Note)->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val p=LocalProfile.current
    var title by rememberSaveable { mutableStateOf(note?.title.orEmpty()) }
    var subject by rememberSaveable { mutableStateOf(note?.get("subject") ?: key.ref.substringAfter("subject/","")) }
    var text by rememberSaveable { mutableStateOf(note?.get("text") ?: materialText(key.text)) }
    var slot by rememberSaveable { mutableStateOf(note?.get("slot").orEmpty()) }
    var date by rememberSaveable { mutableStateOf(note?.get("date").orEmpty()) }
    var task by rememberSaveable { mutableStateOf(note?.get("task").orEmpty()) }
    var id by rememberSaveable { mutableStateOf(note?.get("file") ?: key.ref.takeIf { it.matches(Regex("[a-f0-9]{64}\\.[a-z0-9]+")) }.orEmpty()) }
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
        Text(if(note==null) "Новый материал" else "Новая версия",style=MaterialTheme.typography.titleLarge)
        Field("Название",title) { title=it }
        Field("Предмет",subject) { subject=it;date="";slot="" }
        current?.courses?.forEach { course ->
            FileAction("Сейчас · ${course.title}") { bind(current,course) }
        }
        FileAction(if(slot=="") "Выбрать пару" else "$date · № $slot") { menu="slot" }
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
        FileAction("Сохранить",valid && title.isNotBlank() && (id.isNotBlank() || text.isNotBlank() || url.isNotBlank())) {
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
