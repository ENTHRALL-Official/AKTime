package ru.aktime.feature.exams

import androidx.compose.foundation.layout.*
import androidx.activity.compose.BackHandler
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import java.time.temporal.ChronoUnit
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.files.PickText
import ru.aktime.core.model.*
import ru.aktime.core.preferences.*
import ru.aktime.core.study.*

val reserve=NumberOption("exams.reserve","Запас дней",2,(0..7).toList())
val duration=NumberOption("exams.timer","Пробный экзамен, мин",20,listOf(5,10,20,30,45,60))
fun topics(text:String)=text.lines().map { it.trim() }.filter(String::isNotBlank).distinct()
fun portion(count:Int,days:Int)=(count+days-1)/days

internal fun eventKind(lesson:Lesson):String? = listOf(lesson.kind,lesson.subject).firstNotNullOfOrNull { text ->
    when {
        text.contains("консультац",true) -> "Консультация"
        text.contains("экзамен",true) -> "Экзамен"
        text.contains("зачёт",true) || text.contains("зачет",true) -> "Зачёт"
        else -> null
    }
}

internal fun questionsByDay(count:Int,minutes:List<Int?>):List<Int> {
    val capacity=minutes.map { (it ?: 0)/10 }
    return spreadQuestions(minOf(count,capacity.sum()),capacity)
}

object Feature : StudyModule("exams","Сессия",Art.drawable.ic_school,
    "Подготовка и пробные билеты","Учёба","exams",listOf(reserve,duration)) {
    @Composable override fun Workspace.Page() {
        val form=draft("date" to today.plusDays(10).toString(),"kind" to "Экзамен","source" to "Личная запись")
        var selected by rememberSaveable { mutableStateOf("") }
        var editing by rememberSaveable { mutableStateOf(false) }
        var ticket by rememberSaveable { mutableStateOf("") }
        LaunchedEffect(editing,ticket) { scroll.scrollTo(0) }
        val events=mine.filter { it["date"].isoDay()!=null }
            .sortedWith(compareBy<Note> { it["date"]<today.toString() }.thenBy { it["date"] })
        val event=events.firstOrNull { it.id==selected } ?: events.firstOrNull()
        val schedule=weeks.flatMap { it.lessons }.mapNotNull { lesson ->
            val kind=eventKind(lesson)
            if(kind!=null && lesson.date>=today.toString() &&
                (profile.subgroup==0 || lesson.subgroup==null || lesson.subgroup==profile.subgroup)) lesson to kind else null
        }.distinctBy { (lesson,kind) -> Triple(lesson.subject,lesson.date,kind) }
            .filter { (lesson,kind) -> events.none { it.title==lesson.subject && it["date"]==lesson.date && it["kind"]==kind } }
            .sortedBy { it.first.date }

        if(!editing) {
            if(event==null) BoxCard("Подготовка к сессии","Добавьте экзамен, зачёт или консультацию и свой список вопросов.") {
                Do("Добавить событие") { form.clear();editing=true }
            } else key(event.id) {
                val day=requireNotNull(event["date"].isoDay())
                val questions=topics(event["questions"])
                val left=questions.filter { event["level/$it"]!="Знаю" }.sortedByDescending { event["level/$it"]=="Учу" }
                val remainingDays=ChronoUnit.DAYS.between(today,day).toInt()
                val dates=(0 until (remainingDays-profile[reserve]).coerceIn(0,366)).map { today.plusDays(it.toLong()) }
                val capacity=remember(now,weeks,notes,profile,day) { dates.map { freeMinutes(it) } }
                val assigned=questionsByDay(left.size,capacity)
                val todayCount=assigned.firstOrNull() ?: 0
                val covered=assigned.sum()
                BoxCard(event.title,event["kind"]+" · "+event["date"].displayDate(today)+" · "+event["source"]) {
                    Text(when {
                        remainingDays<0 -> "Дата прошла"
                        remainingDays==0 -> "Сегодня"
                        else -> "До события · $remainingDays дн."
                    },style=MaterialTheme.typography.titleLarge)
                    if(questions.isEmpty()) {
                        Do("Добавить вопросы") { form.load(event);editing=true }
                    } else {
                        val known=questions.size-left.size
                        Text("Изучено $known из "+questions.size)
                        LinearProgressIndicator(progress={ known.toFloat()/questions.size },modifier=Modifier.fillMaxWidth())
                        when {
                            left.isEmpty() -> Text("Все вопросы разобраны")
                            remainingDays>=0 -> Text(if(todayCount>0) "На сегодня · $todayCount вопросов" else "На сегодня вопросов в плане нет")
                        }
                        FlowRow {
                            if(todayCount>0) Do("Учить сегодня") { ticket=left.first() }
                            if(left.isNotEmpty() && todayCount==0) Do("Учить вопрос") { ticket=left.first() }
                            Go("Случайный билет") { ticket=left.ifEmpty { questions }.random() }
                        }
                    }
                }
                if(ticket in questions) BoxCard("Вопрос",ticket) {
                    Timer(ticket,profile[duration])
                    FlowRow {
                        listOf("Учу","Знаю").forEach { grade ->
                            Go(grade) {
                                val answered=ticket
                                perform {
                                    book.put(event.change("level/$answered" to grade))
                                    ticket=""
                                }
                            }
                        }
                        if(enabled("review")) Go("В повторение") { link("review",event.title,ticket) }
                        Go("Закрыть билет") { ticket="" }
                    }
                }
                if(left.isNotEmpty() && remainingDays>=0) Fold("План подготовки") {
                    when {
                        dates.isEmpty() -> Text("До события остались только резервные дни")
                        capacity.any { it==null } -> {
                            Text("Для части дней нет полного расписания")
                            val missing=dates.filterIndexed { index,_ -> capacity[index]==null }.map { it.monday() }.distinct()
                            if(missing.isNotEmpty()) Go("Загрузить расписание") { perform {
                                if(!repo.refresh(profile.group,missing.take(5))) feedback("Не все недели доступны.")
                            } }
                        }
                    }
                    if(covered<left.size) Text("Без времени для подготовки · "+(left.size-covered)+" вопросов")
                    var index=0
                    assigned.forEachIndexed { i,amount ->
                        if(amount>0) {
                            Text(dates[i].toString().displayDate(today),style=MaterialTheme.typography.titleMedium)
                            left.subList(index,index+amount).forEach { question -> Go(question) { ticket=question } }
                            index+=amount
                        }
                    }
                }
                FlowRow {
                    Go("Изменить событие") { form.load(event);editing=true }
                    Delete(event)
                }
                Fold("События сессии") {
                    events.forEach { item ->
                        FilterChip(item.id==event.id,{ selected=item.id;ticket="" },
                            label={ Text(item.title+" · "+item["date"].displayDate(today)) })
                    }
                    Do("Добавить событие") { form.clear();editing=true }
                }
            }
            if(schedule.isNotEmpty()) Fold("Из расписания АКТ",event==null) {
                schedule.forEach { (lesson,kind) ->
                    Go(lesson.date.displayDate(today)+" · "+lesson.subject+" · "+kind) {
                        form.clear()
                        form["title"]=lesson.subject
                        form["date"]=lesson.date
                        form["kind"]=kind
                        form["source"]="Расписание АКТ"
                        editing=true
                    }
                }
            }
        } else {
            var saving by remember { mutableStateOf(false) }
            BackHandler(enabled=!saving) { editing=false }
            BoxCard(if(form["id"].isBlank()) "Новое событие" else "Изменить событие") {
                form.Input("title","Предмет")
                form.Pick("kind","Вид",listOf("Экзамен","Зачёт","Консультация"))
                form.Date()
                form.Input("source","Источник")
                form.Input("questions","По одному вопросу в строке",lines=3)
                PickText("Импорт вопросов") { form["questions"]=it }
                FlowRow {
                    Do("Сохранить",form["title"].isNotBlank() && !saving) {
                        val note=form.note(module.id)
                        saving=true
                        perform {
                            try {
                                book.put(note)
                                selected=note.id
                                ticket=""
                                editing=false
                            } finally { saving=false }
                        }
                    }
                    Go("Отмена") { if(!saving) editing=false }
                }
            }
        }
    }
}
