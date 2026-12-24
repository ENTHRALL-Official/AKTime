package ru.aktime.feature.today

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
import androidx.compose.ui.draw.clip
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

@Serializable data object Today : NavKey
object Feature : AkFeature {
    override val id = "today"
    override val title = "Сегодня"
    override val icon = Art.drawable.ic_dashboard
    override val defaultOrder = 0
    override val root = Today
    override val settings = Opt.today
    override val koinModule = module {
        viewModel { TodayVm(get(), get(), get()) }
        navigation<Today> { TodayRoute() }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class TodayVm(repo: ScheduleRepository, prefs: Personalization, clock: CollegeClock) : ViewModel() {
    val now = clock.minutes.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), clock.now())
    val week = combine(now.map { it.toLocalDate() }.distinctUntilChanged(),
        prefs.flow.map { it.group }.distinctUntilChanged()) { d, id -> d to id }
        .flatMapLatest { (d, id) -> repo.weeks(id,d,d).map { it.onDate(d) } }
}

@Composable
private fun TodayRoute(vm: TodayVm = koinViewModel()) {
    val now by vm.now.collectAsStateWithLifecycle()
    val date = now.toLocalDate()
    val cached by vm.week.collectAsStateWithLifecycle(null)
    val p = LocalProfile.current
    val week = cached?.takeIf { it.monday == date.monday().toString() && it.group == p.group }
    val registry = LocalRegistry.current
    val book=org.koin.compose.koinInject<Workbook>()
    val notes by book.notes.collectAsStateWithLifecycle(emptyList())
    val widgets = remember(p, registry,notes,date) {
        val keys=notes.filter { it.forStudent(p.group,p.subgroup) && it["done"]!="true" }.map { it.module }.toSet()
        registry.home(p).filter { w ->
            val owner=registry.modules.firstOrNull { w in it.widgets }
            owner==null || owner.id in keys
        }
    }
    val rhythm = LocalRhythm.current
    val colors = MaterialTheme.colorScheme
    val label = remember(date) {
        date.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, d MMMM", java.util.Locale.forLanguageTag("ru")))
            .replaceFirstChar { it.uppercase() }
    }
    val meta = listOfNotNull(p.name, week?.let { if (p[Opt.parity]) (if (it.even) "Чётная" else "Нечётная") else null },
        week?.let { if (p[Opt.weekNo]) "Неделя ${it.number}" else null }).joinToString("  ·  ")
    val day = remember(week, now, p.subgroup, p.shortDays) {
        digest(week, now, p.subgroup, date.toString() in p.shortDays)
    }
    val repo=org.koin.compose.koinInject<ScheduleRepository>()
    val tasks by repo.tasks.collectAsStateWithLifecycle(emptyList())
    val nav=LocalNavigator.current
    var more by rememberSaveable { mutableStateOf(false) }
    val actions=remember(day,notes,p,tasks,now) {
        val visible=registry.enabled(p).filter { it !is ModuleFeature || !p[it.sensitive] }.associateBy { it.id }
        val personal=notes.filter { it.forStudent(p.group,p.subgroup) && it["done"]!="true" }
        buildList<Pair<String,NavKey>> {
            fun action(id:String,label:String) { visible[id]?.let {
                val target=if(id in setOf("commute","changes","planner","shifts")) ModuleKey(id,date.toString()) else it.root
                add(label to target)
            } }
            if(!p[Opt.privacy]) {
                val route=personal.activeRoute()
                if(route!=null) day.slots.nextDeparture(now)?.bell?.let { bell ->
                    val exit=date.atTime(bell.start).minusMinutes(listOf("minutes","buffer").sumOf { route[it].toLongOrNull() ?: 0L })
                    val minutes=Duration.between(now,exit).toMinutes()
                    if(minutes<=120) action("commute",if(minutes<=0) "Пора выходить" else "Выйти через $minutes мин")
                }
                personal.firstOrNull { it.module=="changes" && it["date"]==date.toString() }?.let { action("changes",it.title) }
                tasks.ordered("due",true).firstOrNull { it.priority || it.due.orEmpty().let { dateStr -> dateStr!="" && dateStr<=date.toString() } }?.let {
                    action("tasks",(it.due?.displayDate(date) ?: "Важно")+" · "+it.title)
                }
                personal.filter { it.module in setOf("debts","exams","shifts","planner") && it["date"]==date.toString() }
                    .sortedBy { it["start"] }.forEach { action(it.module,listOf(it.title,it["start"],it["state"]).filter(String::isNotBlank).joinToString(" · ")) }
            }
        }.distinct().take(3)
    }
    LazyColumn(Modifier.widthIn(max = 704.dp).fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(rhythm.gap)) {
        item("header","header") {
            val header = if (p[Opt.preset] == "glass") {
                Modifier.fillMaxWidth().glassSurface(24.dp).padding(horizontal = 14.dp, vertical = 12.dp)
            } else Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
            Column(header) {
                Heading(label)
                p.weekdayLabel(date.dayOfWeek)?.let {
                    Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleMedium)
                }
                Text(meta, Modifier.padding(top = 4.dp), color = colors.onSurfaceVariant)
            }
        }
        item("summary","summary") { Summary(day, now) }
        if(actions.isNotEmpty()) item("urgent","actions") {
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal=12.dp)) {
                    actions.forEach { (label,root) ->
                        TextButton({nav.push(root)},Modifier.fillMaxWidth().heightIn(min=48.dp)) {
                            Text(label,Modifier.weight(1f))
                            Glyph(Art.drawable.ic_chevron_right)
                        }
                    }
                }
            }
        }
        if (day.slots.isNotEmpty()) item("plan","plan") { Agenda(day, now) }
        items(if(more) widgets else widgets.take(2), key = { "widget-" + it.id }, contentType = { it.id }) { widget ->
            Box(if (rhythm.motion == "full") Modifier.fillMaxWidth().animateItem() else Modifier.fillMaxWidth()) {
                widget.Content()
            }
        }
        if(widgets.size>2) item("more","toggle") {
            TextButton({more=!more}) { Text(if(more) "Свернуть" else "Ещё виджеты · ${widgets.size-2}") }
        }
    }
}

@Composable
private fun Summary(day: DayDigest, now: LocalDateTime) {
    val c = MaterialTheme.colorScheme
    val slots = day.slots
    val title = when (day.phase) {
        Phase.BEFORE -> "Начало в ${slots.firstNotNullOf { it.bell }.start}"
        Phase.CLASS -> "Идёт занятие"
        Phase.BREAK -> "Перемена"
        Phase.AFTER -> "На сегодня всё"
        Phase.OFFLINE -> "Ждём расписание"
        Phase.FREE -> "День без пар"
        Phase.UNTIMED -> "Есть пары без времени"
    }
    Panel(Modifier.fillMaxWidth().tourAnchor("today/summary")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Glyph(when(day.phase) {
                    Phase.AFTER, Phase.FREE -> Art.drawable.ic_done_all
                    Phase.OFFLINE -> Art.drawable.ic_calendar_month
                    else -> Art.drawable.ic_schedule
                }, tint = c.primary)
                Text(title, Modifier.weight(1f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                if (slots.isNotEmpty()) Text("${day.done} / ${slots.size}",
                    color = c.primary, fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { contentDescription = "Завершено занятий ${day.done} из ${slots.size}" })
            }
            if (slots.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    slots.forEach { slot ->
                        val value = when {
                            slot.finished(now) -> 1f
                            slot.current(now) -> requireNotNull(slot.bell).progress(now.toLocalTime())
                            else -> 0f
                        }
                        Box(Modifier.weight(1f).height(7.dp).clip(RoundedCornerShape(50)).background(c.surfaceContainerHighest)) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(value).background(c.primary))
                        }
                    }
                }
                val last = slots.last().bell?.end
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Stat("Пары", day.lessons.toString())
                    if (day.hasUnknown) {
                        Stat("Занятия", slots.size.toString())
                    } else {
                        Stat("На занятиях", minutesLabel(day.minutes))
                    }
                    if (last != null) Stat("Конец", last.toString())
                }
            }
        }
    }
}

@Composable
private fun RowScope.Stat(label: String, value: String) {
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Agenda(day: DayDigest, now: LocalDateTime) {
    val c = MaterialTheme.colorScheme
    val pulse = rememberPulse()
    val ms = LocalRhythm.current.ms
    var full by rememberSaveable(now.toLocalDate().toString()) { mutableStateOf(false) }
    val short=day.slots.filterNot { it.finished(now) }.take(2).ifEmpty { day.slots.takeLast(1) }
    val shown=if(full) day.slots else short
    var details by rememberSaveable(now.toLocalDate().toString()) { mutableStateOf<Int?>(null) }
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("План дня", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            if(short.size<day.slots.size) TextButton({full=!full}) {
                Text(if(full) "Только ближайшие" else "Весь день · ${day.slots.size}")
            }
            shown.forEachIndexed { i, slot ->
                val active = slot.current(now)
                val past = slot.finished(now)
                val previous = shown.getOrNull(i-1)?.bell
                val start = slot.bell?.start
                if (previous != null && start != null) {
                    val gap = Duration.between(previous.end, start).toMinutes().toInt()
                    if (gap >= 30 && gap == day.longestBreak) Row(
                        Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        HorizontalDivider(Modifier.weight(1f))
                        Text("Перерыв · ${minutesLabel(gap)}", Modifier.padding(horizontal = 10.dp),
                            color = c.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                        HorizontalDivider(Modifier.weight(1f))
                    }
                }
                val expanded = details == slot.number
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                    pulse()
                    details = if (expanded) null else slot.number
                }.semantics { stateDescription = if (expanded) "Развёрнуто" else "Свёрнуто" }
                    .heightIn(min = 52.dp).padding(vertical = 7.dp), verticalArrangement = Arrangement.Center) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val fg = when { active -> c.primary; past -> c.onSurfaceVariant; else -> c.onSurface }
                        Text(start?.toString() ?: "—", color = fg, fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"))
                        Box(Modifier.size(if (active) 10.dp else 6.dp).background(
                            if (active) c.primary else c.outlineVariant, RoundedCornerShape(50)))
                        Text(slot.courses.joinToString(" / ") { it.title }, Modifier.weight(1f), color = fg,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                        val rooms = slot.courses.flatMap { course -> course.variants.map { it.room } }
                            .filter { it.isNotBlank() }.distinct()
                        if (rooms.isNotEmpty()) Text(rooms.joinToString("\n"), Modifier.widthIn(max = 80.dp),
                            color = if (past) c.onSurfaceVariant else c.primary, fontWeight = FontWeight.Bold)
                    }
                    AnimatedVisibility(expanded, enter = expandVertically(tween(ms)) + fadeIn(tween(ms)),
                        exit = shrinkVertically(tween(ms)) + fadeOut(tween(ms))) {
                        Column(Modifier.padding(top = 8.dp)) {
                            Text(slot.bell?.label ?: "Время не указано", color = c.primary)
                            slot.courses.forEach { course ->
                                if (slot.courses.size > 1) Text(course.title, fontWeight = FontWeight.Bold)
                                course.variants.forEach { item ->
                                    val text = listOfNotNull(item.subgroup?.let { "Подгруппа $it" },
                                        item.teacher, item.kind, item.room, item.building)
                                        .filter { it.isNotBlank() }.joinToString(" · ")
                                    if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodyMedium,
                                        color = c.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
