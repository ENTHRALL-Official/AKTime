package ru.aktime.feature.catalog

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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.*
import androidx.compose.ui.layout.WindowInsetsRulers
import androidx.compose.ui.platform.LocalContext
import org.koin.dsl.module
import org.koin.dsl.navigation3.navigation
import ru.aktime.core.guide.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val moduleHelp = mapOf(
    "changes" to "help-01",
    "catchup" to "help-03",
    "planner" to "help-04",
    "debts" to "help-05",
    "exams" to "help-06",
    "practice" to "help-07",
    "materials" to "help-08",
    "commute" to "help-09",
    "shifts" to "help-10",
    "thesis" to "help-11",
    "review" to "help-12",
    "support" to "help-13",
    "contacts" to "help-14",
    "budget" to "help-15",
    "reader" to "help-16",
    "career" to "help-20",
    "ai" to "help-21"
)

object Feature : AkFeature {
    override val id = "catalog"
    override val title = "Модули"
    override val icon = Art.drawable.ic_widgets
    override val root = CatalogKey
    override val defaultOrder = 90
    override val isRequired = true
    override val settings = listOf(Opt.quietStart,Opt.quietEnd)
    override val koinModule = module {
        navigation<CatalogKey> { Catalog() }
        navigation<ConfigureKey> { Configure(it.id) }
        navigation<ModuleKey> { key ->
            val feature = LocalRegistry.current.modules.find { it.id == key.id }
            val nav = LocalNavigator.current
            if (feature == null) Button(nav::back) { Text("Модуль недоступен · назад") }
            else if (feature !in LocalRegistry.current.enabled(LocalProfile.current)) Configure(feature.id)
            else Column(Modifier.widthIn(max=920.dp).fillMaxSize().fitInside(WindowInsetsRulers.Ime.current)) {
                Top(feature.title, "module/${feature.id}") {
                    Action(Art.drawable.ic_info,"Справка") {
                        val help = moduleHelp[feature.id]
                        nav.push(if(feature.topic=="app" && help!=null) GuideKey(questionId=help) else GuideKey(feature.topic))
                    }
                    Action(Art.drawable.ic_tune,"Параметры") { nav.push(ConfigureKey(feature.id)) }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) { feature.Screen(key) }
            }
        }
    }
}

@Composable private fun Top(title:String, anchor:String?=null, actions:@Composable RowScope.()->Unit={}) {
    val nav = LocalNavigator.current
    val density=androidx.compose.ui.platform.LocalDensity.current
    val width=androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width/density.density
    val narrow=width/density.fontScale < 320f
    val heading=if(!narrow) title else when(title) {
        "Догнать после пропуска" -> "Пропуски"
        "Работа по сменам" -> "Смены"
        "Дорога и корпуса" -> "Дорога"
        "Курсовая и диплом" -> "Диплом"
        "Стипендии и поддержка" -> "Помощь"
        "Чтение и озвучка" -> "Чтение"
        "Долги и пересдачи" -> "Долги"
        "Куда обратиться" -> "Контакты"
        "До стипендии" -> "Бюджет"
        "Первая работа" -> "Работа"
        "План недели" -> "План"
        else -> title
    }
    Row(Modifier.fillMaxWidth().padding(horizontal=8.dp).heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically) {
        if(nav.stack.size>1) Action(Art.drawable.ic_arrow_back,"Назад",onClick=nav::back)
        val target = if (anchor == null) Modifier else Modifier.tourAnchor(anchor)
        Text(heading,Modifier.weight(1f).then(target).padding(horizontal=4.dp).semantics {
            heading()
            if(narrow) contentDescription=title
        },style=if(narrow) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleLarge)
        actions()
    }
}

internal val kits = linkedMapOf(
    "Первокурсник" to "today,contacts,commute,guide,changes,materials",
    "Работаю и учусь" to "shifts,planner,commute,changes,budget,tasks,today",
    "Сессия" to "exams,review,debts,tasks,materials,planner,today",
    "Практика" to "practice,materials,guide,contacts,reader,career,today",
    "Выпускник" to "thesis,career,exams,review,materials,today",
    "Староста" to "changes,contacts,today",
    "Минимализм" to ""
)

@Composable private fun Catalog() {
    val nav = LocalNavigator.current
    val registry = LocalRegistry.current
    val p = LocalProfile.current
    val prefs = koinInject<Personalization>()
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var kit by rememberSaveable { mutableStateOf("") }
    var undo by rememberSaveable { mutableStateOf<List<String>?>(null) }
    val tour = LocalTourTarget.current
    val tourRow = tour?.id?.takeIf { it.startsWith("catalog/row/") }?.substringAfterLast('/')
    val entries = if (tourRow == null) registry.catalog(p) else registry.available.filterNot { it == Feature }
    val options = registry.available.filterNot { it == Feature }
    val answers by koinInject<GuideRepository>().answers.collectAsStateWithLifecycle(emptyList())
    val hiddenHelp = remember(p[Opt.hidden]) { p[Opt.hidden].mapNotNull { moduleHelp[it] }.toSet() }
    val hits by produceState(emptyList<GuideAnswer>(),answers,query,hiddenHelp) {
        value = if(query.isBlank()) emptyList() else withContext(Dispatchers.Default) {
            GuideSearch(answers.filterNot { it.id in hiddenHelp }).find(query).take(5)
        }
    }
    val visibleQuery = if (tourRow == null) query else ""
    val groups = remember(visibleQuery,entries) {
        val words=mapOf("tasks" to "дз домашка задания дедлайн","commute" to "автобус дорога кабинет корпус как добраться",
            "catchup" to "пропустил болел догнать прогул","exams" to "экзамен зачёт билеты","contacts" to "справка куда идти общага",
            "support" to "стипуха деньги льготы","materials" to "файлы методички лекции конспекты","debts" to "хвосты пересдать",
            "reader" to "голос слушать озвучить","changes" to "отмена перенесли заменили",
            "review" to "карточки запомнить","career" to "резюме вакансии","planner" to "окна свободное время",
            "shifts" to "подработка график","ai" to "ии нейросеть ассистент чат deepseek gemini aitunnel openrouter groq агент помощник")
        entries.filter { (it.title + " " + words[it.id].orEmpty()+" "+ (it as? ModuleFeature)?.let { f -> f.description+" "+f.category }.orEmpty()).searchKey().contains(visibleQuery.searchKey()) }
            .groupBy { (it as? ModuleFeature)?.category ?: "Основные" }
    }
    val enabled = registry.enabled(p)
    val notes by koinInject<Workbook>().notes.collectAsStateWithLifecycle(emptyList())
    val counts = remember(notes,p) { notes.filter { it.forStudent(p.group,p.subgroup) }.groupingBy { it.module }.eachCount() }
    val listState = rememberLazyListState()
    val rowIndex = if (tourRow == null) -1 else groups.entries.flatMap { (title, features) ->
        listOf("group/$title") + features.map { it.id }
    }.indexOf(tourRow)
    LaunchedEffect(rowIndex) {
        if (rowIndex >= 0) listState.scrollToItem(rowIndex)
    }
    Column(Modifier.widthIn(max=840.dp).fillMaxSize().imePadding()) {
        Top("Модули") { TextButton({ kit="+" }) { Text("Наборы") } }
        OutlinedTextField(visibleQuery,{query=it},Modifier.fillMaxWidth().padding(horizontal=16.dp).tourAnchor("catalog/search"),
            placeholder={ Text("Модуль или вопрос АКТ") },singleLine=true,leadingIcon={ Glyph(Art.drawable.ic_search) },
            trailingIcon={ if(query.isNotEmpty()) Action(Art.drawable.ic_close,"Очистить поиск"){query=""} })
        LazyColumn(Modifier.fillMaxSize(),state=listState,contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            undo?.takeIf { tourRow == null }?.let { saved ->
                item("undo","undo") { TextButton({scope.launch {
                    prefs.configure(saved[0].split(',').filter(String::isNotEmpty).toSet(),saved[1],saved[2],order=saved[3])
                    undo=null
                }}) { Text("Отменить применение набора") } }
            }
            items(if (tourRow == null) hits else emptyList(),key={"answer/"+it.id},contentType={"guide"}) { a ->
                TextButton({nav.push(GuideKey(questionId=a.id))}) { Text(a.title) }
            }
            if(hits.isEmpty() && groups.isEmpty()) item("empty","label"){
                Text("Ничего не найдено")
                TextButton(onClick={ nav.push(ModuleManagerKey) }) { Text("Управление модулями") }
            }
            groups.forEach { (title,features) ->
                item("group/$title","label") { Text(title,Modifier.padding(top=8.dp).semantics { heading() },style=MaterialTheme.typography.titleMedium) }
                items(features,key={it.id},contentType={"module"}) { f ->
                    Panel(Modifier.fillMaxWidth().tourAnchor("catalog/row/${f.id}")) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Row(Modifier.weight(1f).clickable(enabled = f in enabled) { nav.push(f.root) }
                                .heightIn(min=56.dp).padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                                Glyph(f.icon,tint=MaterialTheme.colorScheme.primary)
                                Column(Modifier.padding(start=12.dp)) {
                                    Text(f.title,style=MaterialTheme.typography.titleMedium)
                                    if (f !in enabled) Text("Отключён",style=MaterialTheme.typography.labelMedium)
                                    if(f is ModuleFeature) {
                                        Text(f.description,style=MaterialTheme.typography.bodyMedium)
                                        counts[f.id]?.let { Text("Записей · $it",style=MaterialTheme.typography.labelMedium) }
                                    }
                                }
                            }
                            Action(Art.drawable.ic_tune,"Настроить · ${f.title}") { nav.push(ConfigureKey(f.id)) }
                        }
                    }
                }
            }
        }
    }
    if(kit.isNotEmpty()) {
        val chosen = kits[kit]?.split(',')?.filter(String::isNotEmpty).orEmpty()
        val hidden = options.filter { !it.isRequired && it.id !in chosen }
        val pins = (registry.mandatory.map { it.id }.filter { it!=Feature.id || p[Opt.catalogTab] } + chosen).distinct().take(5)
        fun names(list:List<AkFeature>) = list.joinToString { it.title }.ifEmpty { "нет" }
        AlertDialog(onDismissRequest={kit=""},title={Text(if(kit=="+") "Наборы" else kit)},text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if(kit=="+") kits.keys.forEach { label -> TextButton({kit=label}) { Text(label) } }
                else Text("На панели\n"+names(registry.available.filter { it.id in pins })+
                    "\n\nВключатся\n"+names(options.filter { it !in enabled && it !in hidden })+
                    "\n\nСкроются\n"+names(hidden.filter { it in enabled })+"\n\nДанные сохранятся.")
            }
        },confirmButton={if(kit!="+") TextButton({scope.launch {
            undo=listOf(p[Opt.hidden].joinToString(","),p[Opt.pins],p[Opt.start],p[Opt.tabs])
            prefs.configure(hidden.map { it.id }.toSet(),pins.joinToString(","),p[Opt.start].takeIf { it in pins } ?: "schedule")
            kit=""
        }}){Text("Применить")}},dismissButton={TextButton({kit=""}){Text("Отмена")}})
    }
}

@Composable private fun Toggle(label:String, checked:Boolean, onChange:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked,role=Role.Switch,onValueChange=onChange).heightIn(min=52.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f))
        Switch(checked,null)
    }
}

@Composable private fun Configure(id:String) {
    val r=LocalRegistry.current
    val p=LocalProfile.current
    val nav=LocalNavigator.current
    val f=r.available.find { it.id==id } ?: return
    val scope=rememberCoroutineScope()
    val prefs=koinInject<Personalization>()
    val context=LocalContext.current
    val enabled = f in r.enabled(p)
    var error by rememberSaveable { mutableStateOf("") }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if(ok && f is ModuleFeature) scope.launch { prefs.set(f.notices,true) }
        else error="Уведомления выключены в Android. Разрешите их в настройках приложения."
    }
    Column(Modifier.widthIn(max=680.dp).fillMaxSize()) {
        Top(f.title)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            if(f is ModuleFeature) Text(f.description)
            val widget=f.widgets.any { it in r.home(p) } && r.enabled(p).any { it.id=="today" }
            Text(listOf(if(enabled) "Включён" else "Скрыт",if(f in r.visible(p)) "На панели" else "Без вкладки",
                if(widget) "В «Сегодня»" else "Без виджета").joinToString(" · "),style=MaterialTheme.typography.bodyMedium)
            var confirm by rememberSaveable { mutableStateOf(false) }
            if(confirm) HiddenBusyWarning(p,{confirm=false}) { scope.launch { prefs.moduleEnabled(id,false);confirm=false } }
            if(!f.isRequired) Toggle("Включить модуль",enabled) { on -> scope.launch {
                if(!on && id in busyModules) confirm=true else prefs.moduleEnabled(id,on)
            } }
            if(f !in r.mandatory && enabled) Toggle("На панели",f in r.visible(p)) { on ->
                if(on && r.visible(p).size>=5) error="Уже пять вкладок. Сначала открепите другую."
                else scope.launch {
                    val pins = if(on) (r.visible(p).map { it.id }+id+r.pinned(p)).distinct() else r.pinned(p)-id
                    prefs.set(Opt.pins,pins.joinToString(","))
                }
            }
            if(f is ModuleFeature) {
                if(enabled) Button({ if(nav.stack.getOrNull(nav.stack.lastIndex-1)==f.root) nav.back() else nav.push(f.root) }) { Text("Открыть") }
                (f.settings+Feature.settings).forEach { o ->
                    when(o) {
                        is Flag -> {
                            if(o==f.notices) Text("Сводка новых записей при фоновой проверке. Android может задержать её. Общие часы тишины ниже.")
                            Toggle(o.title,p[o]) { on ->
                                error=""
                                if(o==f.notices && on && android.os.Build.VERSION.SDK_INT>=33)
                                    permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                else scope.launch { prefs.set(o,on) }
                            }
                        }
                        is Choice -> Picker(o.title,o.items.toList(),p[o]) { scope.launch { prefs.set(o,it) } }
                        is NumberOption -> Picker(o.title,o.values.map { it to it.toString() },p[o]) { scope.launch { prefs.set(o,it) } }
                        else -> Unit
                    }
                }
                f.ExtraSettings()
                if(enabled && p[f.size]!="off") f.widgets.forEach { widget -> key(widget.id) { widget.Content() } }
                TextButton({scope.launch { prefs.reset(f.settings) }}) { Text("Сбросить параметры модуля") }
            } else if(enabled) Button({nav.push(f.root)}) { Text("Открыть") }
            if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
        }
    }
}

@Composable private fun <T> Picker(title:String, values:List<Pair<T,String>>, selected:T, set:(T)->Unit) {
    var show by remember { mutableStateOf(false) }
    OutlinedButton({show=true},Modifier.fillMaxWidth()) { Text(title+" · "+values.find { it.first==selected }?.second.orEmpty()) }
    GlassDropdownMenu(show,{show=false}) { values.forEach { (value,label) ->
        DropdownMenuItem({Text(label)},{show=false;set(value)})
    } }
}
