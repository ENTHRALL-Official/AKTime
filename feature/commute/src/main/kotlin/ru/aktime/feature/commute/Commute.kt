package ru.aktime.feature.commute

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import org.koin.compose.koinInject
import ru.aktime.core.designsystem.Action
import ru.aktime.core.designsystem.DayBadge
import ru.aktime.core.designsystem.DayHero
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.guide.GuideRepository
import ru.aktime.core.model.*
import ru.aktime.core.navigation.ScheduleDayKey
import ru.aktime.core.preferences.*
import ru.aktime.core.study.*

val reserve=NumberOption("commute.buffer","Запас, мин",10,listOf(0,5,10,15,20,30))
val transfer=NumberOption("commute.transfer","Переход, мин",10,listOf(5,10,15,20,25,30))
fun departure(start:LocalDateTime,minutes:Int,reserve:Int)=start.minusMinutes((minutes+reserve).toLong())

object Feature : StudyModule("commute","Дорога и корпуса",Art.drawable.ic_schedule,
    "Когда выйти к паре и как найти аудиторию","Студенческая жизнь","campus",listOf(reserve,transfer)) {
    @Composable override fun Workspace.Page() {
        val selection=draft("date" to (key.ref.isoDay() ?: today).toString(),"query" to key.text)
        val form=draft("buffer" to profile[reserve].toString())
        var pane by rememberSaveable { mutableStateOf(if(key.text.isBlank()) "Дорога" else "Кабинеты") }
        var editing by rememberSaveable { mutableStateOf(false) }
        val day=selection.day()
        val routes=mine.sortedByDescending { it.updated }
        val chosen=routes.activeRoute()
        val context=LocalContext.current
        val rooms by koinInject<GuideRepository>().rooms.collectAsStateWithLifecycle(emptyList())
        LaunchedEffect(pane,editing) { scroll.scrollTo(0) }

        if(editing) {
            var saving by remember { mutableStateOf(false) }
            BackHandler(enabled=!saving) { editing=false }
            BoxCard(if(form["id"].isBlank()) "Новый маршрут" else "Изменить маршрут",
                "Укажите время в пути и запас перед началом пары.") {
                form.Input("title","Откуда")
                form.Input("minutes","Дорога, мин",true)
                form.Input("buffer","Запас, мин",true)
                FlowRow {
                    Do("Сохранить маршрут",!saving && form["title"].isNotBlank() &&
                        form.number("minutes") in 1..1440 && form.number("buffer",-1) in 0..300) {
                        val route=form.note(module.id).change("active" to "true")
                        saving=true
                        perform {
                            try {
                                book.putAll(routes.filter { it.id!=route.id && it["active"]=="true" }
                                    .map { it.change("active" to "false") }+route)
                                editing=false
                            } finally { saving=false }
                        }
                    }
                    Go("Отмена") { if(!saving) editing=false }
                }
            }
            return
        }

        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf("Дорога","Кабинеты","Маршруты").forEach { label ->
                FilterChip(pane==label,{ pane=label },{ Text(label) })
            }
        }
        if(pane=="Кабинеты") {
            DayHero(Art.drawable.ic_calendar_view_day,day.relativeTo(today),"Кабинеты и входы",
                "Найдите аудиторию по номеру, корпусу или названию.")
            selection.Input("query","Номер или место")
            val query=selection["query"].trim()
            val matching=rooms.filter { room -> query.isNotEmpty() &&
                listOf(room.number,room.purpose,room.building,room.address).joinToString(" ").contains(query,true) }
                .sortedByDescending { it.number.equals(query,true) }
            matching.take(20).forEach { room ->
                BoxCard(room.number,room.purpose) {
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        if(room.building.isNotBlank()) DayBadge(room.building)
                        if(room.floor.isNotBlank()) DayBadge(room.floor)
                    }
                    if(room.address.isNotBlank()) {
                        Text(room.address)
                        Do("Открыть в картах") {
                            val uri=Uri.parse("geo:0,0?q="+Uri.encode(room.address))
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,uri)) }
                                .onFailure { feedback("Карты не установлены. Адрес указан в карточке.") }
                        }
                    }
                }
            }
            if(matching.size>20) Text("Найдено "+matching.size+". Уточните запрос.")
            if(query.isNotEmpty() && matching.isEmpty()) Text("Кабинет не найден. Сверьте адрес и вход в справочнике.")
            CampusHelp(expanded=query.isBlank())
            return
        }

        if(pane=="Маршруты") {
            DayHero(icon,"Места старта","Мои маршруты",
                "Активный маршрут задаёт время выхода и подставляется в планировщик.") {
                Do("Добавить маршрут") { form.clear();editing=true }
            }
            routes.forEach { route -> key(route.id) {
                BoxCard(route.title,route["minutes"]+" мин в пути · запас "+route["buffer"]+" мин") {
                    if(route.id==chosen?.id) DayBadge("Активный маршрут")
                    else Do("Сделать активным") {
                        perform { book.putAll(routes.filter { it.id==route.id || it["active"]=="true" }
                            .map { it.change("active" to (it.id==route.id).toString()) }) }
                    }
                    FlowRow {
                        Go("Изменить маршрут") { form.load(route);editing=true }
                        Delete(route)
                    }
                }
            } }
            return
        }

        val timetable=slots(day)
        val pairs=timetable.orEmpty()
        val next=if(day<today) pairs.firstOrNull() else pairs.nextDeparture(now)
        val starts=next?.interval()?.start
        val leave=if(chosen!=null && starts!=null) departure(starts,chosen.minutes("minutes"),chosen.minutes("buffer")) else null
        val minutes=leave?.let { ChronoUnit.MINUTES.between(now,it) }
        val title=when {
            timetable==null -> "Расписание не загружено"
            pairs.isEmpty() -> "Пар нет"
            next==null -> "На сегодня всё"
            starts==null -> "Время пары неизвестно"
            leave==null -> "Начало в "+starts.toLocalTime()
            day==today && leave<=now -> "Пора выходить"
            else -> "Выйти в "+leave.toLocalTime()
        }
        val detail=when {
            timetable==null -> "Загрузите неделю, чтобы увидеть время ближайшей пары."
            leave!=null && day==today && leave<=now -> "Выход был запланирован на "+leave.toLocalTime()
            leave!=null && leave.toLocalDate()!=day -> leave.toLocalDate().relativeTo(today)
            minutes!=null && minutes in 1..120 -> "До выхода $minutes мин"
            chosen!=null -> chosen.title+" · "+chosen["minutes"]+" мин в пути · запас "+chosen["buffer"]+" мин"
            else -> "Добавьте маршрут, чтобы рассчитать время выхода."
        }
        DayHero(icon,day.relativeTo(today),title,detail) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                Action(Art.drawable.ic_chevron_left,"Предыдущий день") { selection["date"]=day.minusDays(1).toString() }
                Box(Modifier.weight(1f),contentAlignment=Alignment.Center) { selection.Date(label="Дата") }
                Action(Art.drawable.ic_chevron_right,"Следующий день") { selection["date"]=day.plusDays(1).toString() }
            }
            when {
                timetable==null && profile.group.isNotBlank() -> Do("Загрузить расписание") { perform {
                    if(!repo.refresh(profile.group,listOf(day.monday()))) feedback("Расписание пока недоступно.")
                } }
                chosen==null -> Do("Добавить маршрут") { form.clear();editing=true }
                else -> Go("Сменить маршрут") { pane="Маршруты" }
            }
        }
        if(next!=null) {
            val name=next.courses.joinToString(" / ") { it.title }
            BoxCard(name,next.bell?.let { "Пара в "+it.start }.orEmpty()) {
                FlowRow {
                    next.courses.flatMap { it.variants }.map { it.room }.filter(String::isNotBlank).distinct().forEach { room ->
                        Go("Кабинет $room") { selection["query"]=room;pane="Кабинеты" }
                    }
                }
            }
        }
        FlowRow {
            Go("Расписание дня") { nav.push(ScheduleDayKey(day.toString())) }
            if(enabled("planner")) Go("План недели") { link("planner",day.toString()) }
        }
        val transitions=pairs.zipWithNext().mapNotNull { (first,second) ->
            val from=first.roomGroups()
            val to=second.roomGroups()
            val end=first.interval()?.end
            val start=second.interval()?.start
            if(from.isBlank() || to.isBlank() || from==to || end==null || start==null) null
            else Triple(from,to,ChronoUnit.MINUTES.between(end,start))
        }
        if(transitions.isNotEmpty()) Fold("Переходы между парами",transitions.any { it.third<profile[transfer] }) {
            Text("Запас на переход по вашей настройке: "+profile[transfer]+" мин")
            transitions.forEach { (from,to,gap) ->
                BoxCard("$from → $to","Перерыв $gap мин") {
                    if(gap<profile[transfer]) {
                        val colors=MaterialTheme.colorScheme
                        DayBadge("Не хватает "+(profile[transfer]-gap)+" мин",colors.errorContainer,colors.onErrorContainer)
                    }
                }
            }
        }
        CampusHelp()
    }
}

@Composable private fun Workspace.CampusHelp(expanded:Boolean=false) {
    val campus=answers.filter { it.topicId=="campus" }
    if(campus.isNotEmpty()) Fold("Адреса и входы",expanded) { campus.forEach { answer -> Go(answer.title) { guide(answer.id) } } }
}
