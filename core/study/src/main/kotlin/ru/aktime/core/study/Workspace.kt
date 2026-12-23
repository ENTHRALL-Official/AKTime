package ru.aktime.core.study

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import ru.aktime.core.designsystem.*
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.model.*
import ru.aktime.core.preferences.*
import ru.aktime.core.navigation.*
import java.time.*
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.toClipEntry
import android.content.ClipData
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import ru.aktime.core.guide.*
import java.util.UUID

class Workspace(val module: ModuleFeature, val key: ModuleKey, val profile: Profile, val now: LocalDateTime,
    val notes:List<Note>, val tasks:List<Assignment>, val weeks:List<Week>, val answers:List<GuideAnswer>,
    val nav: Navigator, val repo:ScheduleRepository, val book:Workbook, val scope:CoroutineScope,
    val scroll:ScrollState, val feedback:(String)->Unit) {
    val today = now.toLocalDate()
    fun enabled(id:String) = id !in profile[Opt.hidden]
    fun stored(id:String) = notes.filter { it.module==id && it.forStudent(profile.group,profile.subgroup) }
    fun constraints(id:String) = if(profile[Opt.keepBusy] || enabled(id)) stored(id) else emptyList()
    fun records(id:String=module.id) = if (!enabled(id)) emptyList() else stored(id)
    val mine = records()
    fun slots(day:LocalDate) = weeks.onDate(day)?.slots(day,profile.subgroup,day.toString() in profile.shortDays)
    fun link(id:String, ref:String="",text:String="") = nav.push(ModuleKey(id,ref,text))
    fun guide(id:String) = nav.push(GuideKey(questionId=id))
    fun perform(action:suspend ()->Unit) {
        scope.launch {
            try { action() }
            catch(e:CancellationException) { throw e }
            catch(_:Exception) { feedback("Не удалось сохранить. Проверьте свободное место и повторите.") }
        }
    }
    fun save(note:Note) = perform { book.put(note) }
    fun edit(note: Note, vararg fields: Pair<String, String>) = perform {
        book.updateNote(note) { it.change(*fields) }
    }
    fun drop(note:Note) = perform { book.remove(note.module,note.id) }
    fun add(title:String,vararg fields:Pair<String,String>,id:String=UUID.randomUUID().toString(),target:String=module.id) =
        save(Note(target,id,title,mapOf(*fields)))
}

abstract class StudyModule(id:String,title:String,icon:Int,description:String,category:String,topic:String,
    options:List<Option<*>> = emptyList()) : ModuleFeature(id,title,icon,description,category,topic,options) {
    @Composable abstract fun Workspace.Page()

    @Composable override fun Screen(key:ModuleKey) {
        val book=koinInject<Workbook>()
        val repo=koinInject<ScheduleRepository>()
        val p=LocalProfile.current
        val clock=koinInject<CollegeClock>()
        val now by clock.minutes.collectAsStateWithLifecycle(clock.now())
        val monday=now.toLocalDate().monday()
        val flow=remember(p.group,monday) { repo.weeks(p.group,monday.minusMonths(12),monday.plusMonths(12)) }
        val weeks by flow.collectAsStateWithLifecycle(null)
        val notes by book.notes.collectAsStateWithLifecycle(null)
        val tasks by repo.tasks.collectAsStateWithLifecycle(emptyList())
        val answers by koinInject<GuideRepository>().answers.collectAsStateWithLifecycle(emptyList())
        val nav=LocalNavigator.current
        val scope=rememberCoroutineScope()
        val scroll=rememberScrollState()
        var status by rememberSaveable { mutableStateOf("") }
        val data=notes
        val timetable=weeks
        if(data==null || timetable==null) { LinearProgressIndicator(Modifier.fillMaxWidth());return }
        val workspace=remember(key,p,now,data,tasks,timetable,answers) {
            Workspace(this,key,p,now,data,tasks,timetable,answers,nav,repo,book,scope,scroll) { status=it }
        }
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal=16.dp,vertical=8.dp),
            verticalArrangement=Arrangement.spacedBy(LocalRhythm.current.gap)) {
            CompositionLocalProvider(LocalStudyDay provides workspace.today) { workspace.Page() }
            Spacer(Modifier.height(20.dp))
        }
        if(status.isNotEmpty()) AlertDialog(onDismissRequest={status=""},text={Text(status)},confirmButton={TextButton({status=""}){Text("Закрыть")}})
    }
}

private val LocalStudyDay=compositionLocalOf { LocalDate.now(ZoneId.of("Europe/Moscow")) }

class Draft(private val data:SnapshotStateMap<String,String>,val seed:Map<String,String>) {
    operator fun get(key:String)=data[key] ?: seed[key].orEmpty()
    operator fun set(key:String,value:String) { data[key]=value }
    fun load(n:Note) { data.clear();data.putAll(n.fields);data["id"]=n.id;data["title"]=n.title }
    fun clear() { data.clear() }
    fun number(key:String,default:Int=0)=this[key].toIntOrNull() ?: default
    fun day(key:String="date")=LocalDate.parse(this[key])
    fun note(module:String,title:String=this["title"],id:String=this["id"].ifBlank { UUID.randomUUID().toString() }) =
        Note(module,id,title.trim(),(seed+data.toMap())-setOf("title","id"))
    @Composable fun Input(key:String,label:String,number:Boolean=false,lines:Int=1) {
        OutlinedTextField(this[key],{ this[key]=it },Modifier.fillMaxWidth(),label={Text(label)},
            keyboardOptions=KeyboardOptions(keyboardType=if(number) KeyboardType.Decimal else KeyboardType.Text),
            minLines=lines)
    }
    @Composable fun Date(key:String="date",label:String="Дата") {
        var open by rememberSaveable { mutableStateOf(false) }
        OutlinedButton({open=true}) { Glyph(Art.drawable.ic_calendar_today);Text("  $label · "+this@Draft[key].displayDate(LocalStudyDay.current)) }
        if(open) DateDialog(day(key),{open=false}) { this@Draft[key]=it.toString();open=false }
    }
    @Composable fun Pick(key:String,label:String,values:List<String>) {
        var open by rememberSaveable { mutableStateOf(false) }
        Box {
            OutlinedButton({open=true}) { Text(label+" · "+this@Draft[key].ifBlank { "Выбрать" }) }
            DropdownMenu(open,{open=false}) {
                values.distinct().forEach { s -> DropdownMenuItem({Text(s)},{this@Draft[key]=s;open=false}) }
            }
        }
    }
}

@Composable fun draft(vararg pairs: Pair<String,String>):Draft {
    val values=rememberSaveable(saver=mapSaver(
        save={ map:SnapshotStateMap<String,String> -> map.toMap() },
        restore={ raw -> raw.map { it.key to it.value.toString() }.toMutableStateMap() }
    )) { mutableStateMapOf<String,String>() }
    return Draft(values,mapOf(*pairs))
}

@Composable fun BoxCard(title:String, detail:String="",body:@Composable ColumnScope.()->Unit={}) {
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(title,Modifier.semantics { heading() },style=MaterialTheme.typography.titleMedium)
            val subtitle=detail.trim { it.isWhitespace() || it=='·' }
            if(subtitle.isNotEmpty()) Text(subtitle,style=MaterialTheme.typography.bodyMedium)
            body()
        }
    }
}

@Composable fun Fold(title:String,start:Boolean=false,body:@Composable ColumnScope.()->Unit) {
    var open by rememberSaveable { mutableStateOf(start) }
    Panel(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clickable { open=!open }.heightIn(min=56.dp).padding(horizontal=16.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            Glyph(if(open) Art.drawable.ic_arrow_upward else Art.drawable.ic_arrow_downward,label=if(open)"Свернуть" else "Развернуть")
        }
        if(open) Column(Modifier.padding(start=16.dp,end=16.dp,bottom=16.dp),verticalArrangement=Arrangement.spacedBy(8.dp),content=body)
    }
}

@Composable fun Do(label:String, enabled:Boolean=true, action:()->Unit) {
    val pulse=rememberPulse()
    Button({pulse();action()},enabled=enabled,modifier=Modifier.heightIn(min=48.dp)) { Text(label) }
}
@Composable fun Go(label:String,action:()->Unit) {
    val pulse=rememberPulse()
    TextButton({pulse();action()},Modifier.heightIn(min=48.dp)) { Text(label) }
}
@Composable fun Tick(label:String,value:Boolean,action:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().toggleable(value,role=Role.Checkbox,onValueChange=action).heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(48.dp),contentAlignment=Alignment.Center) { Checkbox(value,null) }
        Text(label)
    }
}
@Composable fun Workspace.Delete(n:Note) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    Go("Удалить") { confirm=true }
    if(confirm) AlertDialog(onDismissRequest={confirm=false},title={ Text("Удалить запись?") },
        confirmButton={TextButton({confirm=false;drop(n)}){Text("Удалить")}},
        dismissButton={TextButton({confirm=false}){Text("Отмена")}})
}
@Composable fun CopyText(text:String) {
    val clipboard=LocalClipboard.current
    val scope=rememberCoroutineScope()
    Go("Скопировать") { scope.launch { clipboard.setClipEntry(ClipData.newPlainText("AKTime",text).toClipEntry()) } }
}
@Composable fun Timer(id:String,minutes:Int) {
    var end by rememberSaveable(id) { mutableLongStateOf(0) }
    var remaining by remember { mutableLongStateOf(0) }
    LaunchedEffect(end) {
        do {
            remaining=((end-System.currentTimeMillis()+999)/1000).coerceAtLeast(0)
            if(remaining>0) delay(1000)
        } while(remaining>0)
    }
    if(end==0L) Do("Старт · $minutes мин") { end=System.currentTimeMillis()+minutes*60000L }
    else {
        Text(if(remaining==0L) "Время вышло" else "%02d:%02d".format(remaining/60,remaining%60),style=MaterialTheme.typography.headlineMedium)
        Go("Сбросить таймер") {end=0}
    }
}
