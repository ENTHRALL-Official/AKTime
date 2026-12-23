package ru.aktime.feature.shifts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.designsystem.DayBadge
import ru.aktime.core.designsystem.DayHero
import ru.aktime.core.model.*
import ru.aktime.core.navigation.*
import ru.aktime.core.preferences.*
import ru.aktime.core.study.*

val travel=NumberOption("shifts.travel","Дорога, мин",30,listOf(0,15,30,40,60,90))
fun repeatDays(start:LocalDate,days:Int,on:Int,off:Int)=(0 until days).filter { it%(on+off)<on }.map { start.plusDays(it.toLong()) }

object Feature : StudyModule("shifts","Работа по сменам",Art.drawable.ic_calendar_month,
    "Рабочая неделя и пересечения с учёбой","Студенческая жизнь","work",listOf(shiftRest,travel)) {
    @Composable override fun Workspace.Page() {
        val initialDay=key.ref.isoDay() ?: today
        var selected by rememberSaveable { mutableStateOf(initialDay.toString()) }
        val day=selected.isoDay() ?: today
        val monday=day.monday()
        val week=monday.through(monday.plusDays(6))
        val recovery=profile[shiftRest]
        val route=constraints("commute").activeRoute()
        val routeMinutes=(route?.minutes("minutes") ?: profile[travel]).coerceIn(0,300)
        val form=draft("date" to day.toString(),"start" to "16:30","end" to "22:00",
            "travel" to routeMinutes.toString(),"on" to "2","off" to "2","days" to "28")
        val entries=mine.filter { it.interval()!=null }.sortedBy { it.interval()?.start }
        var editing by rememberSaveable { mutableStateOf(false) }
        var pattern by rememberSaveable { mutableStateOf("Одна смена") }
        var deletingSeries by rememberSaveable { mutableStateOf("") }
        LaunchedEffect(editing) { scroll.scrollTo(0) }

        fun openEditor(note:Note?=null) {
            form.clear()
            pattern="Одна смена"
            if(note!=null) form.load(note)
            form["travel"]=form["travel"].ifBlank { profile[travel].toString() }
            editing=true
        }

        if(editing) {
            val existing=entries.firstOrNull { it.id==form["id"] }
            val repeat=pattern!="Одна смена" && existing==null
            val length=form.number("days")
            val countOn=form.number("on")
            val countOff=form.number("off",-1)
            val minutes=form.number("travel",-1)
            val valid=validTime(form["start"]) && validTime(form["end"]) && form["start"]!=form["end"] &&
                minutes in 0..300 && (!repeat || (length in 1..90 && countOn in 1..90 && countOff in 0..90))
            val editingDay=form.day()
            val dates=if(!valid) emptyList() else if(repeat) repeatDays(editingDay,length,countOn,countOff) else listOf(editingDay)
            val duplicates=entries.filter { it.id!=existing?.id && it["start"]==form["start"] }.map { it["date"] }.toSet()
            val draftNote=form.note(module.id,id=existing?.id ?: "preview")
            val toSave=dates.filterNot { it.toString() in duplicates }
            val previews=toSave.map { date -> draftNote.copy(id=existing?.id ?: "preview/$date",
                fields=draftNote.fields+("date" to date.toString())) }
            val previewChecks=previews.map { checkShift(it,recovery,entries+previews) }
            var saving by remember { mutableStateOf(false) }
            BackHandler(enabled=!saving) { editing=false }
            BoxCard(if(existing==null) "Добавить смену" else "Изменить смену","Время окончания раньше начала означает ночную смену.") {
                form.Date(label="Начало")
                form.Input("start","С · ЧЧ:ММ")
                form.Input("end","До · ЧЧ:ММ")
                form.Input("travel","На дорогу, мин",true)
                if(existing==null) {
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        listOf("Одна смена","2/2","3/3","Свой цикл").forEach { label ->
                            FilterChip(pattern==label,{
                                pattern=label
                                if(label=="2/2" || label=="3/3") {
                                    form["on"]=label.take(1);form["off"]=label.take(1)
                                }
                            },{ Text(label) })
                        }
                    }
                    if(repeat) {
                        form.Input("days","Длина периода, дней",true)
                        if(pattern=="Свой цикл") {
                            form.Input("on","Рабочих дней подряд",true)
                            form.Input("off","Выходных подряд",true)
                        }
                    }
                }
                if(existing==null && route!=null) Text("Дорога подставлена из маршрута «"+route.title+"».")
                if(dates.isNotEmpty()) {
                    Text("Смен к сохранению: "+toSave.size)
                    if(toSave.size<dates.size) Text("Смены с таким началом уже записаны: "+(dates.size-toSave.size))
                    val overlaps=previewChecks.count { it.messages.isNotEmpty() }
                    if(overlaps>0) Text("С конфликтами: $overlaps. Детали будут в календаре.",color=MaterialTheme.colorScheme.error)
                    if(previewChecks.any { !it.complete }) Text("Для части смен расписание ещё не проверено.")
                }
                FlowRow {
                    Do(if(existing==null) "Добавить смены" else "Сохранить смену",toSave.isNotEmpty() && !saving) {
                        val series=existing?.get("series") ?: if(toSave.size>1) UUID.randomUUID().toString() else ""
                        val shifts=previews.map { item ->
                            val date=item["date"]
                            item.copy(id=existing?.id ?: UUID.randomUUID().toString(),title="Смена · $date").change("series" to series)
                        }
                        saving=true
                        perform {
                            try {
                                book.putAll(shifts)
                                selected=toSave.first().toString()
                                editing=false
                            } finally { saving=false }
                        }
                    }
                    Go("Отмена") { if(!saving) editing=false }
                }
            }
            return
        }

        val days=week.associateWith { date ->
            val range=Window(date.atStartOfDay(),date.plusDays(1).atStartOfDay())
            entries.filter { it.interval()?.intersects(range)==true }
        }
        val weekEntries=days.values.flatten().distinctBy { it.id }
        val checks=weekEntries.associate { it.id to checkShift(it,recovery,entries) }
        val conflicts=checks.values.count { it.messages.isNotEmpty() }
        val incomplete=checks.values.count { !it.complete }
        val range=monday.relativeTo(today)+" — "+week.last().relativeTo(today)
        DayHero(icon,range,if(weekEntries.isEmpty()) "Неделя без смен" else "Рабочая неделя",
            if(weekEntries.isEmpty()) "Добавьте смену или график 2/2 либо 3/3."
            else "Смен: "+weekEntries.size+" · конфликтов: $conflicts · без полной проверки: $incomplete") {
            Do("Добавить смену") { openEditor() }
        }
        BoxCard("Календарь") {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                Go("‹ Неделя") { selected=day.minusWeeks(1).toString() }
                Go("Сегодня") { selected=today.toString() }
                Go("Неделя ›") { selected=day.plusWeeks(1).toString() }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                week.forEach { date ->
                    val hasShift=days[date].orEmpty().isNotEmpty()
                    val conflict=days[date].orEmpty().any { checks[it.id]?.messages?.isNotEmpty()==true }
                    val colors=MaterialTheme.colorScheme
                    Surface(onClick={ selected=date.toString() },modifier=Modifier.weight(1f).heightIn(min=56.dp).semantics {
                        this.selected=date==day
                        stateDescription=when {
                            conflict -> "Есть конфликт"
                            hasShift -> "Есть смена"
                            else -> "Без смен"
                        }
                    },
                        shape=MaterialTheme.shapes.small,color=when {
                            date==day -> colors.primaryContainer
                            conflict -> colors.errorContainer
                            else -> colors.surfaceContainer
                        }) {
                        Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.padding(vertical=4.dp)) {
                            Text(date.dayOfWeek.getDisplayName(TextStyle.SHORT,Locale.forLanguageTag("ru")),style=MaterialTheme.typography.labelSmall)
                            Text(date.dayOfMonth.toString(),style=MaterialTheme.typography.titleMedium)
                            if(hasShift) Text(if(conflict) "!" else "•",color=if(conflict) colors.error else colors.primary)
                        }
                    }
                }
            }
        }

        val dayShifts=days[day].orEmpty()
        BoxCard(day.relativeTo(today),when {
            slots(day)==null -> "Расписание занятий пока не загружено"
            dayShifts.isEmpty() -> "Смен на этот день нет"
            else -> "Отдых после смены: $recovery мин"
        }) {
            FlowRow {
                Go("Расписание дня") { nav.push(ScheduleDayKey(day.toString())) }
                if(enabled("planner")) Go("План недели") { link("planner",day.toString()) }
                if(enabled("commute")) Go("Дорога") { link("commute",day.toString()) }
            }
            val missing=(listOf(day)+dayShifts.flatMap { checkDates(it) }).distinct().filter { slots(it)==null }
            if(missing.isNotEmpty() && profile.group.isNotBlank()) Go("Загрузить расписание") {
                perform {
                    if(!repo.refresh(profile.group,missing.map { it.monday() }.distinct())) feedback("Часть расписания недоступна.")
                }
            }
        }
        dayShifts.forEach { note -> key(note.id) {
            val window=requireNotNull(note.interval())
            val check=checks.getValue(note.id)
            val overnight=window.start.toLocalDate()!=window.end.toLocalDate()
            BoxCard(window.start.toLocalTime().toString()+"–"+window.end.toLocalTime(),
                if(overnight) "Ночная смена · "+window.start.toLocalDate().relativeTo(today) else "Рабочая смена") {
                val colors=MaterialTheme.colorScheme
                if(check.messages.isNotEmpty()) DayBadge("Есть конфликт",colors.errorContainer,colors.onErrorContainer)
                else if(check.complete) DayBadge("Пересечений нет")
                if(!check.complete) DayBadge("Расписание проверено не полностью")
                Text("Дорога: "+note.minutes("travel")+" мин в одну сторону")
                check.messages.forEach { Text(it,color=colors.error) }
                FlowRow {
                    Go("Изменить смену") { openEditor(note) }
                    Delete(note)
                }
            }
        } }

        val series=entries.filter { it["series"].isNotBlank() }.groupBy { it["series"] }
        if(series.isNotEmpty()) Fold("Серии смен") {
            series.forEach { (id,items) -> key(id) {
                Text(items.first()["date"].displayDate(today)+" — "+items.last()["date"].displayDate(today)+" · "+items.size+" смен")
                Go("Удалить серию") { deletingSeries=id }
            } }
        }
        if(deletingSeries in series) AlertDialog(
            onDismissRequest={deletingSeries=""},
            title={Text("Удалить все смены серии?")},
            confirmButton={Do("Удалить серию") {
                val ids=series.getValue(deletingSeries).map { it.id }
                perform { book.removeAll(module.id,ids);deletingSeries="" }
            }},
            dismissButton={Go("Отмена") { deletingSeries="" }}
        )
        val windows=week.filter { slots(it)?.all { slot -> slot.bell!=null }==true }.flatMap { date ->
            val start=maxOf(now,date.atTime(8,0))
            Window(start,date.atTime(22,0)).gaps(busy(date,routeMinutes),60)
        }
        Fold("Когда могу работать") {
            if(windows.isEmpty()) Text("Нет подтверждённых окон от 60 минут.")
            else {
                val letter=draft("text" to windows.joinToString("\n") { it.toString() })
                key(monday) {
                    letter.Input("text","Даты и время для копирования",lines=3)
                    CopyText(letter["text"])
                }
            }
        }
        Go("Учёба и работа") { guide("work-combine") }
    }
}

private data class ShiftCheck(val complete:Boolean,val messages:List<String>)

private fun checkDates(note:Note):List<LocalDate> {
    val window=note.interval()?.expand(note.minutes("travel")) ?: return emptyList()
    return window.start.toLocalDate().through(window.end.minusNanos(1).toLocalDate())
}

private fun Workspace.checkShift(note:Note,rest:Int,entries:List<Note>):ShiftCheck {
    val window=note.interval() ?: return ShiftCheck(false,emptyList())
    val travel=note.minutes("travel")
    val dates=checkDates(note)
    val lessons=dates.flatMap { slots(it).orEmpty() }
    val complete=dates.all { slots(it)!=null } && lessons.all { it.bell!=null }
    val conflicts=buildList {
        lessons.forEach { lesson ->
            lesson.interval()?.let { interval -> window.conflictHint(interval,travel) }?.let {
                add(lesson.courses.joinToString(" / ") { course -> course.title }+" · "+lesson.date.relativeTo(today)+". "+it)
            }
        }
        val commitment=note.shiftCommitment(rest)
        if(commitment!=null) {
            if(constraints("planner").any { it.interval()?.intersects(commitment)==true }) add("Пересечение с делом в «Плане недели». Учтены дорога и отдых.")
            if(entries.any { it.id!=note.id && it.shiftCommitment(rest)?.intersects(commitment)==true }) add("Две смены пересекаются или между ними мало времени на дорогу и отдых.")
        }
    }
    return ShiftCheck(complete,conflicts)
}
