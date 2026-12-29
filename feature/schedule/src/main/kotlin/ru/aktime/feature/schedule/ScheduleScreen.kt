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
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState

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
    CompositionLocalProvider(LocalEdits provides edits,LocalActions provides true,LocalLessonNotes provides notes, LocalStudyNotes provides notes) {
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
    val studyNotes = LocalStudyNotes.current
    var journal by rememberSaveable { mutableStateOf<String?>(null) }
    var teachers by rememberSaveable { mutableStateOf(false) }
    var attendance by rememberSaveable { mutableStateOf(false) }
    var grade by remember { mutableStateOf<Note?>(null) }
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
    val glass = p[Opt.preset] == "glass"
    val glassMonth = selected != null && glass
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val low = maxHeight < 320.dp
        val showDays = selected == null && p[Opt.strip] && focus.returnMonth == null && !low &&
            (maxHeight >= 540.dp || slots.size <= 5)
        val content: @Composable ColumnScope.() -> Unit = {
            if (focus.returnMonth == null && !low) {
                Segments(listOf("Сегодня","Завтра","Месяц"), selectedIndex, Modifier.tourAnchor("schedule/dates")) {
                    if (it == 2) month(YearMonth.from(date)) else day(today.plusDays(it.toLong()), it, null)
                }
            }
            if (showDays && glass) Spacer(Modifier.height(3.dp))
            val dateBar = if (selected == null && glass) Modifier.fillMaxWidth().glassSurface(22.dp) else Modifier
            Column(dateBar) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (focus.returnMonth != null) Action(Art.drawable.ic_arrow_back,"К месяцу") { month(focus.returnMonth) }
                    Action(Art.drawable.ic_chevron_left, if (selected == null) "Предыдущая неделя" else "Предыдущий месяц") {
                        if (selected != null) month(selected.minusMonths(1)) else shift(-7)
                    }
                    TextButton(onClick = { pulse(); if (selected == null) month(YearMonth.from(date)) else day(today,0,null) },
                        modifier = Modifier.weight(1f), contentPadding = PaddingValues(2.dp)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(remember(selected,date) { selected?.label() ?: date.label() }, fontWeight = FontWeight.SemiBold,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                color = if (glass) color.onSurface else Color.Unspecified)
                            if (selected == null) p.weekdayLabel(date.dayOfWeek)?.let { label ->
                                Text(label, style = MaterialTheme.typography.labelMedium,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            }
                        }
                    }
                    Action(Art.drawable.ic_chevron_right, if (selected == null) "Следующая неделя" else "Следующий месяц") {
                        if (selected != null) month(selected.plusMonths(1)) else shift(7)
                    }
                    if (hasHidden && selected == null) Action(if (reveal) Art.drawable.ic_visibility_off else Art.drawable.ic_visibility,
                        if (reveal) "Скрыть прошедшие" else "Показать прошедшие") { reveal = !reveal }
                }
                if (showDays) Days(date, today, p[Opt.weekend]) { pulse(); day(it, null, null) }
            }
            if (LocalActions.current) {
                ScheduleTools(
                    openJournal = { journal = "Месяц" },
                    openTeachers = { teachers = true },
                    modifier = Modifier.padding(vertical = 6.dp)
                )
            } else if (showDays) Spacer(Modifier.height(if (glass) 3.dp else 6.dp))
            if(selected!=null && !low && selected.mondays().any { weeks.onDate(it)==null })
                Text("— нет данных   ·   0 пар нет   ·   • классный час",style=MaterialTheme.typography.labelMedium)
            if(date==today && selected==null && !low && slots.size<=5 && slots.any { it.finished(now) } && slots.none { it.current(now) }) {
                slots.nextDeparture(now)?.bell?.let { bell ->
                    Text("Перемена · до пары ${java.time.Duration.between(now,date.atTime(bell.start)).toMinutes().coerceAtLeast(1)} мин",
                        style=MaterialTheme.typography.labelLarge,color=color.primary)
                }
            }
            if (load.failed && (weeks.isNotEmpty() || selected != null)) {
                TextButton(onClick = refresh, modifier = Modifier.glassSurface(20.dp)) {
                    Glyph(Art.drawable.ic_refresh)
                    Text(if (weeks.isEmpty()) "Повторить загрузку" else "Обновить · сохранённые данные")
                }
            }
            val refreshing = load.loading && weeks.isNotEmpty()
            val pullState = rememberPullToRefreshState()
            PullToRefreshBox(isRefreshing = refreshing, onRefresh = refresh,
                modifier = Modifier.weight(1f).fillMaxWidth(), state = pullState,
                indicator = {
                    if (focus.month == null) {
                        PullToRefreshDefaults.Indicator(
                            state = pullState, isRefreshing = refreshing, modifier = Modifier.align(Alignment.TopCenter)
                        )
                    } else {
                        val pulling by remember(pullState) { derivedStateOf { pullState.distanceFraction > 0f } }
                        val progressBar = Modifier.align(Alignment.TopCenter).fillMaxWidth().height(2.dp)
                        if (refreshing) LinearProgressIndicator(progressBar)
                        else if (pulling) LinearProgressIndicator(
                            progress = { pullState.distanceFraction.coerceIn(0f, 1f) }, modifier = progressBar
                        )
                    }
                }) {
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
                        Column {
                            if (LocalActions.current) AttendanceSummary(now) { attendance = true }
                            CalendarGrid(targetMonth, target.day, today, cached) { pulse(); day(it, null, targetMonth) }
                        }
                    } else {
                        val d = target.day
                        val week = cached.onDate(d)
                        val list = remember(week, d, p.subgroup, p.shortDays) { week?.slots(d, p.subgroup, d.toString() in p.shortDays).orEmpty() }
                        val hide = d == today && p[Opt.past] && !reveal
                        Column {
                            val dailyGrades = studyNotes.gradesOn(d)
                            if (dailyGrades.isNotEmpty()) {
                                Panel(Modifier.fillMaxWidth().padding(bottom = 6.dp), color = color.surfaceContainer) {
                                    Row(Modifier.fillMaxWidth().clickable { journal = "День" }
                                        .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Glyph(Art.drawable.ic_task_alt, tint = color.primary)
                                        Column(Modifier.weight(1f)) {
                                            Text("Оценки за день", style = MaterialTheme.typography.labelLarge)
                                            Text(dailyGrades.joinToString(" · ") { it.title + " " + it["grade"] },
                                                maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.bodySmall, color = color.onSurfaceVariant)
                                        }
                                        Glyph(Art.drawable.ic_chevron_right, tint = color.onSurfaceVariant)
                                    }
                                }
                            }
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
                                    list.visible(now, hide).isEmpty() -> Column(Modifier.align(Alignment.Center).glassSurface(24.dp)
                                        .verticalScroll(rememberScrollState()).then(if (glass) Modifier.padding(16.dp) else Modifier),
                                        horizontalAlignment=Alignment.CenterHorizontally) {
                                        Glyph(Art.drawable.ic_done_all)
                                        Heading("На сегодня всё")
                                        TextButton({reveal=true}) { Text("Показать прошедшие · ${list.size}") }
                                        Button({day(today.plusDays(1),1,null)}) { Text("На завтра") }
                                    }
                                    else -> AdaptiveScheduleLayout(list, now, hide, fitAboveOverlay = true) { detail = it }
                                }
                            }
                        }
                    }
                }
            }
        }
        val monthFrame = if (glassMonth) Modifier.padding(horizontal = 8.dp, vertical = 4.dp) else Modifier
        GlassPlane(glassMonth, Modifier.fillMaxSize().then(monthFrame)) {
            Column(Modifier.fillMaxSize().padding(
                horizontal = if (glassMonth) 8.dp else 12.dp, vertical = if (glassMonth) 8.dp else 4.dp
            ), content = content)
        }
    }
    journal?.let { GradeJournal(studyNotes, date, it) { journal = null } }
    if (teachers) TeacherSchedule(date) { teachers = false }
    if (attendance) AttendanceList(studyNotes) { attendance = false }
    grade?.let { GradeEditor(it) { grade = null } }
    detail?.let { slot ->
        GlassBottomSheet(
            onDismissRequest = { detail = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = glass)
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(slot.date.label() + (slot.bell?.let { " · " + it.label } ?: ""),
                    color = if (glass) color.onSurfaceVariant else color.primary,
                    style = if (glass) MaterialTheme.typography.labelLarge else LocalTextStyle.current)
                slot.courses.forEach { course ->
                    Heading(course.title)
                    LocalEdits.current.filter { it["newSlot"]==slot.number.toString() && it["subject"]==course.title &&
                        it["newDate"].ifBlank { it["date"] }==slot.date.toString() }
                        .distinctBy { it["subgroup"] to it["kind"] }.forEach { n ->
                            Text(listOf(n["before"],n["after"]).filter(String::isNotBlank).joinToString(" → "),color=color.primary)
                        }
                    course.variants.forEach { item ->
                        if (glass) LessonDetails(item) else {
                            Text(listOfNotNull(item.subgroup?.let { "Подгруппа $it" }, item.kind, item.teacher, item.room,
                                item.building).filter { it.isNotBlank() }.joinToString(" · "))
                        }
                    }
                    if (LocalActions.current) {
                        val workbook = org.koin.compose.koinInject<Workbook>()
                        val scope = rememberCoroutineScope()
                        val marked = studyNotes.forSlot(p.group, p.subgroup, slot)
                        Panel(Modifier.fillMaxWidth(), color = color.surfaceContainer) {
                            Row(Modifier.fillMaxWidth().padding(3.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (marked == null || marked.title.equals(course.title, true)) {
                                    ScheduleTool(
                                        if (marked == null) "Отметить пропуск" else "Снять пропуск",
                                        Art.drawable.ic_calendar_today, Modifier.weight(1f)
                                    ) {
                                        val variant = course.variants.singleOrNull()
                                        val pair = AttendancePair(p.group, slot.date, slot.number, course.title, variant?.subgroup)
                                        scope.launch {
                                            if (marked != null) workbook.remove(attendanceModule, marked.id)
                                            else workbook.put(pair.note(java.util.UUID.nameUUIDFromBytes(pair.toString().toByteArray()).toString(),
                                                slot.bell?.end?.toString().orEmpty()))
                                        }
                                    }
                                    VerticalDivider(Modifier.height(22.dp), color = color.outlineVariant)
                                }
                                ScheduleTool("Добавить оценку", Art.drawable.ic_add, Modifier.weight(1f)) {
                                    detail = null
                                    grade = newGrade(slot.date, course.title)
                                }
                            }
                        }
                        LessonActions(slot,course,today) { detail=null }
                    }
                }
            }
        }
    }
}

@Composable
private fun LessonDetails(lesson: Lesson) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val type = listOfNotNull(lesson.subgroup?.let { "Подгруппа $it" }, lesson.kind)
        .filter(String::isNotBlank).joinToString(" · ")
    val location = listOf(lesson.room, lesson.building).filter(String::isNotBlank).joinToString(" · ")
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (type.isNotEmpty()) Text(type, style = typography.labelLarge, color = colors.onSurfaceVariant)
        if (lesson.teacher.isNotBlank()) Text(lesson.teacher, style = typography.bodyLarge)
        if (location.isNotEmpty()) Text(location, style = typography.bodyMedium, color = colors.onSurfaceVariant)
    }
}


@Composable
private fun Days(date: LocalDate, today: LocalDate, weekend: Boolean, select: (LocalDate) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val glass = LocalProfile.current[Opt.preset] == "glass"
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    val width = maxOf(maxWidth,336.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))
    val strip = if (glass) Modifier.fillMaxWidth().padding(horizontal = 4.dp)
        else Modifier.horizontalScroll(rememberScrollState()).width(width)
    Row(strip) {
        weekDays.forEachIndexed { i, title ->
            val day = date.monday().plusDays(i.toLong())
            val active = day == date
            val shape = RoundedCornerShape(16.dp)
            val fill = if (glass) colors.primaryContainer else colors.primary
            val outline = if (glass && active) Modifier.border(1.dp, colors.primary.copy(alpha = .60f), shape) else Modifier
            Column(Modifier.weight(1f).heightIn(min = 52.dp).clip(shape)
                .background(if (active) fill else Color.Transparent).then(outline).clickable { select(day) }
                .semantics { selected = active }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                val ink = when { active -> if (glass) colors.onPrimaryContainer else colors.onPrimary; day == today -> colors.primary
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
    val notes = LocalStudyNotes.current
    val markedDates = remember(notes, p.group, p.subgroup, p[Opt.gradeMarkers]) {
        (notes.activeAttendance(p.group, p.subgroup).map { it["date"] } +
            notes.filter { p[Opt.gradeMarkers] && it.module == gradesModule }.map { it["received"] }).toSet()
    }
    val glass = p[Opt.preset] == "glass"
    val overlay = LocalScheduleBottomOverlay.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val gap = if (glass) 4.dp else 0.dp
        val usableHeight = maxHeight - overlay - 36.dp - gap * rows.size
        val cellHeight = (usableHeight / rows.size).coerceIn(56.dp, if (glass) 82.dp else 100.dp)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = overlay),
            verticalArrangement = Arrangement.spacedBy(gap)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                weekDays.forEach {
                    Text(it, Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        maxLines = 1, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
            }
            rows.forEach { monday ->
                val annotated = (0L..6L).any { offset ->
                    val date = monday.plusDays(offset)
                    YearMonth.from(date) == month && date.toString() in markedDates
                }
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(gap)) {
                    repeat(7) { index ->
                        val date = monday.plusDays(index.toLong())
                        if (YearMonth.from(date) != month) Spacer(Modifier.weight(1f))
                        else CalendarCell(date, today, selected, weeks, Modifier.weight(1f).fillMaxHeight(),
                            cellHeight, glass, annotated, select)
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarCell(
    date: LocalDate, today: LocalDate, selectedDate: LocalDate, weeks: List<Week>,
    modifier: Modifier, height: Dp, glass: Boolean, annotated: Boolean, select: (LocalDate) -> Unit
) {
    val p = LocalProfile.current
    val colors = MaterialTheme.colorScheme
    val slots = remember(weeks, date, p.subgroup) { weeks.onDate(date)?.slots(date, p.subgroup, false) }
    val count = slots?.count { it.number != 0 }
    val extra = slots?.any { it.number == 0 } == true
    val notes = LocalStudyNotes.current
    val absences = notes.activeAttendance(p.group, p.subgroup).filter { it["date"] == date.toString() }
        .distinctBy { it["number"] }.size
    val grades = if (p[Opt.gradeMarkers]) notes.gradesOn(date).size else 0
    val current = date == today
    val selected = date == selectedDate
    val bg = when {
        current -> if (glass) colors.primaryContainer else colors.primary
        p[Opt.intensity] && count != null && count > 0 -> colors.primary.copy(alpha = .03f * count.coerceAtMost(6))
        glass -> colors.surfaceContainerHigh.copy(alpha = .42f)
        else -> Color.Transparent
    }
    val fg = when {
        current -> if (glass) colors.onPrimaryContainer else colors.onPrimary
        count == 0 || (date.dayOfWeek.value >= 6 && p[Opt.weekend]) -> colors.onSurfaceVariant
        else -> colors.onSurface
    }
    val shape = RoundedCornerShape(if (glass) 12.dp else 16.dp)
    val outline = when {
        glass && (current || selected) -> Modifier.border(if (selected) 2.dp else 1.dp, colors.primary.copy(alpha = .72f), shape)
        selected -> Modifier.border(2.dp, if (current) colors.onPrimary else colors.primary, shape)
        else -> Modifier
    }
    Column(modifier.heightIn(min = height).clip(shape).background(bg).then(outline)
        .clickable { select(date) }.semantics(mergeDescendants = true) {
            this.selected = selected
            contentDescription = date.label() + (count?.let { ", пар: $it" } ?: ", нет данных") + (if (extra) ", классный час" else "") +
                (if (absences > 0) ", отметок пропуска: " + absences else "") +
                (if (grades > 0) ", оценок: " + grades else "")
        }.then(if (annotated) Modifier.padding(vertical = 4.dp) else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = if (annotated) Arrangement.Top else Arrangement.Center) {
        Text(date.dayOfMonth.toString(), color = fg, fontWeight = FontWeight.SemiBold)
        Text((count?.toString() ?: "—") + if (extra) " •" else "", maxLines = 1,
            style = MaterialTheme.typography.labelMedium, color = if (current || count == null || count == 0) fg else colors.primary)
        if (absences > 0 || grades > 0) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (absences > 0) StudyBadge("×$absences", attention = true, compact = true)
                if (grades > 0) StudyBadge("★$grades", strong = true, compact = true)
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
        if("ai" !in hidden) OutlinedButton({go("ai",lesson.reference,course.title)}) {Text("Спросить ИИ")}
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
