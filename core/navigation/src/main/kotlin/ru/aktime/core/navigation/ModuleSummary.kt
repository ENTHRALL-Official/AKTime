package ru.aktime.core.navigation

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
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

@Composable
fun ModuleSummary(feature: ModuleFeature) {
    val p = LocalProfile.current
    val book = koinInject<Workbook>()
    val records by book.notes.collectAsStateWithLifecycle(emptyList())
    val clock=koinInject<CollegeClock>()
    val tick by clock.minutes.collectAsStateWithLifecycle(clock.now())
    val day=tick.toLocalDate()
    val repo=koinInject<ScheduleRepository>()
    val cache=remember(p.group,day,feature.id) {
        if(feature.id=="commute" || feature.id=="planner") repo.weeks(p.group,day,day.plusDays(7))
        else kotlinx.coroutines.flow.flowOf(emptyList())
    }
    val weeks by cache.collectAsStateWithLifecycle(emptyList())
    val timetable=remember(weeks,p,day) { weeks.onDate(day)?.slots(day,p.subgroup,day.toString() in p.shortDays) }
    val next=timetable?.nextDeparture(tick)
    val items = remember(records,p,feature,day) {
        records.filter { it.module == feature.id && it.forStudent(p.group,p.subgroup) && it["done"] != "true" &&
            (feature.id!="changes" || it["date"]>=day.toString()) &&
            (feature.id !in listOf("exams","planner","shifts") || it["date"]>=day.toString()) }
            .sortedBy { it["date"].ifBlank { "9999" } }
    }
    val summary=remember(items,next,feature,day,tick,timetable) {
        val active=items.activeRoute()
        if(feature.id=="commute" && active!=null && next?.bell!=null) {
            val total=listOf("minutes","buffer").sumOf { active[it].toLongOrNull() ?: 0L }
            val exit=next.date.atTime(requireNotNull(next.bell).start).minusMinutes(total)
            if(exit<=tick) "Пора выходить · "+next.roomGroups() else "Выйти в ${exit.toLocalTime()} · "+next.roomGroups()
        } else if(feature.id=="commute") when {
            timetable==null -> "Расписание пока не загружено"
            next==null -> "На сегодня всё"
            else -> "Начало не указано"
        } else null
    }
    val daily=records.firstOrNull { it.module=="digest" && it.id==feature.id && it["date"]==day.toString() }
    if (items.isEmpty()) return
    val nav = LocalNavigator.current
    Panel(Modifier.fillMaxWidth().clickable { nav.push(feature.root) }) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(feature.title + " · " + items.size,style=MaterialTheme.typography.titleMedium)
            if (p[feature.background] && daily!=null && daily["today"]!="0" && !p[Opt.privacy] && !p[feature.sensitive])
                Text("На сегодня · "+daily["today"])
            if (!p[Opt.privacy] && !p[feature.sensitive] && feature.id != "budget")
                if(summary!=null) Text(summary,style=MaterialTheme.typography.titleLarge)
                else items.take(if(p[feature.size]=="small") 1 else 3).forEach {
                    Text(listOf(it.title,it["date"].displayDate(day),it["start"],it["state"],it["after"]).filter(String::isNotBlank).joinToString(" · "))
                }
        }
    }
}
