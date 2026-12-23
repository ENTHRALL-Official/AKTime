package ru.aktime.feature.shifts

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
val rest=NumberOption("shifts.rest","После смены, мин",60,listOf(30,60,90,120,480))
val travel=NumberOption("shifts.travel","Дорога, мин",30,listOf(0,15,30,40,60,90))
fun repeatDays(start:LocalDate,days:Int,on:Int,off:Int)=(0 until days).filter { it%(on+off)<on }.map { start.plusDays(it.toLong()) }
object Feature : StudyModule("shifts","Работа по сменам",Art.drawable.ic_calendar_month,
    "Конфликты смен и экспорт","Студенческая жизнь","work",listOf(rest,travel)) {
    @Composable override fun Workspace.Page() {
        val f=draft("date" to today.toString(),"start" to "16:30","end" to "22:00","on" to "2","off" to "2","days" to "1",
            "travel" to (constraints("commute").activeRoute()?.get("minutes") ?: profile[travel].toString()))
        val route=f.number("travel",-1)
        val pause=profile[rest]
        BoxCard("Рабочий календарь") {
            f.Date()
            FlowRow { listOf(2,3).forEach { n -> Go("$n/$n") { f["on"]=n.toString();f["off"]=n.toString();f["days"]="28" } } }
            f.Input("start","С · ЧЧ:ММ");f.Input("end","До · ЧЧ:ММ")
            f.Input("travel","На дорогу, мин",true)
            Fold("Повторять · "+f["days"]+" дн.") {
                f.Input("on","Рабочих подряд",true);f.Input("off","Выходных",true);f.Input("days","Дней в календаре",true)
            }
            Do("Добавить смены",validTime(f["start"]) && validTime(f["end"]) && f["start"]!=f["end"] &&
                f.number("on") in 1..90 && f.number("off",-1) in 0..90 && f.number("days") in 1..90 && route in 0..300) {
                repeatDays(f.day(),f.number("days"),f.number("on"),f.number("off")).forEach { d ->
                    save(f.note(module.id,"Смена · $d","$d/"+f["start"]).change("date" to d.toString()))
                }
            }
        }
        val entries=mine.sortedBy { it.interval()?.start }
        entries.filter { it.interval()!=null }.forEach { n -> key(n.id) {
            val interval=requireNotNull(n.interval())
            val dates=interval.start.toLocalDate().through(interval.end.toLocalDate())
            val transfer=n.minutes("travel")
            BoxCard(interval.toString().replace('T',' '),"Дорога · $transfer мин") {
                if(dates.any { slots(it)==null }) Go("Загрузить расписание") { perform {
                    if(!repo.refresh(profile.group,dates)) feedback("Пока нет данных для проверки.")
                } }
                dates.flatMap { slots(it).orEmpty() }.forEach { lesson ->
                    val time=lesson.interval() ?: run { Text("Время пары не указано · проверьте вручную");return@forEach }
                    interval.conflictHint(time,transfer)?.let { hint ->
                        Text("Пересечение · № ${lesson.number}",color=MaterialTheme.colorScheme.error)
                        Text(hint)
                    }
                }
                if(entries.any { it!=n && it.interval()?.expand(pause)?.intersects(interval)==true }) Text("Между сменами мало отдыха")
                Delete(n)
            }
        } }
        val free=f.day().through(f.day().plusDays(6)).filter { slots(it)?.all { slot -> slot.bell!=null }==true }.flatMap { d ->
            Window(maxOf(now,d.atTime(8,0)),d.atTime(22,0)).gaps(busy(d,route.coerceIn(0,300),pause),60)
        }
        val letter=draft("text" to free.joinToString("\n") { it.toString().replace('T',' ') })
        Fold("Когда могу работать") {
            if(free.isEmpty()) Text("Нет подтверждённых окон. Проверьте недели.")
            letter.Input("text","Только даты и время",lines=3)
            CopyText(letter["text"])
        }
        Go("Учёба и работа") { guide("work-combine") }
    }
}
