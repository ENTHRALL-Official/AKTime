package ru.aktime.feature.settings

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
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalDensity
import android.os.Build
import androidx.compose.foundation.selection.toggleable

@Serializable data object Settings : NavKey
object Feature : AkFeature {
    override val id = "settings"
    override val title = "Настройки"
    override val root = Settings
    override val icon = Art.drawable.ic_settings
    override val defaultOrder = 1000
    override val isRequired = true
    override val settings = Opt.look + Opt.navigation
    override val koinModule = module {
        viewModel { SettingsVm(get(), get()) }
        navigation<Settings> { SettingsScreen() }
        navigation<ModuleManagerKey> { SettingsScreen(initialPage="modules") }
    }
}

class SettingsVm(repo: ScheduleRepository, private val prefs: Personalization) : ViewModel() {
    val groups = repo.groups
    fun choose(id: String, name: String, sub: Int) { viewModelScope.launch { prefs.choose(id,name,sub) } }
    fun sub(index: Int) { viewModelScope.launch { prefs.subgroup(index) } }
    fun moduleEnabled(id: String, enabled: Boolean) { viewModelScope.launch { prefs.moduleEnabled(id, enabled) } }
    fun short(date: LocalDate) { viewModelScope.launch { prefs.toggleShort(date.toString()) } }
    fun weekdayLabel(day: DayOfWeek, label: String) { viewModelScope.launch { prefs.setWeekdayLabel(day, label) } }
    fun reset(options: List<Option<*>>) { viewModelScope.launch { prefs.reset(options) } }
    fun <T : Any> set(option: Option<T>, value: T) { viewModelScope.launch { prefs.set(option,value) } }
}

private data class Section(val id: String, val label: String, val icon: Int,
                           val options: List<Option<*>>, val feature: AkFeature? = null)

@Composable
private fun SettingsScreen(vm: SettingsVm = koinViewModel(),initialPage:String="") {
    val openTour = LocalOpenTour.current
    val p = LocalProfile.current
    val registry = LocalRegistry.current
    val sections = remember(registry,p[Opt.hidden]) {
        listOf(Section("look","Внешний вид",Art.drawable.ic_palette,Opt.look),
            Section("nav","Вкладки и модули",Art.drawable.ic_widgets,Opt.navigation)) +
            registry.enabled(p).filter { it.tab != null && it.id != Feature.id && it.id != "catalog" }.map { Section(it.id,it.title,it.icon,it.settings,it) }
    }
    var page by rememberSaveable { mutableStateOf(initialPage) }
    val managerNav=LocalNavigator.current
    var query by rememberSaveable { mutableStateOf("") }
    var search by rememberSaveable { mutableStateOf(false) }
    var reset by rememberSaveable { mutableStateOf(false) }
    var datePicker by rememberSaveable { mutableStateOf(false) }
    var sub by rememberSaveable { mutableStateOf(false) }
    val section = sections.find { it.id == page }
    val gap = LocalRhythm.current.gap
    val all = registry.all.flatMap { it.settings }
    val colors = MaterialTheme.colorScheme
    val weekdayLabelsTitle = "Подписи дней недели"
    fun back() { if(initialPage.isNotEmpty() && page==initialPage) managerNav.back() else if (page.isNotEmpty()) page = "" else { search = false; query = "" } }
    BackHandler(page.isNotEmpty() || search) { back() }
    Column(Modifier.widthIn(max = 680.dp).fillMaxSize().fitInside(WindowInsetsRulers.Ime.current)
        .padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(gap)) {
        Row(Modifier.heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            if (page.isNotEmpty() || search) Action(Art.drawable.ic_arrow_back,"Назад",onClick = ::back)
            if (search && page.isEmpty()) {
                OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.weight(1f),
                    placeholder = { Text("Найти настройку") }, shape = RoundedCornerShape(20.dp),
                    trailingIcon = { Action(Art.drawable.ic_close,"Закрыть поиск",onClick = ::back) })
            } else {
                Heading(section?.label ?: when (page) {
                    "group" -> "Моя группа"
                    "short" -> "Сокращённые дни"
                    "weekdayLabels" -> weekdayLabelsTitle
                    "storage" -> "Хранилище"
                    "backup" -> "Резервная копия"
                        "modules" -> "Управление модулями"
                    else -> "Настройки"
                }, Modifier.weight(1f))
                if (page.isEmpty()) Action(Art.drawable.ic_search, "Поиск") { search = true }
            }
        }
        when (page) {
            "storage" -> ru.aktime.core.files.StorageScreen()
            "backup" -> BackupScreen(all)
            "modules" -> ModuleManager(vm,registry,p)
            "weekdayLabels" -> WeekdayLabels(p, vm::weekdayLabel)
            "group" -> {
                val groups by vm.groups.collectAsStateWithLifecycle(emptyList())
                GroupPicker(groups,p) { id,name,index -> vm.choose(id,name,index); back() }
            }
            "short" -> {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(gap)) {
                    Text("На выбранные даты — пары по 75 минут.", color = colors.onSurfaceVariant)
                    Button(onClick = { datePicker = true }, modifier = Modifier.fillMaxWidth()) { Text("Выбрать дату") }
                    p.shortDays.sorted().forEach { iso ->
                        val date = LocalDate.parse(iso)
                        Panel { Line(date.label() + " · " + date.year, leading = Art.drawable.ic_calendar_today,
                            end = Art.drawable.ic_close) { vm.short(date) } }
                    }
                }
            }
            else -> key(page) {
                val matches: (String) -> Boolean = { it.searchKey().contains(query.searchKey()) }
                val searchOptions = sections.flatMap { it.options }.filter { matches(it.title) }
                val list = section?.options ?: if (search && query.isNotBlank()) searchOptions else emptyList()
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(gap)) {
                    if (section == null) {
                        Panel {
                            if (openTour != null && matches("Гайд обучение")) {
                                Line("Гайд", leading = Art.drawable.ic_menu_book,
                                    modifier = Modifier.tourAnchor("settings/tour"), click = openTour)
                            }
                            if (matches("Моя группа " + p.name)) Line("Моя группа", p.name, Art.drawable.ic_group) { page = "group" }
                            if (matches("Подгруппа")) Line("Подгруппа", if (p.subgroup == 0) "Обе" else p.subgroup.toString(),
                                Art.drawable.ic_school) { sub = true }
                            if (matches("Сокращённые дни звонки")) Line("Сокращённые дни", p.shortDays.size.toString(),
                                Art.drawable.ic_calendar_today) { page = "short" }
                            if (matches(weekdayLabelsTitle)) Line(weekdayLabelsTitle, leading = Art.drawable.ic_calendar_view_day) {
                                page = "weekdayLabels"
                            }
                        }
                        Panel {
                            if (matches("Управление модулями Подключённые модули") && Opt.hidden !in list)
                                Line("Управление модулями",leading=Art.drawable.ic_widgets) { page="modules" }
                            if ("ai" !in p[Opt.hidden] && matches("ИИ помощник настройки агент"))
                                Line("Помощник ИИ",leading=Art.drawable.ic_auto_awesome) {
                                    managerNav.push(ModuleKey("ai","settings","Настройки AKTime"))
                                }
                            if(matches(storageSearch)) Line("Хранилище",leading=Art.drawable.ic_storage) { page="storage" }
                            if(matches("Резервная копия восстановление")) Line("Резервная копия",leading=Art.drawable.ic_menu_book) { page="backup" }
                            sections.filter { matches(it.label) }.forEach { item ->
                                Line(item.label, leading = item.icon) { page = item.id }
                            }
                        }
                        if (search && query.isNotEmpty() && searchOptions.isEmpty() && sections.none { matches(it.label) } &&
                            listOf("Моя группа " + p.name,"Подгруппа","Сокращённые дни звонки",weekdayLabelsTitle,
                                storageSearch,"Резервная копия восстановление","Управление модулями Подключённые модули",
                                "Гайд обучение").none(matches)) Text("Ничего не найдено")
                    }
                    if (page == "look") {
                        Panel(Modifier.fillMaxWidth(), color = colors.primaryContainer) {
                            Column(Modifier.padding(gap), verticalArrangement = Arrangement.spacedBy(gap)) {
                                Text("08:30 – 10:05", color = colors.primary, fontWeight = FontWeight.SemiBold)
                                Text("Компьютерные сети", style = MaterialTheme.typography.titleLarge)
                            }
                        }
                    }
                    if (page == "schedule") {
                        Text("Предпросмотр карточки", style = MaterialTheme.typography.labelLarge,
                            color = colors.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
                        section?.feature?.ChoicePreview(Opt.layout, p[Opt.layout])
                    }
                    if (list.isNotEmpty()) Panel {
                        list.filter { it != Opt.dynamic || Build.VERSION.SDK_INT >= 31 }.forEach { option ->
                            key(option.id) {
                                if(option==Opt.hidden) Line(option.title,leading=Art.drawable.ic_widgets) { page="modules" }
                                else Setting(option,p,registry,vm)
                            }
                        }
                    }
                    section?.feature?.ExtraSettings()
                    if (!search || section != null) {
                        TextButton(onClick = { reset = true }) { Text(if (section == null) "Сбросить оформление и настройки" else "Сбросить раздел") }
                    }
                }
            }
        }
    }
    if (datePicker) DateDialog(ru.aktime.core.common.MoscowClock.now().toLocalDate(), { datePicker = false }) {
        if (it.toString() !in p.shortDays) vm.short(it)
    }
    if (sub) Choices("Подгруппа", listOf("0" to "Обе","1" to "1","2" to "2"),p.subgroup.toString(),{ sub = false }) { vm.sub(it.toInt()) }
    if (reset) AlertDialog(onDismissRequest = { reset = false }, title = { Text("Вернуть исходные настройки?") },
        text = { Text("Группа, сокращённые дни и задания сохранятся.") },
        confirmButton = { TextButton(onClick = { vm.reset(section?.options ?: all); reset = false }) { Text("Сбросить") } },
        dismissButton = { TextButton(onClick = { reset = false }) { Text("Отмена") } })
}

@Composable
private fun WeekdayLabels(profile: Profile, save: (DayOfWeek, String) -> Unit) {
    var editingDay by rememberSaveable { mutableStateOf<DayOfWeek?>(null) }
    var draft by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Panel {
            DayOfWeek.entries.forEach { day ->
                Line(day.label(), profile.weekdayLabel(day).orEmpty()) {
                    draft = profile.weekdayLabel(day).orEmpty()
                    editingDay = day
                }
            }
        }
    }
    editingDay?.let { day ->
        GlassAlertDialog(
            onDismissRequest = { editingDay = null },
            title = { Text(day.label()) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.limitWeekdayLabel() },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Подпись") },
                    singleLine = true,
                    supportingText = { Text("${draft.codePointCount(0, draft.length)} / $WEEKDAY_LABEL_LIMIT · Пустое поле сбрасывает подпись") }
                )
            },
            confirmButton = {
                TextButton(onClick = { save(day, draft); editingDay = null }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { editingDay = null }) { Text("Отмена") } }
        )
    }
}

@Composable
private fun Line(title: String, value: String = "", leading: Int? = null, end: Int = Art.drawable.ic_chevron_right,
                 modifier: Modifier = Modifier, click: () -> Unit) {
    val pulse = rememberPulse()
    Row(modifier.fillMaxWidth().clickable { pulse(); click() }.heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (leading != null) Glyph(leading, tint = MaterialTheme.colorScheme.primary)
        Text(title, Modifier.weight(1f))
        if (value.isNotEmpty()) Text(value, Modifier.widthIn(max = 135.dp), color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodyMedium)
        Glyph(end, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Choices(title: String, choices: List<Pair<String,String>>, current: String,
                    dismiss: () -> Unit, option: Choice? = null, owner: AkFeature? = null, set: (String) -> Unit) {
    val pulse = rememberPulse()
    GlassAlertDialog(onDismissRequest = dismiss, title = { Text(title) }, confirmButton = {},
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                choices.forEach { (key,label) ->
                    Column(Modifier.fillMaxWidth().clickable { pulse(); set(key); dismiss() }) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        RadioButton(current == key, onClick = null)
                        accents[key]?.let { Box(Modifier.size(18.dp).background(it.second,RoundedCornerShape(50))) }
                        Text(label)
                    }
                    if (option != null) owner?.ChoicePreview(option,key)
                    }
                }
            }
        })
}

@Composable
private fun Setting(option: Option<*>, p: Profile, registry: Registry, vm: SettingsVm) {
    var open by rememberSaveable { mutableStateOf(false) }
    when (option) {
        is Choice -> {
            val values = if (option == Opt.start) registry.visible(p).map { it.id to it.title } else option.items.toList()
            val current = if (option == Opt.start) registry.start(p).id else p[option]
            Line(option.title, values.find { it.first == current }?.second.orEmpty()) { open = true }
            if (open) Choices(option.title, values, current, { open = false }, option, registry.tabs.find { option in it.settings }) { vm.set(option,it) }
        }
        is NumberOption -> {
            Line(option.title, p[option].toString()) { open = true }
            if (open) Choices(option.title, option.values.map { "$it" to "$it" }, p[option].toString(), { open = false }) { vm.set(option,it.toInt()) }
        }
        is Flag -> Toggle(option.title,p[option], feedbackOption = option == Opt.haptic || (option == Opt.tap && p[Opt.haptic])) { vm.set(option,it) }
        is Hidden -> {
            Line(option.title, end = if (open) Art.drawable.ic_arrow_upward else Art.drawable.ic_chevron_right) { open = !open }
            if (open) {
                val nav=LocalNavigator.current
                val items = if (option == Opt.hidden) registry.available.map { Triple(it.id,it.title,it.isRequired) }
                    else registry.enabledWidgets(p).map { Triple(it.id,it.title,false) }
                items.forEach { (id,name,locked) ->
                    val owner=registry.modules.firstOrNull { m->m.widgets.any { it.id==id } }
                    if(owner!=null) Line(name,end=Art.drawable.ic_tune) {nav.push(ConfigureKey(owner.id))}
                    else Toggle(name,locked || id !in p[option],!locked) { enabled ->
                        vm.set(option, if (enabled) p[option] - id else p[option] + id)
                    }
                }
            }
        }
        is Order -> {
            val entries = if (option == Opt.tabs) registry.visible(p).map { it.id to it.title } else registry.enabledWidgets(p).map { it.id to it.title }
            Line(option.title, end = if (open) Art.drawable.ic_arrow_upward else Art.drawable.ic_chevron_right) { open = !open }
            if (open) Reorder(p.sorted(entries,option) { it.first }) { vm.set(option,it) }
        }
    }
}

@Composable
private fun Toggle(title: String, on: Boolean, enabled: Boolean = true, feedbackOption: Boolean = false, set: (Boolean) -> Unit) {
    val pulse = rememberPulse(if (feedbackOption) !on else LocalProfile.current[Opt.haptic])
    Row(Modifier.fillMaxWidth().then(if (enabled) Modifier.toggleable(on, role = Role.Switch, onValueChange = { pulse(); set(it) }) else Modifier)
        .heightIn(min = 56.dp).padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        Switch(on, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun Reorder(saved: List<Pair<String,String>>, apply: (String) -> Unit) {
    var entries by remember(saved) { mutableStateOf(saved) }
    val pulse = rememberPulse()
    val step = with(LocalDensity.current) { 56.dp.toPx() }
    fun move(id: String, offset: Int) {
        val index = entries.indexOfFirst { it.first == id }
        val dest = (index + offset).coerceIn(entries.indices)
        entries = entries.toMutableList().apply { add(dest, removeAt(index)) }
    }
    fun commit() { apply(entries.joinToString(",") { it.first }) }
    entries.forEachIndexed { index, (id,label) -> key(id) {
        var drag by remember { mutableFloatStateOf(0f) }
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).zIndex(if (drag != 0f) 1f else 0f)
            .graphicsLayer { translationY = drag }.background(MaterialTheme.colorScheme.surface),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).pointerInput(id,step) {
                detectDragGestures(onDragEnd = { drag = 0f; commit() },
                    onDragCancel = { drag = 0f; entries = saved }) { change, offset ->
                    change.consume()
                    drag += offset.y
                    val direction = if (drag > 0) 1 else -1
                    val dest = entries.indexOfFirst { it.first == id } + direction
                    if (kotlin.math.abs(drag) > step / 2 && dest in entries.indices) {
                        pulse()
                        move(id,direction)
                        drag -= direction * step
                    }
                }
            }, contentAlignment = Alignment.Center) { Glyph(Art.drawable.ic_drag_handle) }
            Text(label, Modifier.weight(1f))
            Action(Art.drawable.ic_arrow_upward, "Выше · $label", index > 0) { move(id,-1); commit() }
            Action(Art.drawable.ic_arrow_downward, "Ниже · $label", index < entries.lastIndex) { move(id,1); commit() }
        }
    } }
}


@Composable
private fun ModuleManager(vm:SettingsVm,registry:Registry,p:Profile) {
    val nav=LocalNavigator.current
    var filter by rememberSaveable { mutableStateOf("") }
    val managed=registry.available.filterNot { it.isRequired }
    val active=registry.enabled(p)
    val groups=remember(filter,registry) {
        managed.filter { it.title.searchKey().contains(filter.searchKey()) }
            .groupBy { (it as? ModuleFeature)?.category ?: "Вкладки" }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Panel(Modifier.fillMaxWidth()) {
            Toggle(Opt.catalogTab.title,registry.showsCatalogTab(p)) { vm.set(Opt.catalogTab,it) }
            Line("Открыть каталог",leading=Art.drawable.ic_widgets) { nav.push(CatalogKey) }
        }
        OutlinedTextField(filter,{filter=it},Modifier.fillMaxWidth(),singleLine=true,
            label={Text("Найти модуль")}, leadingIcon={Glyph(Art.drawable.ic_search)},
            trailingIcon={if(filter.isNotEmpty()) Action(Art.drawable.ic_close,"Очистить"){filter=""}})
        if(groups.isEmpty()) Text("Ничего не найдено")
        groups.forEach { (title,items) ->
            Text(title,style=MaterialTheme.typography.titleMedium, modifier=Modifier.semantics { heading() })
            Panel(Modifier.fillMaxWidth()) {
                items.forEach { f -> key(f.id) {
                    val enabled=f in active
                    var confirm by rememberSaveable { mutableStateOf(false) }
                    if(confirm) HiddenBusyWarning(p,{confirm=false}) { vm.moduleEnabled(f.id,false);confirm=false }
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).heightIn(min=56.dp)
                            .clickable {
                                if(enabled) nav.push(f.root)
                                else vm.moduleEnabled(f.id,true)
                            }.padding(horizontal=12.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                            Glyph(f.icon,tint=if(enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                            Text(f.title,Modifier.padding(start=10.dp))
                        }
                        if(enabled && f is ModuleFeature)
                            Action(Art.drawable.ic_tune,"Настроить · ${f.title}") { nav.push(ConfigureKey(f.id)) }
                        Switch(checked=enabled,onCheckedChange={ on ->
                            if(!on && f.id in busyModules) confirm=true else vm.moduleEnabled(f.id,on)
                        },modifier=Modifier.padding(end=12.dp).semantics { contentDescription=f.title })
                    }
                } }
            }
        }
    }
}

private const val storageSearch = "Хранилище память место загрузки распознавание пакеты речь фото PDF словари очистка"
