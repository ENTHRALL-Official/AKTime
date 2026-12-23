package ru.aktime.feature.commute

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
val reserve=NumberOption("commute.buffer","Запас, мин",10,listOf(0,5,10,15,20,30))
val transfer=NumberOption("commute.transfer","Переход, мин",10,listOf(5,10,15,20,25,30))
fun departure(start:LocalDateTime,minutes:Int,reserve:Int)=start.minusMinutes((minutes+reserve).toLong())
object Feature : StudyModule("commute","Дорога и корпуса",Art.drawable.ic_schedule,
    "Выход и переходы","Студенческая жизнь","campus",listOf(reserve,transfer)) {
    @Composable override fun Workspace.Page() {
        val f=draft("query" to key.text,"date" to (key.ref.isoDay() ?: today).toString(),"buffer" to profile[reserve].toString())
        val routes=mine.sortedByDescending { it["active"]=="true" }
        val chosen=routes.activeRoute()
        val day=f.day()
        val timetable=slots(day)
        val pairs=timetable.orEmpty()
        val first=if(day<today) pairs.firstOrNull() else pairs.nextDeparture(now)
        val time=first?.interval()?.start
        val context=androidx.compose.ui.platform.LocalContext.current
        val rooms by koinInject<GuideRepository>().rooms.collectAsStateWithLifecycle(emptyList())
        BoxCard(when {
            timetable==null -> "Нет данных на $day"
            pairs.isEmpty() -> "Пар нет"
            first==null -> "На сегодня всё"
            time==null -> "Начало не указано"
            chosen==null -> "Начало в ${time.toLocalTime()}"
            else -> {
                val exit=departure(time,chosen.minutes("minutes"),chosen.minutes("buffer"))
                val minutes=ChronoUnit.MINUTES.between(now,exit)
                when {
                    minutes<0 && day==today -> "Пора выходить · пара в ${time.toLocalTime()}"
                    minutes in 0..120 -> "Выйти в ${exit.toLocalTime()} · через $minutes мин"
                    else -> "${exit.toLocalDate().relativeTo(today)} · выйти в ${exit.toLocalTime()}"
                }
            }
        },chosen?.let { it.title+" · "+it["minutes"]+" мин + "+it["buffer"]+" мин запаса" }.orEmpty()) {
            if(first!=null) {
                Text(first.courses.joinToString(" / ") { it.title },style=MaterialTheme.typography.titleLarge)
                first.courses.flatMap { it.variants }.map { it.room }.filter(String::isNotBlank).distinct().forEach { room ->
                    Go("Найти $room") { f["query"]=room }
                }
            }
            f.Date()
            if(timetable==null) Go("Загрузить неделю") { perform { if(!repo.refresh(profile.group,listOf(day.monday()))) feedback("Нет связи с расписанием. Повторите позже.") } }
            pairs.zipWithNext().forEach { (a,b) ->
                val from=a.interval()?.end ?: return@forEach
                val to=b.interval()?.start ?: return@forEach
                val gap=ChronoUnit.MINUTES.between(from,to)
                val need=profile[transfer]
                val offices=listOf(a.roomGroups(),b.roomGroups()).filter(String::isNotBlank).distinct()
                if(offices.size>1) Text(offices.joinToString(" → ")+" · $gap мин"+if(gap<need)" · не хватает ${need-gap} мин" else "")
            }
        }
        Fold("Места старта",chosen==null) {
            routes.forEach { r ->
                Go(r.title+" · "+r["minutes"]+" мин") { routes.forEach { save(it.change("active" to (it.id==r.id).toString())) } }
                Delete(r)
            }
            f.Input("title","Откуда")
            f.Input("minutes","Дорога, мин",true)
            f.Input("buffer","Запас, мин",true)
            Do("Сохранить маршрут",f["title"].isNotBlank() && f.number("minutes") in 1..1440 && f.number("buffer",-1) in 0..300) {
                routes.filter { it["active"]=="true" }.forEach { save(it.change("active" to "false")) };save(f.note(module.id).change("active" to "true"));f.clear()
            }
        }
        BoxCard("Кабинеты и входы") {
            f.Input("query","Номер или место")
            val query=f["query"].trim()
            val matching=rooms.filter { query.isNotEmpty() && (it.number+" "+it.purpose+" "+it.building).contains(query,true) }
            matching.take(20).forEach { room ->
                Text(listOf(room.number,room.purpose,room.building,room.floor,room.address).filter(String::isNotBlank).joinToString(" · "))
                if(room.address.isNotBlank()) Go("Открыть в картах") {
                    val uri=android.net.Uri.parse("geo:0,0?q="+android.net.Uri.encode(room.address))
                    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,uri)) }
                        .onFailure { feedback("Карты не установлены. Адрес указан в карточке.") }
                }
            }
            if(matching.size>20) Text("Уточните поиск · найдено ${matching.size}")
            if(query.isNotEmpty() && matching.isEmpty()) Text("Проверьте адрес и вход по справочнику")
            answers.filter { it.topicId=="campus" }.forEach { a -> Go(a.title) { guide(a.id) } }
            Text("Маршруты по этажам без лестниц уточните перед поездкой.")
        }
    }
}
