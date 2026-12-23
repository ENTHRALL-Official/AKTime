package ru.aktime.feature.exams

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
val reserve=NumberOption("exams.reserve","Запас дней",2,(0..7).toList())
val duration=NumberOption("exams.timer","Пробный экзамен, мин",20,listOf(5,10,20,30,45,60))
fun topics(text:String)=text.lines().map { it.trim() }.filter(String::isNotBlank).distinct()
fun portion(count:Int,days:Int)=(count+days-1)/days
object Feature : StudyModule("exams","Сессия",Art.drawable.ic_school,
    "Подготовка и билет","Учёба","exams",listOf(reserve,duration)) {
    @Composable override fun Workspace.Page() {
        val f=draft("date" to today.plusDays(10).toString(),"kind" to "Экзамен","source" to "Личная запись")
        var create by rememberSaveable { mutableStateOf(mine.isEmpty()) }
        val schedule=weeks.flatMap { it.lessons }.filter { it.date>=today.toString() &&
            listOf("экзамен","зачёт","зачет","консультац").any { tag -> (it.kind+it.subject).contains(tag,true) } }
        schedule.distinct().forEach { l -> Go("${l.date} · ${l.subject}") { create=true;f["title"]=l.subject;f["date"]=l.date;f["source"]="Расписание АКТ" } }
        if(!create) Go("Добавить событие") {create=true}
        else BoxCard("Событие") {
            f.Input("title","Предмет")
            f.Pick("kind","Вид",listOf("Экзамен","Зачёт","Консультация"))
            f.Date()
            f.Input("source","Источник")
            PickText("Импорт вопросов") { f["questions"]=it }
            f.Input("questions","По одному вопросу в строке",lines=3)
            Do("Сохранить",f["title"].isNotBlank()) { save(f.note(module.id));f.clear();create=false }
        }
        mine.sortedWith(compareBy<Note> { it["date"]<today.toString() }.thenBy { it["date"] }).forEach { n -> key(n.id) {
            val day=LocalDate.parse(n["date"])
            val questions=topics(n["questions"])
            val left=questions.filter { n["level/$it"]!="Знаю" }.sortedByDescending { n["level/$it"]=="Учу" }
            val days=ChronoUnit.DAYS.between(today,day).toInt()
            val studyDays=days-profile[reserve]
            BoxCard(n.title,n["kind"]+" · "+day.relativeTo(today)+" · "+n["source"]) {
                Text(if(days>=0) "Осталось дней · $days" else "Дата прошла")
                var ticket by rememberSaveable { mutableStateOf("") }
                if(left.isNotEmpty() && days>=0) {
                    val dates=(0 until studyDays.coerceIn(0,366)).map { today.plusDays(it.toLong()) }
                    val capacity=remember(now,weeks,notes,profile,day) { dates.map { freeMinutes(it) } }
                    val assigned=spreadQuestions(left.size,capacity.map { it ?: 0 })
                    val count=assigned.firstOrNull() ?: 0
                    Text("Изучено · ${questions.size-left.size} из ${questions.size} · на сегодня $count")
                    LinearProgressIndicator(progress={ 1f-left.size.toFloat()/questions.size },modifier=Modifier.fillMaxWidth())
                    if(studyDays<=0) Text("Остались дни резерва")
                    else if(capacity.any { it==null }) Text("В расчёте только дни с известным расписанием")
                    val available=capacity.filterNotNull().sum()
                    if(available==0) Text("Свободные окна не найдены")
                    else if(available<left.size*10) Text("Не хватает ${left.size*10-available} мин, если тратить на вопрос по 10 мин")
                    Do("Учить сегодня") { ticket=left.first() }
                    Fold("План по дням") {
                        var index=0
                        assigned.forEachIndexed { i,amount ->
                            if(amount>0) Text(dates[i].relativeTo(today)+" · "+left.subList(index,index+amount).joinToString(" / "))
                            index+=amount
                        }
                    }
                }
                if(questions.isNotEmpty()) {
                    if(left.isEmpty()) Text("Все вопросы разобраны · ${questions.size}")
                    Do("Случайный билет") { ticket=left.ifEmpty { questions }.random() }
                    if(ticket.isNotEmpty()) {
                        Text(ticket)
                        Timer(ticket,profile[duration])
                        FlowRow { listOf("Учу","Знаю").forEach { grade -> Go(grade) { save(n.change("level/$ticket" to grade));ticket="" } } }
                        if(enabled("review")) Go("В повторение") { link("review",n.title,ticket) }
                    }
                }
                Go("Уточнить дату и вопросы") { create=true;f.load(n);feedback("Измените событие в форме сверху.") }
                Delete(n)
            }
        } }
    }
}
