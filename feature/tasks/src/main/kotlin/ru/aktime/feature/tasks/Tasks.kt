package ru.aktime.feature.tasks

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.WindowInsetsRulers
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import ru.aktime.core.preferences.*
import ru.aktime.core.model.*
import java.time.*
import androidx.activity.compose.BackHandler
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.lazy.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import androidx.navigation3.runtime.NavKey
import org.koin.androidx.compose.koinViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import org.koin.dsl.navigation3.navigation
import ru.aktime.core.designsystem.*
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.navigation.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import androidx.compose.ui.text.style.TextDecoration

@Serializable data object Tasks : NavKey
object Feature : AkFeature {
    override val id = "tasks"
    override val title = "Задания"
    override val icon = Art.drawable.ic_task_alt
    override val root = Tasks
    override val defaultOrder = 2
    override val settings = Opt.tasks
    override val widgets = listOf(TasksWidget)
    override val koinModule = module {
        viewModel { TaskVm(get(), get(), get()) }
        navigation<Tasks> { TaskRoute() }
        navigation<NewTaskKey> { TaskRoute(seed=it) }
    }
}
@OptIn(ExperimentalCoroutinesApi::class)
class TaskVm(private val repo: ScheduleRepository, prefs: Personalization, private val clock: CollegeClock) : ViewModel() {
    val tasks = repo.tasks
    val subjects = combine(prefs.flow.map { it.group }.distinctUntilChanged(),
        clock.minutes.map { it.toLocalDate() }.distinctUntilChanged()) { id, d -> id to d }
        .flatMapLatest { (id, date) -> repo.weeks(id,date.minusMonths(2),date.plusMonths(2)) }
        .map { weeks -> weeks.flatMap { w -> w.lessons.map { it.subject } }.distinctBy { it.lowercase() }.sorted() }
    fun newTask(p: Profile): Assignment {
        val today = clock.now().toLocalDate()
        val due = when(p[Opt.due]) {
            "week" -> today.plusWeeks(1)
            "today" -> today
            "tomorrow" -> today.plusDays(1)
            else -> null
        }
        return Assignment(title = "", due = due?.toString())
    }
    fun save(task: Assignment) { if (task.title.isNotBlank()) viewModelScope.launch { repo.save(task) } }
    suspend fun saveSeries(item:Assignment) {
        val series=buildList {
            add(item)
            if(item.id==0L && item.repeatWeeks>0 && item.due!=null)
                for(index in 1..3) add(item.copy(due=LocalDate.parse(item.due).plusWeeks(index.toLong()).toString(),checked=emptySet(),repeatWeeks=0))
        }
        repo.saveAll(series)
    }
    fun delete(task: Assignment) { viewModelScope.launch { repo.remove(task) } }
    fun today() = clock.now().toLocalDate()
}

object TasksWidget : HomeWidgetProvider {
    override val id = "tasks.upcoming"
    override val title = "Задания"
    @Composable override fun Content() {
        val vm: TaskVm = koinViewModel()
        val tasks by vm.tasks.collectAsStateWithLifecycle(emptyList())
        val p = LocalProfile.current
        val nav = LocalNavigator.current
        val pending = tasks.ordered("due", true)
        val list = pending.take(p[Opt.count])
        val pulse = rememberPulse()
        Panel(Modifier.fillMaxWidth().clickable { pulse(); nav.select(Tasks) }) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Glyph(Art.drawable.ic_task_alt, tint = MaterialTheme.colorScheme.primary)
                    Text(title, Modifier.weight(1f).padding(horizontal = 10.dp), style = MaterialTheme.typography.titleLarge)
                    if (pending.isNotEmpty()) Text(pending.size.toString(), color = MaterialTheme.colorScheme.primary)
                    Glyph(Art.drawable.ic_chevron_right)
                }
                if (p[Opt.privacy]) Text("Подробности скрыты") else if (list.isEmpty()) Text("Заданий нет", color = MaterialTheme.colorScheme.onSurfaceVariant)
                if(!p[Opt.privacy]) list.forEach { item -> TaskLine(item, vm.today(), { vm.save(item.copy(done = !item.done)) }) { nav.select(Tasks) } }
            }
        }
    }
}

@Composable
private fun TaskRoute(vm: TaskVm = koinViewModel(),seed:NewTaskKey?=null) {
    val nav=LocalNavigator.current
    val snackbar=remember { SnackbarHostState() }
    var writing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    if(failed) AlertDialog(onDismissRequest={failed=false},text={Text("Не удалось записать задание. Попробуйте снова.")},
        confirmButton={TextButton({failed=false}) { Text("Понятно") }})
    val scope=rememberCoroutineScope()
    val book=org.koin.compose.koinInject<Workbook>()
    val notes by book.notes.collectAsStateWithLifecycle(emptyList())
    var bulk by rememberSaveable { mutableStateOf(false) }
    var picked by rememberSaveable { mutableStateOf(emptyList<Long>()) }
    var quick by rememberSaveable { mutableStateOf("") }
    fun finish(items:List<Assignment>) {
        items.forEach { vm.save(it.copy(done=true)) }
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if(snackbar.showSnackbar("Готово · ${items.size}","Отменить")==SnackbarResult.ActionPerformed)
                items.forEach { vm.save(it) }
        }
    }
    val p = LocalProfile.current
    val tasks by vm.tasks.collectAsStateWithLifecycle(emptyList())
    val pulse = rememberPulse()
    val subjects by vm.subjects.collectAsStateWithLifecycle(emptyList())
    var editId by rememberSaveable { mutableStateOf<Long?>(if(seed!=null) 0L else null) }
    val today = vm.today()
    val groups = remember(tasks,p,today) {
        tasks.ordered(p[Opt.sort], !p[Opt.completed]).groupBy { task ->
            when (p[Opt.groupBy]) {
                "day" -> when {
                    task.done -> "Готово"
                    task.due==null -> "Без срока"
                    task.due.orEmpty()<today.toString() -> "Просрочено"
                    else -> task.due.orEmpty().displayDate(today)
                }
                "subject" -> task.subject.ifBlank { "Без предмета" }
                else -> ""
            }
        }
    }
    Box(Modifier.widthIn(max = 680.dp).fillMaxSize().padding(horizontal = 16.dp)) {
        Column {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Heading("Задания",Modifier.weight(1f).padding(vertical=12.dp))
                if(tasks.isNotEmpty()) TextButton({bulk=!bulk;picked=emptyList()}) {Text(if(bulk)"Отмена" else "Выбрать")}
            }
            if(bulk) {
                TextButton({
                    finish(tasks.filter { !it.done && it.id in picked })
                    bulk=false;picked=emptyList()
                },enabled=picked.isNotEmpty()) { Text("Выполнить · ${picked.size}") }
            } else OutlinedTextField(quick,{quick=it},singleLine=true,label={Text("Быстрое задание")},
                modifier=Modifier.fillMaxWidth().padding(bottom=8.dp),trailingIcon={
                    Action(Art.drawable.ic_done_all,"Добавить строку",quick.isNotBlank()) {
                        vm.save(vm.newTask(p).copy(title=quick.trim()));quick=""
                    }
                })
            if (groups.isEmpty()) Empty("Заданий нет", Art.drawable.ic_done_all)
            val gap = LocalRhythm.current.gap
            LazyColumn(verticalArrangement = Arrangement.spacedBy(gap), contentPadding = PaddingValues(bottom = 96.dp)) {
                groups.forEach { (title, entries) ->
                    if (title.isNotEmpty()) item("group-$title","header") {
                        Text(title, Modifier.padding(top = 8.dp).semantics { heading() }, fontWeight = FontWeight.Medium)
                    }
                    items(entries, key = { it.id }, contentType = { "task" }) { task ->
                        Panel(Modifier.animateItem().fillMaxWidth()) {
                            if(bulk) Row(verticalAlignment=Alignment.CenterVertically) {
                                Checkbox(task.id in picked,{on-> picked=if(on)picked+task.id else picked-task.id },enabled=!task.done)
                                Text(task.title)
                            } else Column {
                                TaskLine(task,today,{ if(task.done)vm.save(task.copy(done=false)) else finish(listOf(task)) }) { editId=task.id }
                                val linked=notes.filter { it.module=="materials" && (it.id==task.material || it["task"]==task.id.toString()) }
                                if("materials" !in p[Opt.hidden]) linked.forEach { m ->
                                    TextButton({nav.push(ModuleKey("materials",m.id))}) {Text(m.title)}
                                }
                                if(!task.done && task.due.orEmpty().isNotEmpty() && task.due.orEmpty()<today.toString() && "debts" !in p[Opt.hidden])
                                    TextButton({nav.push(ModuleKey("debts",text=task.id.toString()))}) {Text("В пересдачи")}
                            }
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar,Modifier.align(Alignment.BottomCenter).padding(bottom=84.dp))
        FloatingActionButton(onClick = { pulse(); editId = 0L },
            modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = 16.dp).tourAnchor("tasks/add"),
            containerColor = MaterialTheme.colorScheme.primary) { Glyph(Art.drawable.ic_add, label = "Добавить задание") }
    }
    editId?.let { id ->
        val task = if (id == 0L) vm.newTask(p) else tasks.find { it.id == id }
        fun close() {editId=null;if(seed!=null)nav.back()}
        val draft=if(seed!=null && task!=null)task.copy(subject=seed.subject,due=seed.due ?: task.due,title=seed.title) else task
        if(draft!=null) TaskEditor(draft,subjects,today,{ item ->
            pulse()
            if(!writing) {
                writing=true
                scope.launch {
                    try {
                        vm.saveSeries(item)
                        close()
                    } catch(e:kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch(_:Exception) {
                        failed=true
                    } finally { writing=false }
                }
            }
        }, {vm.delete(draft);close()}, ::close, if("materials" in p[Opt.hidden])emptyList() else notes.filter { it.module=="materials" })
    }
}

@Composable
fun TaskLine(item: Assignment, today: LocalDate, toggle: () -> Unit, edit: () -> Unit) {
    val date = remember(item.due) { item.due?.let(LocalDate::parse) }
    val meta = remember(item.subject, date) { listOfNotNull(item.subject.takeIf { it.isNotEmpty() }, date?.label()).joinToString(" · ") }
    val pulse = rememberPulse()
    Row(Modifier.fillMaxWidth().clickable { pulse(); edit() }.padding(end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = item.done, onCheckedChange = { pulse(); toggle() },
            modifier = Modifier.semantics { contentDescription = if (item.done) "Вернуть в работу · ${item.title}" else "Отметить выполненным · ${item.title}" })
        Column(Modifier.weight(1f)) {
            Text((if(item.priority)"★  " else "")+item.title, fontWeight = FontWeight.Medium, textDecoration = if (item.done) TextDecoration.LineThrough else null)
            if(item.steps.isNotEmpty()) Text("Шаги · ${item.checked.size} из ${item.steps.size}",style=MaterialTheme.typography.bodySmall)
            if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.bodySmall,
                color = if (!item.done && date != null && date < today) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskEditor(item: Assignment, suggestions: List<String>, today: LocalDate,
               save: (Assignment) -> Unit, delete: () -> Unit, dismiss: () -> Unit, materials:List<Note> = emptyList()) {
    var priority by rememberSaveable {mutableStateOf(item.priority)}
    var steps by rememberSaveable {mutableStateOf(item.steps.joinToString("\n"))}
    var checked by rememberSaveable {mutableStateOf(item.checked.toList())}
    var weekly by rememberSaveable {mutableStateOf(false)}
    var material by rememberSaveable {mutableStateOf(item.material)}
    var options by rememberSaveable {mutableStateOf(item.steps.isNotEmpty())}
    val lines=steps.lines().map(String::trim).filter(String::isNotEmpty)
    var title by rememberSaveable { mutableStateOf(item.title) }
    var subject by rememberSaveable { mutableStateOf(item.subject) }
    var notes by rememberSaveable { mutableStateOf(item.notes) }
    var due by rememberSaveable { mutableStateOf(item.due) }
    var choose by rememberSaveable { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    GlassBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fitInside(WindowInsetsRulers.Ime.current).verticalScroll(rememberScrollState())
            .padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Heading(if (item.id == 0L) "Новое задание" else "Задание", Modifier.weight(1f))
                if (item.id != 0L) Action(Art.drawable.ic_delete,"Удалить") { confirm = true }
            }
            OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("Что сделать") })
            OutlinedTextField(subject, { subject = it }, Modifier.fillMaxWidth(), label = { Text("Предмет") })
            val matches = suggestions.filter { it.contains(subject, true) && it != subject }.take(40)
            if (matches.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(matches, key = { it }, contentType = { "subject" }) { name ->
                    SuggestionChip(onClick = { subject = name }, label = { Text(name, Modifier.widthIn(max = 240.dp)) })
                }
            }
            OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text("Подробности") })
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { choose = true }, modifier = Modifier.weight(1f)) {
                    Glyph(Art.drawable.ic_calendar_today)
                    Text(due?.let { LocalDate.parse(it).label() } ?: "Без срока", Modifier.padding(start = 8.dp))
                }
                if (due != null) Action(Art.drawable.ic_close, "Убрать срок") { due = null }
            }
            TextButton({options=!options}) {Text(if(options)"Свернуть" else "Приоритет, шаги и материалы")}
            if(options) {
                Row(verticalAlignment=Alignment.CenterVertically) { Checkbox(priority,{priority=it});Text("Важное") }
                if(item.id==0L && due!=null) Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(weekly,{weekly=it});Text("Ещё три раза через неделю")
                }
                OutlinedTextField(steps,{steps=it;checked=emptyList()},label={Text("Шаги по одному в строке")},modifier=Modifier.fillMaxWidth())
                lines.forEachIndexed { i,step -> Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(i in checked,{checked=if(it)checked+i else checked-i});Text(step)
                } }
                materials.sortedByDescending { it["subject"]==subject }.forEach { m ->
                    FilterChip(material==m.id,{material=if(material==m.id)"" else m.id},{Text(m.title)})
                }
            }
            Button(enabled = title.isNotBlank(), onClick = { save(item.copy(title=title,subject=subject,notes=notes,due=due,
                priority=priority,steps=lines,checked=checked.toSet(),material=material,repeatWeeks=if(weekly && due!=null)1 else 0)) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Сохранить") }
        }
    }
    if (choose) DateDialog(due?.let(LocalDate::parse) ?: today, { choose = false }) { due = it.toString() }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Удалить задание?") },
        confirmButton = { TextButton(onClick = delete) { Text("Удалить") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Отмена") } })
}
