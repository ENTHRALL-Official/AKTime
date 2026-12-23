package ru.aktime.feature.planner

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID
import org.koin.compose.koinInject
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.model.*
import ru.aktime.core.navigation.ScheduleDayKey
import ru.aktime.core.preferences.*
import ru.aktime.core.study.*

val wake=NumberOption("planner.wake","Начинать с",8,(5..12).toList())
val bed=NumberOption("planner.bed","Заканчивать до",22,(17..23).toList())
val bufferMinutes=NumberOption("planner.buffer","Запас в минутах",10,listOf(0,5,10,15,30))

object Feature : StudyModule("planner","План недели",Art.drawable.ic_calendar_view_day,
    "Свободное время между парами, сменами и встречами","Моя неделя","app",listOf(wake,bed,bufferMinutes)) {
    @Composable override fun Workspace.Page() {
        val initialDay=key.ref.isoDay() ?: today
        val calendar=draft("date" to initialDay.monday().toString())
        val monday=calendar.day().monday()
        val week=monday.through(monday.plusDays(6))
        var selected by rememberSaveable { mutableStateOf(initialDay.toString()) }
        val day=selected.isoDay()?.takeIf { it in week } ?: monday
        var editor by rememberSaveable { mutableStateOf("") }
        LaunchedEffect(editor) { scroll.scrollTo(0) }
        var editingId by rememberSaveable { mutableStateOf("") }
        val travel=constraints("commute").activeRoute()?.minutes("minutes") ?: 0
        val buffer=profile[bufferMinutes]
        val form=draft("date" to day.toString(),"start" to "17:00","end" to "18:00",
            "minutes" to "60","travel" to travel.toString(),"task" to "Своё дело","split" to "true")
        val taskFromLink=tasks.firstOrNull { !it.done && it.id.toString()==key.text }
        var openedLink by rememberSaveable { mutableStateOf(false) }
        val taskLabels=tasks.filterNot { it.done }.ordered("due",true)
            .associateBy { it.title+" · "+(it.due ?: "без срока")+" · "+it.id }
        LaunchedEffect(taskFromLink?.id) {
            if(!openedLink && taskFromLink!=null) {
                form["task"]=taskLabels.entries.first { it.value.id==taskFromLink.id }.key
                form["title"]=taskFromLink.title
                editor="auto"
                openedLink=true
            }
        }

        fun edit(note:Note?=null, window:Window?=null) {
            form.clear()
            editingId=note?.id.orEmpty()
            form["date"]=(window?.start?.toLocalDate() ?: day).toString()
            if(note!=null) form.load(note)
            if(window!=null) {
                form["start"]=window.start.toLocalTime().toString()
                form["end"]=minOf(window.end,window.start.plusMinutes(60)).toLocalTime().toString()
            }
            editor="manual"
        }

        if(editor.isBlank()) {
            val windows=week.associateWith { freeWindows(it,travel) }
            val dayWindows=windows[day].orEmpty()
            val missingWeeks=week.filter { slots(it)==null }.map { it.monday() }.distinct()
            val dayTitle=day.toString().displayDate(today)
            BoxCard(if(monday==today.monday()) "Эта неделя" else monday.toString().displayDate(today),
                monday.toString().displayDate(today)+" — "+week.last().toString().displayDate(today)) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    Go("‹ Назад") { calendar["date"]=monday.minusWeeks(1).toString() }
                    Go("Сегодня") { calendar["date"]=today.monday().toString();selected=today.toString() }
                    Go("Дальше ›") { calendar["date"]=monday.plusWeeks(1).toString() }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                    week.forEach { date ->
                        val label=date.dayOfWeek.getDisplayName(TextStyle.SHORT,Locale.forLanguageTag("ru"))
                        val minutes=windows[date]?.sumOf { it.minutes }
                        Surface(
                            modifier=Modifier.weight(1f).heightIn(min=52.dp)
                                .selectable(day==date,role=Role.Tab) { selected=date.toString() }
                                .semantics { stateDescription=minutes?.let { "$it мин свободно" } ?: "Нет данных" },
                            shape=MaterialTheme.shapes.small,
                            color=if(day==date) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer
                        ) {
                            Column(Modifier.padding(vertical=6.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                                Text(label,style=MaterialTheme.typography.labelSmall)
                                Text(date.dayOfMonth.toString(),style=MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                }
                if(missingWeeks.isNotEmpty()) Go("Загрузить расписание") { perform {
                    if(!repo.refresh(profile.group,missingWeeks)) feedback("Часть расписания недоступна. Попробуйте позже.")
                } }
            }

            BoxCard(dayTitle,when {
                windows[day]==null -> "Полное расписание на этот день пока недоступно"
                dayWindows.isEmpty() -> "Свободных окон нет"
                else -> "Свободно "+dayWindows.sumOf { it.minutes }+" мин"
            }) {
                dayWindows.forEach { window ->
                    OutlinedButton({edit(window=window)},Modifier.fillMaxWidth()) {
                        Text(window.start.toLocalTime().toString()+"–"+window.end.toLocalTime()+" · Добавить дело")
                    }
                }
                FlowRow {
                    Do("Распределить дело") { form.clear();editingId="";editor="auto" }
                    Go("Добавить встречу") { edit() }
                }
                FlowRow {
                    Go("Расписание дня") { nav.push(ScheduleDayKey(day.toString())) }
                    if(enabled("commute")) Go("Дорога") { link("commute",day.toString()) }
                    if(enabled("shifts")) Go("Смены") { link("shifts",day.toString()) }
                }
            }

            val scheduled=mine.filter { it["date"]==day.toString() }.sortedBy { it.interval()?.start }
            if(scheduled.isNotEmpty()) Text("В плане",style=MaterialTheme.typography.titleLarge)
            scheduled.forEach { note -> key(note.id) {
                val task=tasks.firstOrNull { it.id.toString()==note["task"] }
                BoxCard(note.title,note["start"]+"–"+note["end"]) {
                    task?.due?.let { Text("Срок задания · "+it.displayDate(today)) }
                    FlowRow {
                        Go("Изменить") { edit(note) }
                        Delete(note)
                    }
                    Tick("Закреплено",note["fixed"]=="true") { save(note.change("fixed" to it.toString())) }
                    val previous=note["previous"].split(",")
                    if(previous.size==3) Go("Отменить перенос") {
                        val restored=note.change("date" to previous[0],"start" to previous[1],"end" to previous[2],"previous" to "")
                        val problem=restored.interval()?.let { bookingProblem(it,travel,note.id) }
                        if(problem==null && restored.interval()!=null) save(restored)
                        else feedback(problem ?: "Не удалось восстановить время.")
                    }
                    if(note["fixed"]!="true" && note["batch"].isNotBlank()) Go("Убрать предложенные окна") {
                        val ids=mine.filter { it["batch"]==note["batch"] && it["fixed"]!="true" }.map { it.id }
                        perform { book.removeAll(module.id,ids) }
                    }
                }
            } }
            Fold("Параметры расчёта") {
            Text("День с "+profile[wake]+":00 до "+profile[bed]+":00 · запас $buffer мин · дорога $travel мин")
            if(constraints("shifts").isNotEmpty()) Text("Для смен учтены дорога и отдых после работы.")
                if(listOf("shifts","commute").any { !enabled(it) && stored(it).isNotEmpty() }) {
                    val prefs=koinInject<Personalization>()
                    Tick("Учитывать занятость из скрытых модулей",profile[Opt.keepBusy]) { value ->
                        perform { prefs.set(Opt.keepBusy,value) }
                    }
                }
            }
        } else {
            val old=mine.firstOrNull { it.id==editingId }
            val task=taskLabels[form["task"]]
            if(editor=="auto") LaunchedEffect(task?.id) {
                if(task!=null) form["title"]=task.title
            }
            val draftNote=form.note(module.id,id=old?.id ?: "preview")
            val slot=draftNote.interval()?.takeIf { form["start"]!=form["end"] }
            val problem=slot?.let { bookingProblem(it,travel,old?.id) }
            val due=task?.due?.isoDay()
            val planned=if(editor=="auto") allocate(form.number("minutes").coerceIn(0,1440),
                week.filter { due==null || it<=due }.flatMap { freeWindows(it,form.number("travel").coerceIn(0,300)).orEmpty() },
                form["split"]=="true",buffer) else Allocation(emptyList(),0)
            var saving by remember { mutableStateOf(false) }
            BackHandler(enabled=!saving) { editor="" }
            BoxCard(if(editor=="auto") "Распределить дело" else if(old==null) "Добавить встречу" else "Изменить время") {
                if(editor=="auto") {
                    if(taskLabels.isNotEmpty()) form.Pick("task","Задание",listOf("Своё дело")+taskLabels.keys)
                    form.Input("title","Что сделать")
                    form.Input("minutes","Сколько минут нужно",true)
                    Tick("Можно разбить",form["split"]=="true") { form["split"]=it.toString() }
                    Fold("Дорога") { form.Input("travel","Дорога в одну сторону, мин",true) }
                    planned.slots.forEach { Text(it.toString()) }
                    if(planned.missing>0) Text("Не хватает "+planned.missing+" мин до выбранного срока")
                } else {
                    form.Input("title","Дело")
                    form.Date()
                    form.Input("start","Начало · ЧЧ:ММ")
                    form.Input("end","Конец · ЧЧ:ММ")
                    if(slot==null) Text("Укажите время начала и окончания в формате ЧЧ:ММ")
                    if(problem!=null) Text(problem,color=MaterialTheme.colorScheme.error)
                    if(slot!=null) {
                        val missing=slot.start.toLocalDate().through(slot.end.minusNanos(1).toLocalDate())
                            .filter { slots(it)==null }.map { it.monday() }.distinct()
                        if(missing.isNotEmpty()) Go("Загрузить нужные недели") { perform {
                            if(!repo.refresh(profile.group,missing)) feedback("Расписание пока недоступно.")
                        } }
                    }
                }
                FlowRow {
                    val valid=if(editor=="auto") planned.slots.isNotEmpty() && form.number("minutes") in 1..1440 else slot!=null && problem==null
                    Do(if(editor=="auto") "Добавить окна" else "Закрепить",!saving && valid && form["title"].isNotBlank()) {
                        saving=true
                        perform {
                            try {
                                if(editor=="auto") {
                                    val batch=UUID.randomUUID().toString()
                                    book.putAll(planned.slots.map { window ->
                                        Note(module.id,UUID.randomUUID().toString(),form["title"].trim(),mapOf(
                                            "date" to window.start.toLocalDate().toString(),"start" to window.start.toLocalTime().toString(),
                                            "end" to window.end.toLocalTime().toString(),"task" to task?.id?.toString().orEmpty(),"batch" to batch))
                                    })
                                    selected=planned.slots.first().start.toLocalDate().toString()
                                } else {
                                    val previous=old?.let { listOf(it["date"],it["start"],it["end"]).joinToString(",") }.orEmpty()
                                    val saved=draftNote.copy(id=old?.id ?: UUID.randomUUID().toString())
                                        .change("fixed" to "true","previous" to previous)
                                    book.put(saved)
                                    calendar["date"]=form.day().monday().toString()
                                    selected=form["date"]
                                }
                                editor=""
                            } finally { saving=false }
                        }
                    }
                    Go("Отмена") { if(!saving) editor="" }
                }
            }
        }
    }
}

private fun Workspace.freeWindows(day:LocalDate,travel:Int):List<Window>? {
    if(slots(day)?.all { it.bell!=null }!=true) return null
    val start=maxOf(now.withSecond(0).withNano(0).plusMinutes(1),day.atTime(profile[wake],0))
    return Window(start,day.atTime(profile[bed],0)).gaps(busy(day,travel),15)
}

private fun Workspace.bookingProblem(window:Window,travel:Int,oldId:String?):String? {
    val lastDay=window.end.minusNanos(1).toLocalDate()
    val days=window.start.toLocalDate().through(lastDay)
    return when {
        days.any { day -> slots(day)?.all { it.bell!=null }!=true } -> "Для проверки нужно полное расписание на выбранные даты"
        days.any { day -> busy(day,travel,oldId).any(window::intersects) } -> "В это время уже есть занятие, смена или встреча"
        else -> null
    }
}
