package ru.aktime.feature.catchup

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.dp
import ru.aktime.core.designsystem.DayBadge
import ru.aktime.core.designsystem.DayHero
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.model.*
import ru.aktime.core.navigation.*
import ru.aktime.core.preferences.NumberOption
import ru.aktime.core.study.*

val limit=NumberOption("catchup.limit","Пар в день",2,(1..6).toList())

private data class MissedLesson(val ref:LessonRef,val note:Note,val materials:List<Note>) {
    val cancelled get() = note["held"]=="false"
    val finished get() = note["done"]=="true"
}

object Feature : StudyModule("catchup","Догнать после пропуска",Art.drawable.ic_menu_book,
    "Материалы, задания и план разбора пропущенных пар","Учёба","exams",listOf(limit)) {
    @Composable override fun Workspace.Page() {
        val tasksRoot=LocalRegistry.current.available.firstOrNull { it.id=="tasks" }?.root
        val picked=LessonRef.parse(key.ref)
        val initialDay=picked?.date ?: key.ref.isoDay()
        val initialSubject=picked?.subject ?: key.text
        var onlySelected by rememberSaveable { mutableStateOf(initialSubject.isNotBlank()) }
        val form=draft("from" to (initialDay ?: today.minusDays(2)).toString(),
            "until" to (initialDay ?: today).toString(),"limit" to profile[limit].toString())
        val dates=form.day("from").through(form.day("until"),32)
        val periodValid=dates.size in 1..31 && dates.last()<=today
        val missing=if(periodValid) dates.filter { slots(it)==null }.map { it.monday() }.distinct() else emptyList()
        val materials=records("materials").latestMaterials()
        val lessonRefs=if(periodValid) dates.flatMap { date ->
            slots(date).orEmpty().flatMap { slot -> slot.courses.map { LessonRef(date,slot.number,it.title) } }
        }.distinct().filter { ref ->
            !onlySelected || (picked?.let { it==ref } ?: (ref.subject==initialSubject))
        } else emptyList()
        val saved=mine.associateBy { it.id }
        val lessons=lessonRefs.filter { form["exclude/"+it.subject]!="1" }.map { ref ->
            val id=profile.group+"/"+ref.date+"/"+ref.number+"/"+ref.subject
            val note=saved[id] ?: Note(module.id,id,ref.subject,mapOf("group" to profile.group,
                "date" to ref.date.toString(),"number" to ref.number.toString()))
            val exact=materials.filter(ref::matchesMaterial)
            val dayMaterials=materials.filter { it["subject"].equals(ref.subject,true) && it["date"]==ref.date.toString() &&
                it["slot"].isBlank() && it["number"].isBlank() }
            MissedLesson(ref,note,exact+dayMaterials)
        }
        val pending=lessons.filter { !it.cancelled && !it.finished }
        val subjects=lessons.filterNot { it.cancelled }.map { it.ref.subject }.toSet()
        val debts=records("debts").filter { it["subject"] in subjects && it["state"]!="Принято" }
        val tracked=debts.map { it["task"] }.toSet()
        val assignments=tasks.ordered("due",true)
            .filter { enabled("tasks") && it.subject in subjects && it.id.toString() !in tracked }
        val submissionCount=debts.count { it["state"]!="Жду проверки" }+assignments.size
        val urgent=(assignments.filter { it.priority || it.due.orEmpty().isNotBlank() && it.due.orEmpty()<=today.plusDays(2).toString() }
            .map { it.subject }+debts.filter { it["state"]!="Жду проверки" && it["date"].isNotBlank() &&
            it["date"]<=today.plusDays(2).toString() }.map { it["subject"] }).toSet()
        val queue=pending.sortedByDescending { it.ref.subject in urgent }
        val daily=form.number("limit",profile[limit]).coerceIn(1,6)
        val range=form["from"].displayDate(today)+" — "+form["until"].displayDate(today)
        val title=when {
            !periodValid -> "Уточните период"
            queue.isNotEmpty() -> "Сегодня догнать"
            missing.isNotEmpty() -> "Нужно расписание"
            lessons.any { it.finished } -> "Все пары разобраны"
            else -> "Нет пар для разбора"
        }
        DayHero(icon,if(onlySelected) initialSubject else "После пропуска",title,range) {
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                DayBadge("Пар к разбору · "+queue.size)
                DayBadge("Работ к сдаче · $submissionCount")
            }
            if(queue.isNotEmpty()) Text("На сегодня · "+minOf(daily,queue.size)+" из "+queue.size)
            if(!periodValid) Text("Выберите период от 1 до 31 дня, до сегодняшнего дня включительно.")
            if(missing.isNotEmpty()) {
                Text("Недель без расписания · "+missing.size)
                if(profile.group.isNotBlank()) Do("Загрузить расписание") { perform {
                    if(!repo.refresh(profile.group,missing)) feedback("Часть расписания недоступна.")
                } }
            }
        }

        if(assignments.isNotEmpty() || debts.isNotEmpty()) BoxCard("Что ещё сдать",
            if(submissionCount==0) "Работы уже ждут проверки." else "Задания и пересдачи по выбранным предметам.") {
            debts.sortedBy { it["state"]=="Жду проверки" }.forEach { debt ->
                Go(debt.title+" · "+debt["state"]+debt["date"].takeIf(String::isNotBlank)
                    ?.let { " · "+it.displayDate(today) }.orEmpty()) { link("debts",debt.id) }
            }
            assignments.forEach { task ->
                Go(task.title+task.due?.let { " · "+it.displayDate(today) }.orEmpty()) {
                    if(enabled("debts")) link("debts","subject/"+task.subject,task.id.toString())
                    else tasksRoot?.let(nav::push)
                }
            }
        }

        Fold("План восстановления",!periodValid) {
            FlowRow { form.Date("from","С");form.Date("until","По") }
            form.Input("limit","Пар в день",true)
            if(initialSubject.isNotBlank()) Tick("Только выбранная пара или предмет",onlySelected) { onlySelected=it }
            if(!onlySelected) lessonRefs.map { it.subject }.distinct().forEach { subject ->
                Tick(subject,form["exclude/$subject"]!="1") { form["exclude/$subject"]=if(it) "" else "1" }
            }
        }
        queue.forEachIndexed { index,item -> key(item.note.id) {
            LessonCard(item,if(index<daily) "Разобрать сегодня"
                else "Разобрать "+today.plusDays((index/daily).toLong()).relativeTo(today).lowercase())
        } }
        val byDay=queue.groupBy { it.ref.date }.filterValues { it.size>1 }
        if(byDay.isNotEmpty()) Fold("Отметить день целиком") {
            byDay.forEach { (day,items) ->
                Go(day.relativeTo(today)+" · разобрано "+items.size+" пар") {
                    perform { book.putAll(items.map { it.note.change("done" to "true") }) }
                }
            }
        }
        val settled=lessons.filter { it.cancelled || it.finished }
        if(settled.isNotEmpty()) Fold("Разобранные и отменённые · "+settled.size,queue.isEmpty()) {
            settled.forEach { item -> key(item.note.id) { LessonCard(item,"") } }
        }

        val unknown=queue.filter { it.materials.isEmpty() }
        if(unknown.isNotEmpty()) {
            val message=unknown.joinToString("\n","Привет! Подскажи, пожалуйста, темы и задания за эти пары\n") {
                it.ref.date.relativeTo(today)+" · "+it.ref.subject
            }
            val request=draft("text" to message)
            Fold("Спросить одногруппника") {
                request.Input("text","Личное сообщение",lines=3)
                CopyText(request["text"])
            }
        }
    }

    @Composable private fun Workspace.LessonCard(item:MissedLesson,plan:String) {
        val (lesson,note,materials)=item
        val date=lesson.date.relativeTo(today)
        val number=if(lesson.number==0) "Классный час" else "Пара "+lesson.number
        BoxCard(lesson.subject,"$date · $number") {
            DayBadge(when {
                item.cancelled -> "Пара отменена"
                item.finished -> "Разобрано"
                else -> plan
            })
            if(!item.cancelled) {
                if(materials.isNotEmpty()) {
                    Text("Материалы",style=MaterialTheme.typography.titleSmall)
                    materials.take(3).forEach { material -> Go(material.title) { link("materials",material.id) } }
                } else Text("К этой паре пока нет сохранённых материалов.")
                FlowRow {
                    if(enabled("materials")) Go("Материалы пары") { link("materials",lesson.reference) }
                    if(enabled("review")) Go("Повторить") { link("review",lesson.subject,materials.firstOrNull()?.title ?: lesson.subject) }
                }
                if(item.finished) Go("Вернуть в план") { save(note.change("done" to "false")) }
                else Do("Разобрался") { save(note.change("done" to "true")) }
            }
            Fold("Статус пары") {
                val status=note["held"]
                FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    listOf("Уточнить" to "", "Состоялась" to "true", "Отменено" to "false").forEach { (label,value) ->
                        FilterChip(status==value,{ save(note.change("held" to value)) },{ Text(label) })
                    }
                }
                Go("Расписание дня") { nav.push(ScheduleDayKey(lesson.date.toString())) }
            }
        }
    }
}
