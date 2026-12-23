package ru.aktime.feature.planner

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
import ru.aktime.core.study.*
import ru.aktime.core.guide.*
import ru.aktime.core.files.*
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.*
val wake=NumberOption("planner.wake","Начинать с",8,(5..12).toList())
val bed=NumberOption("planner.bed","Заканчивать до",22,(17..23).toList())
val bufferMinutes=NumberOption("planner.buffer","Запас в минутах",10,listOf(0,5,10,15,30))
object Feature : StudyModule("planner","План недели",Art.drawable.ic_calendar_view_day,
    "Окна, дефицит, закрепление","Моя неделя","app",listOf(wake,bed,bufferMinutes)) {
    @Composable override fun Workspace.Page() {
        val f=draft("date" to (key.ref.isoDay() ?: today).toString(),"minutes" to "60","start" to "17:00","end" to "18:00",
            "task" to "Своё дело","travel" to (constraints("commute").activeRoute()?.get("minutes") ?: "0"),"split" to "true")
        val start=f.day()
        val week=start.through(start.plusDays(6))
        val budget=f.number("minutes")
        val buffer=profile[bufferMinutes]
        val windows=week.flatMap { day ->
            if(slots(day)==null || slots(day).orEmpty().any { it.bell==null }) emptyList() else {
                val end=minOf(day.atTime(profile[bed],0), (f["due"].isoDay()?.plusDays(1)?.atStartOfDay() ?: LocalDateTime.MAX))
                Window(maxOf(now.withSecond(0).withNano(0).plusMinutes(1),day.atTime(profile[wake],0)),end)
                    .gaps(busy(day,f.number("travel").coerceIn(0,300),buffer),15)
            }
        }
        val plan=allocate(budget,windows,f["split"]=="true",buffer)
        BoxCard("Свободно · ${windows.sumOf { it.minutes }} мин","С ${profile[wake]} до ${profile[bed]} ч · запас $buffer мин. Учтены пары и встречи." + if(constraints("shifts").isNotEmpty()) " Смены учтены." else " Смены не учтены.") {
            val hiddenBusy=listOf("shifts","commute").filter { !enabled(it) && stored(it).isNotEmpty() }
            if(hiddenBusy.isNotEmpty()) {
                val prefs=koinInject<Personalization>()
                Tick("Учитывать занятость из скрытых модулей",profile[Opt.keepBusy]) { enabled ->
                    perform { prefs.set(Opt.keepBusy,enabled) }
                }
            }
            Text("Дорога · "+f["travel"]+" мин в одну сторону")
            f.Date(label="Начало недели")
            val days=week.map { day -> windows.filter { it.start.toLocalDate()==day } }
            var selected by rememberSaveable(start.toString()) { mutableIntStateOf(0) }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                week.forEachIndexed { index,day ->
                    val available=days[index].sumOf { it.minutes }
                    val known=slots(day)?.all { it.bell!=null }==true
                    val label=day.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT,java.util.Locale.forLanguageTag("ru"))
                    Surface(onClick={selected=index},shape=MaterialTheme.shapes.medium,
                        color=if(index==selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.widthIn(min=48.dp).padding(8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                            Text(label)
                            Text(day.dayOfMonth.toString(),style=MaterialTheme.typography.titleMedium)
                            LinearProgressIndicator(progress={ (available/720f).coerceIn(0f,1f) },modifier=Modifier.width(32.dp))
                            Text(if(known) "$available" else "—",style=MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            Text(days[selected].joinToString(" · ") { "${it.start.toLocalTime()}–${it.end.toLocalTime()}" }.ifBlank {
                if(slots(week[selected])?.all { it.bell!=null }==true) "Свободных окон нет" else "Нет полного расписания"
            })
            if(week.any { slots(it)==null }) Go("Загрузить пропущенные недели") { perform {
                if(!repo.refresh(profile.group,week.map { it.monday() }.distinct())) feedback("Не все недели доступны. Дни без данных пропущены.")
            } }
            if(windows.isNotEmpty()) Fold("Окна") { windows.forEach { Text(it.toString().replace('T',' ')) } }
        }
        val pending=tasks.ordered("due",true)
        val labels=pending.associateBy { "${it.title} · ${it.due ?: "без срока"} · ${it.id}" }
        LaunchedEffect(key.text,labels.isEmpty()) {
            labels.entries.find { it.value.id.toString()==key.text }?.let { f["task"]=it.key }
        }
        val chosen=labels[f["task"]] ?: pending.firstOrNull { it.id.toString()==f["task"].substringAfterLast(" · ") }
        LaunchedEffect(chosen?.id,chosen?.due) {
            f["due"]=chosen?.due.orEmpty()
            if(chosen!=null) {
                f["title"]=chosen.title
                f["task"]=labels.entries.first { it.value.id==chosen.id }.key
            }
        }
        BoxCard("Распределить дело") {
            f.Pick("task","Задание",listOf("Своё дело")+labels.keys)
            f.Input("title","Что сделать")
            f.Input("minutes","Сколько минут нужно",true)
            f.Input("travel","Дорога в одну сторону, мин",true)
            Tick("Можно разбить",f["split"]=="true") { f["split"]=it.toString() }
            if(budget>0) {
                plan.slots.forEach { Text(it.toString().replace('T',' ')) }
                if(plan.missing>0) Text("Не хватает ${plan.missing} мин. Разделите дело или выберите другую неделю. Срок останется прежним.")
                Do("Добавить предложенные окна",plan.slots.isNotEmpty() && f["title"].isNotBlank()) {
                    val batch=java.util.UUID.randomUUID().toString()
                    plan.slots.forEach { w -> add(f["title"],"date" to w.start.toLocalDate().toString(),"start" to w.start.toLocalTime().toString(),
                        "end" to w.end.toLocalTime().toString(),"task" to chosen?.id?.toString().orEmpty(),"batch" to batch) }
                    f.clear()
                }
            }
        }
        Fold("Встреча или перенос вручную") {
            f.Input("title","Дело")
            f.Date()
            f.Input("start","Начало · ЧЧ:ММ");f.Input("end","Конец · ЧЧ:ММ")
            val value=f.note(module.id)
            val slot=value.interval()
            val conflict=slot!=null && busy(start,f.number("travel").coerceIn(0,300),buffer).any { it.intersects(slot) && mine.find { n -> n.id==value.id }?.interval()!=it }
            if(conflict && f["title"].isNotBlank()) Text("Пересечение с другим событием")
            Do("Закрепить",slot!=null && !conflict && f["title"].isNotBlank()) {
                val old=mine.find { it.id==value.id }
                save(value.change("fixed" to "true","previous" to old?.let { listOf(it["date"],it["start"],it["end"]).joinToString(",") }.orEmpty()))
                f.clear()
            }
        }
        mine.sortedBy { it.interval()?.start }.forEach { n -> key(n.id) {
            BoxCard(n.title,n.interval().toString().replace('T',' ')) {
                val task=tasks.firstOrNull { it.id.toString()==n["task"] }
                if(task?.due!=null) {
                    Text("Срок · "+task.due)
                    if(n["date"]>task.due.orEmpty()) Text("После срока · выберите более раннее окно")
                }
                val fixed=n["fixed"]=="true"
                Tick("Закреплено",fixed) { save(n.change("fixed" to it.toString())) }
                if(!fixed) Go("Перенести вручную") { f.load(n);feedback("Укажите время в разделе ручного переноса.") }
                if(n["previous"].isNotBlank()) Go("Отменить перенос") {
                    val (day,a,b)=n["previous"].split(",")
                    save(n.change("date" to day,"start" to a,"end" to b,"previous" to ""))
                }
                if(!fixed && n["batch"]!="") Go("Убрать предложенные окна") {
                    mine.filter { it["batch"]==n["batch"] && it["fixed"]!="true" }.forEach { drop(it) }
                }
                Delete(n)
            }
        } }
    }
}
