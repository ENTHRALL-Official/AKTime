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
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers

object Feature : AkFeature {
    override val id = "schedule"
    override val title = "Расписание"
    override val icon = Art.drawable.ic_calendar_month
    override val defaultOrder = 1
    override val root = Schedule
    override val isRequired = true
    override val settings = Opt.schedule
    @Composable override fun ChoicePreview(choice: Choice, value: String) {
        if (choice == Opt.layout) StyleSample(value)
    }
    override val widgets = listOf(LessonWidget)
    override val koinModule = module {
        single { ScheduleLink() }
        viewModel { parameters -> ScheduleVm(get(), get(), get(), get(), get(),parameters.getOrNull<String>()) }
        viewModel { LessonWidgetVm(get(), get(), get(), get()) }
        navigation<Schedule> { ScheduleRoute() }
        navigation<ScheduleDayKey> { ScheduleRoute(requestedDay=it.date) }
    }
}
@Serializable data object Schedule : NavKey

class ScheduleLink {
    var pending: LocalDate? = null
}

data class Range(val group: String, val dates: List<LocalDate>)
data class ScreenDate(val day: LocalDate, val month: YearMonth? = null, val relative: Int? = null,
                      val returnMonth: YearMonth? = null) {
    fun range(group: String) = Range(group, month?.mondays() ?: listOf(day.monday()))
}
data class Load(val range: Range? = null, val loading: Boolean = true, val failed: Boolean = false)

@OptIn(ExperimentalCoroutinesApi::class)
class ScheduleVm(private val repo: ScheduleRepository, private val prefs: Personalization,
                 clock: CollegeClock, private val saved: SavedStateHandle, val link: ScheduleLink = ScheduleLink(),
                 requestedDay:String?=null) : ViewModel() {
    val time = clock.minutes.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), clock.now())
    private val focus = MutableStateFlow<ScreenDate?>(null)
    val selection = focus.asStateFlow()
    private val request = combine(focus.filterNotNull(), prefs.flow) { date, p -> date.range(p.group) }
        .distinctUntilChanged().stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val load = MutableStateFlow(Load())
    val status = load.asStateFlow()
    val weeks = request.filterNotNull().flatMapLatest { range ->
        repo.weeks(range.group, range.dates.first(), range.dates.last()).map { range to it }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    init {
        viewModelScope.launch {
            val p = prefs.flow.first()
            val today = clock.now().toLocalDate()
            val restored = saved.get<String>("day")
            val requested=requestedDay?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            if (restored != null) {
                focus.value = ScreenDate(LocalDate.parse(restored), saved.get<String>("month")?.let(YearMonth::parse),
                    saved["relative"], saved.get<String>("return")?.let(YearMonth::parse))
            } else if(requested!=null) {
                set(ScreenDate(requested))
            } else {
                val mode = if (p[Opt.mode] == "last") p.last else p[Opt.mode]
                val index = if (mode == "tomorrow") 1 else 0
                focus.value = ScreenDate(today.plusDays(index.toLong()),
                    if (mode == "month") YearMonth.from(today) else null, if (mode == "month") null else index)
            }
            time.map { it.toLocalDate() }.distinctUntilChanged().collect { day ->
                focus.value?.let { old -> old.relative?.let { set(old.copy(day = day.plusDays(it.toLong()))) } }
            }
        }
        viewModelScope.launch { request.filterNotNull().collect { refresh(it, false) } }
    }

    private fun set(s: ScreenDate) {
        focus.value = s
        saved["day"] = s.day.toString()
        saved["month"] = s.month?.toString()
        saved["relative"] = s.relative
        saved["return"] = s.returnMonth?.toString()
    }
    private fun rememberMode(value: String) { viewModelScope.launch { prefs.last(value) } }
    fun day(date: LocalDate, relative: Int? = null, returnTo: YearMonth? = null) {
        set(ScreenDate(date, relative = relative, returnMonth = returnTo))
        rememberMode(if (relative == 1) "tomorrow" else "today")
    }
    fun month(month: YearMonth) {
        set(ScreenDate(focus.value?.day ?: month.atDay(1), month))
        rememberMode("month")
    }
    fun shift(days: Long) {
        val s = focus.value ?: return
        day(s.day.plusDays(days), returnTo = s.returnMonth)
    }
    fun reload() { request.value?.let { refresh(it, true) } }
    private fun refresh(range: Range, force: Boolean) {
        if (range.group.isEmpty()) return
        viewModelScope.launch {
            load.value = Load(range)
            val ok = repo.refresh(range.group, range.dates, force)
            if (request.value == range) load.value = Load(range, false, !ok)
        }
    }
}

object LessonWidget : HomeWidgetProvider {
    override val id = "schedule.next"
    override val title = "Ближайшая пара"
    @Composable override fun Content() {
        val vm: LessonWidgetVm = koinViewModel()
        val next by vm.next.collectAsStateWithLifecycle(null)
        val now by vm.now.collectAsStateWithLifecycle()
        val nav = LocalNavigator.current
        val p = LocalProfile.current
        val slot = next
        val pulse = rememberPulse()
        val colors = MaterialTheme.colorScheme
        Panel(Modifier.fillMaxWidth().clickable {
            pulse()
            vm.link.pending = slot?.date ?: now.toLocalDate()
            nav.select(Schedule)
        }) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (slot == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Glyph(Art.drawable.ic_calendar_month, tint = colors.primary)
                        Text("Открыть расписание", Modifier.weight(1f).padding(horizontal = 10.dp),
                            style = MaterialTheme.typography.titleMedium)
                        Glyph(Art.drawable.ic_chevron_right)
                    }
                } else {
                    val bell = requireNotNull(slot.bell)
                    val current = slot.current(now)
                    val target = slot.date.atTime(if (current) bell.end else bell.start)
                    val minutes = java.time.Duration.between(now.withSecond(0).withNano(0),target).toMinutes()
                    val remaining = when {
                        minutes < 60 -> "$minutes мин"
                        minutes % 60L == 0L -> "${minutes / 60} ч"
                        else -> "${minutes / 60} ч ${minutes % 60} мин"
                    }
                    val caption = when {
                        slot.date == now.toLocalDate().plusDays(1) -> "Завтра"
                        slot.date != now.toLocalDate() -> slot.date.label()
                        p[Opt.timer] == "end" -> (if (current) "До " else "Начало в ") + target.toLocalTime()
                        else -> (if (current) "Ещё " else "Через ") + remaining
                    }
                    val motion = updateTransition(current, label = "Таймер")
                    val duration = LocalRhythm.current.ms
                    val ink by motion.animateColor(transitionSpec = { tween(duration) }, label = "Акцент") {
                        if (it) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val context = if (current) "Сейчас" else if (slot.date == now.toLocalDate()) "Дальше" else "Первая пара"
                        Text(context, color = ink, fontWeight = FontWeight.SemiBold)
                        Text(caption, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = colors.primary,
                            textAlign = androidx.compose.ui.text.style.TextAlign.End)
                        Glyph(Art.drawable.ic_chevron_right)
                    }
                    val variants = slot.courses.flatMap { it.variants }
                    val multiple = variants.size > 1
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(bell.label, Modifier.weight(1f),
                            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Bold)
                        if (!multiple) RoomBadge(variants.single().room, current, 21)
                    }
                    slot.courses.forEach { course ->
                        Text(course.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        course.variants.forEach { item -> VariantLine(item, multiple, current) }
                    }
                    if (current && p[Opt.progress]) LinearProgressIndicator(progress = { bell.progress(now.toLocalTime()) },
                        modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class LessonWidgetVm(repo: ScheduleRepository, prefs: Personalization, clock: CollegeClock, val link: ScheduleLink) : ViewModel() {
    val now = clock.minutes.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), clock.now())
    val next = combine(prefs.flow, now.map { it.toLocalDate() }.distinctUntilChanged()) { p, day -> p to day }
        .flatMapLatest { (p, day) ->
            combine(repo.weeks(p.group, day, day.plusWeeks(2)), now) { weeks, t ->
                weeks.upcoming(t, p.subgroup, p.shortDays, p[Opt.future])
            }
        }.flowOn(Dispatchers.Default).distinctUntilChanged()
}
