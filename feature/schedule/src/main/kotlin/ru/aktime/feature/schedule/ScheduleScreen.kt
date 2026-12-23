package ru.aktime.feature.schedule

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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.material3.pulltorefresh.PullToRefreshBox

internal val LocalEdits=compositionLocalOf<List<Note>> { emptyList() }
private val LocalActions=compositionLocalOf { false }
private val LocalLessonNotes=compositionLocalOf<List<Note>> { emptyList() }

@Composable
internal fun ScheduleRoute(requestedDay:String?=null,vm: ScheduleVm = koinViewModel(
    parameters={ org.koin.core.parameter.parametersOf(requestedDay.orEmpty()) }
)) {
    val now by vm.time.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val data by vm.weeks.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val p = LocalProfile.current
    val focus = selection ?: return
    LaunchedEffect(vm,requestedDay) {
        if(requestedDay!=null) return@LaunchedEffect
        vm.link.pending?.let { date ->
            vm.link.pending = null
            val today = now.toLocalDate()
            vm.day(date, when (date) { today -> 0; today.plusDays(1) -> 1; else -> null })
        }
    }
    val range = focus.range(p.group)
    val weeks = data?.takeIf { it.first == range }?.second.orEmpty()
    BackHandler(enabled = focus.returnMonth != null) { focus.returnMonth?.let(vm::month) }
    val notes by org.koin.compose.koinInject<Workbook>().notes.collectAsStateWithLifecycle(emptyList())
    val edits=remember(notes,p,focus.day) {
        if("changes" in p[Opt.hidden]) emptyList() else notes.filter {
            it.module=="changes" && it.forStudent(p.group,p.subgroup) &&
                focus.day.toString() in setOf(it["date"],it["oldDate"],it["newDate"])
        }.sortedByDescending { it.updated }
    }
    CompositionLocalProvider(LocalEdits provides edits,LocalActions provides true,LocalLessonNotes provides notes) {
        ScheduleScreen(focus, weeks, now, if (range == status.range) status else Load(), vm::day,
            vm::month, vm::shift, vm::reload)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleScreen(focus: ScreenDate, weeks: List<Week>, now: LocalDateTime, load: Load,
                   day: (LocalDate,Int?,YearMonth?) -> Unit, month: (YearMonth) -> Unit,
                   shift: (Long) -> Unit, refresh: () -> Unit) {
    val p = LocalProfile.current
    val today = now.toLocalDate()
    val pulse = rememberPulse()
    val date = focus.day
    val selected = focus.month
    val rhythm = LocalRhythm.current
    var reveal by rememberSaveable(date) { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Slot?>(null) }
    val slots = remember(weeks, date, p.subgroup, p.shortDays) {
        weeks.onDate(date)?.slots(date, p.subgroup, date.toString() in p.shortDays).orEmpty()
    }
    val hasHidden = p[Opt.past] && today == date && slots.any { it.finished(now) }
    val selectedIndex = when {
        selected != null -> 2
        date == today -> 0
        date == today.plusDays(1) -> 1
        else -> -1
    }
    val color = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val low = maxHeight < 320.dp
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 4.dp)) {
            if (focus.returnMonth == null && !low) {
                Segments(listOf("Сегодня","Завтра","Месяц"), selectedIndex) {
                    if (it == 2) month(YearMonth.from(date)) else day(today.plusDays(it.toLong()), it, null)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (focus.returnMonth != null) Action(Art.drawable.ic_arrow_back,"К месяцу") { month(focus.returnMonth) }
                Action(Art.drawable.ic_chevron_left, if (selected == null) "Предыдущая неделя" else "Предыдущий месяц") {
                    if (selected != null) month(selected.minusMonths(1)) else shift(-7)
                }
                TextButton(onClick = { pulse(); if (selected == null) month(YearMonth.from(date)) else day(today,0,null) },
                    modifier = Modifier.weight(1f), contentPadding = PaddingValues(2.dp)) {
                    Text(remember(selected,date) { selected?.label() ?: date.label() }, fontWeight = FontWeight.SemiBold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
                Action(Art.drawable.ic_chevron_right, if (selected == null) "Следующая неделя" else "Следующий месяц") {
                    if (selected != null) month(selected.plusMonths(1)) else shift(7)
                }
                if (hasHidden && selected == null) Action(if (reveal) Art.drawable.ic_visibility_off else Art.drawable.ic_visibility,
                    if (reveal) "Скрыть прошедшие" else "Показать прошедшие") { reveal = !reveal }
            }
            if (selected == null && p[Opt.strip] && focus.returnMonth == null && !low && (this@BoxWithConstraints.maxHeight >= 540.dp || slots.size <= 5)) {
                Days(date, today, p[Opt.weekend]) { pulse(); day(it, null, null) }
                Spacer(Modifier.height(6.dp))
            }
            if(selected==null && LocalActions.current) ScheduleDayActions(date,LocalEdits.current.size)
            if(selected!=null && !low && selected.mondays().any { weeks.onDate(it)==null })
                Text("— нет данных   ·   0 пар нет   ·   • классный час",style=MaterialTheme.typography.labelMedium)
            if(date==today && selected==null && !low && slots.size<=5 && slots.any { it.finished(now) } && slots.none { it.current(now) }) {
                slots.nextDeparture(now)?.bell?.let { bell ->
                    Text("Перемена · до пары ${java.time.Duration.between(now,date.atTime(bell.start)).toMinutes().coerceAtLeast(1)} мин",
                        style=MaterialTheme.typography.labelLarge,color=color.primary)
                }
            }
            if (load.failed && (weeks.isNotEmpty() || selected != null)) {
                TextButton(onClick = refresh) { Glyph(Art.drawable.ic_refresh); Text(if (weeks.isEmpty()) "Повторить загрузку" else "Обновить · сохранённые данные") }
            }
            PullToRefreshBox(isRefreshing = load.loading && weeks.isNotEmpty(), onRefresh = refresh,
                modifier = Modifier.weight(1f).fillMaxWidth()) {
                AnimatedContent(targetState = focus to weeks,
                    contentKey = { it.first.month ?: it.first.day },
                    modifier = Modifier.fillMaxSize(), transitionSpec = {
                        val from = initialState.first
                        val to = targetState.first
                        val direction = if ((to.month?.atDay(1) ?: to.day) < (from.month?.atDay(1) ?: from.day)) -1 else 1
                        val incoming = fadeIn(tween(rhythm.ms))
                        val outgoing = fadeOut(tween(rhythm.ms))
                        when {
                            rhythm.motion != "full" -> incoming togetherWith outgoing
                            (to.month == null) != (from.month == null) ->
                                (incoming + scaleIn(initialScale = .93f, animationSpec = tween(rhythm.ms))) togetherWith outgoing
                            else -> (incoming + slideInHorizontally(tween(rhythm.ms)) { direction * it / 5 }) togetherWith
                                (outgoing + slideOutHorizontally(tween(rhythm.ms)) { -direction * it / 5 })
                        }
                    }, label = "Дата") { (target, cached) ->
                    val targetMonth = target.month
                    if (targetMonth != null) {
                        CalendarGrid(targetMonth, target.day, today, cached) { pulse(); day(it, null, targetMonth) }
                    } else {
                        val d = target.day
                        val week = cached.onDate(d)
                        val list = remember(week, d, p.subgroup, p.shortDays) { week?.slots(d, p.subgroup, d.toString() in p.shortDays).orEmpty() }
                        val hide = d == today && p[Opt.past] && !reveal
                        Box(Modifier.fillMaxSize().pointerInput(d, pulse) {
                            var delta = 0f
                            detectHorizontalDragGestures(onDragStart = { delta = 0f }, onDragEnd = {
                                if (kotlin.math.abs(delta) > 56.dp.toPx()) { pulse(); shift(if (delta < 0) 1 else -1) }
                            }) { _, dx -> delta += dx }
                        }) {
                            when {
                                week == null && load.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                                week == null -> Empty("Расписание ещё не загружено", Art.drawable.ic_calendar_month,
                                    action = "Повторить", onClick = refresh)
                                list.isEmpty() -> Empty("Пар нет", Art.drawable.ic_check_circle, action = "Следующий день") { shift(1) }
                                list.visible(now, hide).isEmpty() -> Column(Modifier.align(Alignment.Center).verticalScroll(rememberScrollState()),
                                    horizontalAlignment=Alignment.CenterHorizontally) {
                                    Glyph(Art.drawable.ic_done_all)
                                    Heading("На сегодня всё")
                                    TextButton({reveal=true}) { Text("Показать прошедшие · ${list.size}") }
                                    Button({day(today.plusDays(1),1,null)}) { Text("На завтра") }
                                }
                                else -> AdaptiveScheduleLayout(list, now, hide) { detail = it }
                            }
                        }
                    }
                }
            }
        }
    }
    detail?.let { slot ->
        ModalBottomSheet(onDismissRequest = { detail = null }) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(slot.date.label() + (slot.bell?.let { " · " + it.label } ?: ""), color = color.primary)
                slot.courses.forEach { course ->
                    Heading(course.title)
                    LocalEdits.current.filter { it["newSlot"]==slot.number.toString() && it["subject"]==course.title &&
                        it["newDate"].ifBlank { it["date"] }==slot.date.toString() }
                        .distinctBy { it["subgroup"] to it["kind"] }.forEach { n ->
                            Text(listOf(n["before"],n["after"]).filter(String::isNotBlank).joinToString(" → "),color=color.primary)
                        }
                    course.variants.forEach { item ->
                        Text(listOfNotNull(item.subgroup?.let { "Подгруппа $it" }, item.kind, item.teacher, item.room,
                            item.building).filter { it.isNotBlank() }.joinToString(" · "))
                    }
                    if(LocalActions.current) LessonActions(slot,course,today) { detail=null }
                }
            }
        }
    }
}

@Composable
private fun ScheduleDayActions(date:LocalDate,changes:Int) {
    val hidden=LocalProfile.current[Opt.hidden]
    val visible=listOf("changes" to if(changes>0) "Замены · $changes" else "Замены",
        "commute" to "Дорога и корпуса","shifts" to "Работа по сменам","planner" to "План недели")
        .filterNot { it.first in hidden }
    if(visible.isEmpty()) return
    val nav=LocalNavigator.current
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton({ expanded=true }) {
            Glyph(Art.drawable.ic_calendar_view_day)
            Text("План дня",Modifier.padding(start=8.dp))
            if(changes>0) Text(" · замен $changes")
        }
        DropdownMenu(expanded,{ expanded=false }) {
            visible.forEach { (id,label) ->
                DropdownMenuItem(text={ Text(label) },onClick={ expanded=false;nav.push(ModuleKey(id,date.toString())) })
            }
        }
    }
}

@Composable
private fun Days(date: LocalDate, today: LocalDate, weekend: Boolean, select: (LocalDate) -> Unit) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    val width = maxOf(maxWidth,336.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))
    Row(Modifier.horizontalScroll(rememberScrollState()).width(width)) {
        weekDays.forEachIndexed { i, title ->
            val day = date.monday().plusDays(i.toLong())
            val active = day == date
            Column(Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(16.dp))
                .background(if (active) colors.primary else Color.Transparent).clickable { select(day) }
                .semantics { selected = active }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                val ink = when { active -> colors.onPrimary; day == today -> colors.primary
                    weekend && i >= 5 -> colors.onSurfaceVariant; else -> colors.onSurface }
                Text(title, style = MaterialTheme.typography.labelSmall, color = ink)
                Text(day.dayOfMonth.toString(), fontWeight = FontWeight.Bold, color = ink)
            }
        }
    }
    }
}

@Composable
fun CalendarGrid(month: YearMonth, selected: LocalDate, today: LocalDate, weeks: List<Week>, select: (LocalDate) -> Unit) {
    val p = LocalProfile.current
    val colors = MaterialTheme.colorScheme
    val rows = remember(month) { month.mondays() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxOf(maxWidth,336.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))
        val cellHeight = ((maxHeight - 36.dp) / rows.size).coerceIn(56.dp, 100.dp)
        Column(Modifier.verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).width(width)) {
            Row(Modifier.heightIn(min = 32.dp)) {
                weekDays.forEach { Text(it, Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant) }
            }
            rows.forEach { monday ->
                Row {
                    repeat(7) { i ->
                        val day = monday.plusDays(i.toLong())
                        if (YearMonth.from(day) != month) Spacer(Modifier.weight(1f)) else {
                            val slots = remember(weeks, day, p.subgroup) { weeks.onDate(day)?.slots(day, p.subgroup, false) }
                            val n = slots?.count { it.number != 0 }
                            val extra = slots?.any { it.number == 0 } == true
                            val bg = when {
                                day == today -> colors.primary
                                p[Opt.intensity] && n != null -> colors.primary.copy(alpha = .03f * n.coerceAtMost(6))
                                else -> Color.Transparent
                            }
                            val fg = when {
                                day == today -> colors.onPrimary
                                n == 0 || (i >= 5 && p[Opt.weekend]) -> colors.onSurfaceVariant
                                else -> colors.onSurface
                            }
                            val shape = RoundedCornerShape(16.dp)
                            Column(Modifier.weight(1f).heightIn(min = cellHeight).clip(shape).background(bg)
                                .then(if (day == selected) Modifier.border(2.dp, if (day == today) colors.onPrimary else colors.primary,shape) else Modifier)
                                .clickable { select(day) }.semantics(mergeDescendants = true) {
                                    this.selected = day == selected
                                    contentDescription = day.label() + (n?.let { ", пар: $it" } ?: ", нет данных") + if (extra) ", классный час" else ""
                                }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                Text(day.dayOfMonth.toString(), color = fg, fontWeight = FontWeight.SemiBold)
                                Text((n?.toString() ?: "—") + if (extra) " •" else "",
                                    style = MaterialTheme.typography.labelMedium, color = if (day == today || n == null || n == 0) fg else colors.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LessonActions(slot:Slot,course:Course,today:LocalDate,close:()->Unit) {
    val p=LocalProfile.current
    val nav=LocalNavigator.current
    val repo=org.koin.compose.koinInject<ScheduleRepository>()
    val weeks by remember(p.group,slot.date) {
        repo.weeks(p.group,slot.date,slot.date.plusWeeks(8))
    }.collectAsStateWithLifecycle(emptyList())
    val next=remember(weeks,p,course,today) { weeks.flatMap { it.lessons }.filter {
        it.subject==course.title && it.date>slot.date.toString() && it.date>=today.toString() &&
            (p.subgroup==0 || it.subgroup==null || it.subgroup==p.subgroup)
    }.minOfOrNull { it.date } }
    val hidden=p[Opt.hidden]
    val lesson=LessonRef(slot.date,slot.number,course.title)
    val notes=LocalLessonNotes.current
    val assignments by repo.tasks.collectAsStateWithLifecycle(emptyList())
    fun go(id:String,ref:String="",text:String="") { close();nav.push(ModuleKey(id,ref,text)) }
    LessonResources(lesson,notes,assignments,today) { close();nav.push(it) }
    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        if("tasks" !in hidden) OutlinedButton({close();nav.push(NewTaskKey(course.title,next))}) {
            Text(if(next==null) "Задание" else "Задание · "+next.displayDate(today))
        }
        if("commute" !in hidden) course.variants.map { it.room }.filter(String::isNotBlank).distinct().forEach { room ->
            OutlinedButton({go("commute",slot.date.toString(),room)}) { Text("Кабинет $room") }
        }
        if("catchup" !in hidden && slot.date<=today) OutlinedButton({go("catchup",lesson.reference)}) {Text("Догнать эту пару")}
        if("review" !in hidden) OutlinedButton({go("review",course.title)}) {Text("Повторить")}
    }
}

@Composable
internal fun LessonResources(lesson:LessonRef,notes:List<Note>,assignments:List<Assignment>,today:LocalDate,open:(ModuleKey)->Unit) {
    val p=LocalProfile.current
    val hidden=p[Opt.hidden]
    if("materials" !in hidden || "debts" !in hidden) {
        val linked=remember(notes,p.group,p.subgroup,lesson) {
            notes.latestMaterials().filter { it.forStudent(p.group,p.subgroup) && lesson.matchesMaterial(it) }
                .sortedByDescending { it.updated }
        }
        Text("Материалы и сдача",style=MaterialTheme.typography.titleMedium)
        if("materials" !in hidden) {
            linked.take(2).forEach { material ->
                TextButton({ open(ModuleKey("materials",material.id)) }) { Text(material.title) }
            }
            TextButton({ open(ModuleKey("materials",lesson.reference)) }) {
                Text(if(linked.isEmpty()) "Материалы по паре" else "Все материалы пары · ${linked.size}")
            }
        }
        if("debts" !in hidden) {
            val debts=notes.filter { it.module=="debts" && it.forStudent(p.group,p.subgroup) && it["subject"].equals(lesson.subject,true) }
            val tracked=debts.map { it["task"] }.toSet()
            val pending=debts.filter { it["state"] !in setOf("Принято","Жду проверки") }.map { it.title to it["date"] }+
                assignments.filter { "tasks" !in hidden && !it.done && it.subject.equals(lesson.subject,true) &&
                    it.id.toString() !in tracked }.map { it.title to it.due.orEmpty() }
            pending.sortedWith(compareBy<Pair<String,String>> { it.second.isBlank() }.thenBy { it.second }).firstOrNull()?.let { (title,due) ->
                Text(listOf(title,due.displayDate(today)).filter(String::isNotBlank).joinToString(" · "),
                    style=MaterialTheme.typography.bodyMedium,modifier=Modifier.padding(horizontal=12.dp))
            }
            TextButton({ open(ModuleKey("debts",lesson.reference)) }) {
                Text(if(pending.isEmpty()) "Что нужно сдать" else "Что нужно сдать · ${pending.size}")
            }
        }
    }
}
