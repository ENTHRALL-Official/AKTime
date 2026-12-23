package ru.aktime.feature.debts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.dp
import ru.aktime.core.designsystem.DayBadge
import ru.aktime.core.designsystem.DayHero
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.files.OpenFile
import ru.aktime.core.files.PickFile
import ru.aktime.core.model.*
import ru.aktime.core.navigation.*
import ru.aktime.core.preferences.Choice
import ru.aktime.core.study.*

val stages=listOf("Выполнить","Исправить","Жду проверки","Защитить","Принято")
val initial=Choice("debts.start","Начальный фильтр","Все",*(listOf("Все")+stages).map { it to it }.toTypedArray())
private val sections=listOf("Нужно сдать","Жду проверки","Принято")

private fun section(state:String)=if(state in sections.drop(1)) state else sections.first()

object Feature : StudyModule("debts","Долги и пересдачи",Art.drawable.ic_task_alt,
    "Что сдать, что на проверке и что принято","Учёба","exams",listOf(initial)) {
    @Composable override fun Workspace.Page() {
        val lesson=LessonRef.parse(key.ref)
        val linkedTask=tasks.firstOrNull { it.id.toString()==key.text }
        val linkedDebt=mine.firstOrNull { it.id==key.ref || (key.text.isNotBlank() && it["task"]==key.text) }
        val filterSubject=lesson?.subject ?: key.ref.takeIf { it.startsWith("subject/") }?.removePrefix("subject/").orEmpty()
        var subject by rememberSaveable { mutableStateOf(filterSubject) }
        var mode by rememberSaveable { mutableStateOf(section(linkedDebt?.get("state") ?: profile[initial])) }
        val filter=draft("state" to profile[initial].takeIf { it !in sections }.orEmpty().ifBlank { "Все" })
        val stageFilter=filter["state"]
        var selected by rememberSaveable { mutableStateOf(linkedDebt?.id.orEmpty()) }
        var adding by rememberSaveable { mutableStateOf(false) }
        var handledTaskLink by rememberSaveable { mutableStateOf(false) }
        val form=draft("subject" to filterSubject,"date" to today.toString(),"state" to stages.first(),"hasDate" to "false")
        val taskChoices=tasks.groupBy { it.title }.flatMap { (title,items) ->
            items.map { task -> (if(items.size==1) title else "$title · "+task.subject+" · "+task.id) to task }
        }.toMap()
        val tracked=mine.map { it["task"] }.filter(String::isNotBlank).toSet()
        val availableChoices=taskChoices.filterValues { it.id.toString() !in tracked }

        fun start(task:Assignment?=null) {
            form.clear()
            if(task!=null) {
                form["task"]=availableChoices.entries.firstOrNull { it.value.id==task.id }?.key.orEmpty()
                form["subject"]=task.subject
                form["date"]=task.due?.takeIf { it.isoDay()!=null } ?: today.toString()
                form["hasDate"]=(task.due?.isoDay()!=null).toString()
            } else form["subject"]=subject
            adding=true
        }

        LaunchedEffect(linkedTask?.id,linkedDebt?.id) {
            if(!handledTaskLink) {
                if(linkedDebt!=null) {
                    selected=linkedDebt.id
                    mode=section(linkedDebt["state"])
                    filter["state"]="Все"
                    handledTaskLink=true
                } else if(linkedTask!=null) {
                    start(linkedTask)
                    handledTaskLink=true
                }
            }
        }
        LaunchedEffect(adding,selected) { scroll.scrollTo(0) }

        if(adding) {
            var saving by remember { mutableStateOf(false) }
            BackHandler(enabled=!saving) { adding=false }
            val task=availableChoices[form["task"]]
            BoxCard("Добавить работу","Задайте следующий этап и срок, если он известен.") {
                if(availableChoices.isNotEmpty()) form.Pick("task","Связать с заданием",listOf("Без связи")+availableChoices.keys)
                if(task==null) {
                    form.Input("title","Работа")
                    form.Input("subject","Предмет")
                } else Text(task.title,style=MaterialTheme.typography.titleMedium)
                form.Input("teacher","Преподаватель")
                form.Pick("state","Этап работы",stages)
                Tick("Указать срок",form["hasDate"]=="true") { form["hasDate"]=it.toString() }
                if(form["hasDate"]=="true") form.Date(label="Сдать до")
                form.Input("comment","Комментарий")
                FlowRow {
                    Do("Добавить",!saving && (task!=null || form["title"].isNotBlank())) {
                        val stage=form["state"]
                        val note=form.note(module.id,task?.title ?: form["title"]).change(
                            "task" to task?.id?.toString().orEmpty(),"subject" to (task?.subject ?: form["subject"]),
                            "date" to form["date"].takeIf { form["hasDate"]=="true" }.orEmpty(),
                            "done" to (stage=="Принято").toString(),"history" to "$today · $stage "+form["comment"])
                        saving=true
                        perform {
                            try {
                                book.put(note)
                                selected=note.id
                                mode=section(stage)
                                filter["state"]="Все"
                                adding=false
                            } finally { saving=false }
                        }
                    }
                    Go("Отмена") { if(!saving) adding=false }
                }
            }
            return
        }

        val focused=mine.firstOrNull { it.id==selected }
        if(focused!=null) {
            Go("К списку работ") { selected="" }
            DebtDetail(focused,lesson) { state ->
                mode=section(state)
                filter["state"]="Все"
            }
            return
        }

        val debts=mine.filter { subject.isBlank() || it["subject"].equals(subject,true) }
        val assignments=tasks.ordered("due",true).filter { enabled("tasks") && it.id.toString() !in tracked &&
            (subject.isBlank() || it.subject.equals(subject,true)) }
        val toSubmit=debts.count { section(it["state"])==sections.first() }+assignments.size
        val waiting=debts.count { it["state"]=="Жду проверки" }
        val accepted=debts.count { it["state"]=="Принято" }
        DayHero(icon,subject.ifBlank { "Долги и пересдачи" },
            when {
                toSubmit>0 -> "Нужно сдать · $toSubmit"
                waiting>0 -> "Работы на проверке"
                else -> "Нет работ к сдаче"
            },
            if(lesson!=null && subject.isNotBlank()) lesson.date.relativeTo(today) else "") {
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                DayBadge("На проверке · $waiting")
                DayBadge("Принято · $accepted")
            }
            Do("Добавить работу") { start() }
        }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            sections.zip(listOf("К сдаче","На проверке","Принято")).forEach { (state,label) ->
                FilterChip(mode==state,{ mode=state;filter["state"]="Все" },{ Text(label) })
            }
        }
        if(subject.isNotBlank()) FlowRow {
            Go("Все предметы") { subject="" }
            if(enabled("materials")) Go("Материалы") { link("materials",lesson?.reference ?: "subject/$subject") }
            if(lesson!=null) Go("Расписание дня") { nav.push(ScheduleDayKey(lesson.date.toString())) }
        }
        if(mode==sections.first()) {
            filter.Pick("state","Этап",listOf("Все","Выполнить","Исправить","Защитить"))
        }
        val rows=debts.filter { section(it["state"])==mode && (stageFilter=="Все" || it["state"]==stageFilter) }
            .sortedWith(compareBy<Note> { it["date"].isoDay()==null }.thenBy { it["date"] }.thenByDescending { it.updated })
        rows.forEach { note -> key(note.id) {
            BoxCard(note.title,note["subject"]) {
                DebtStatus(note)
                Go("Открыть работу") { selected=note.id }
            }
        } }
        if(mode==sections.first() && stageFilter=="Все" && assignments.isNotEmpty()) {
            Text("Задания без пересдачи",style=MaterialTheme.typography.titleLarge)
            assignments.forEach { task ->
                BoxCard(task.title,listOf(task.subject,task.due?.displayDate(today).orEmpty()).filter(String::isNotBlank).joinToString(" · ")) {
                    if(task.notes.isNotBlank()) Text(task.notes.take(240))
                    Go("Вести этапы сдачи") { start(task) }
                }
            }
        } else if(rows.isEmpty()) Text("В этой подборке пока нет работ.")
        Go("Правила пересдачи") { guide("exams-retake") }
    }

    @Composable private fun Workspace.DebtDetail(note:Note,lesson:LessonRef?,saved:(String)->Unit) {
        val task=tasks.firstOrNull { it.id.toString()==note["task"] }
        val teacher=note["teacher"]
        val next=weeks.flatMap { it.lessons }.filter { it.date>=today.toString() && teacher.isNotBlank() &&
            it.teacher.contains(teacher,true) && (it.subgroup==null || profile.subgroup==0 || it.subgroup==profile.subgroup) }
            .minWithOrNull(compareBy({ it.date },{ it.number }))
        val form=draft("state" to note["state"],"date" to note["date"].ifBlank { today.toString() },
            "hasDate" to note["date"].isNotBlank().toString())
        var saving by remember { mutableStateOf(false) }
        DayHero(icon,note["subject"].ifBlank { "Работа" },task?.title ?: note.title,teacher) {
            DebtStatus(note)
        }
        if(task?.done==true) Text("Связанное задание закрыто. Статус сдачи работы отмечается отдельно.")
        if(next!=null) Go("Следующая пара с преподавателем · "+next.date.displayDate(today)) {
            nav.push(ScheduleDayKey(next.date))
        }
        if(enabled("materials") && note["subject"].isNotBlank()) Go("Материалы по работе") {
            link("materials",lesson?.takeIf { it.subject==note["subject"] }?.reference ?: "subject/"+note["subject"])
        }
        BoxCard("Следующий шаг") {
            form.Pick("state","Этап",stages)
            Tick("Указать срок",form["hasDate"]=="true") { form["hasDate"]=it.toString() }
            if(form["hasDate"]=="true") form.Date(label="Сдать до")
            form.Input("comment","Комментарий")
            PickFile("Прикрепить версию") { form["version"]=it.id;form["file"]=it.name }
            if(form["file"].isNotBlank()) Text(form["file"])
            Do("Записать этап",!saving) {
                val state=form["state"]
                val versions=(note["versions"].lines()+form["version"]).filter(String::isNotBlank).distinct()
                val changed=note.change("state" to state,"date" to form["date"].takeIf { form["hasDate"]=="true" }.orEmpty(),
                    "done" to (state=="Принято").toString(),"history" to (note["history"]+"\n$today · $state "+form["comment"]).trim(),
                    "versions" to versions.joinToString("\n"))
                saving=true
                perform {
                    try { book.put(changed);form.clear();saved(state) }
                    finally { saving=false }
                }
            }
        }
        Fold("История и версии") {
            if(note["history"].isNotBlank()) Text(note["history"])
            note["versions"].lines().filter(String::isNotBlank).forEachIndexed { i,id -> OpenFile(id,"Версия "+(i+1)) }
            Delete(note)
        }
    }

    @Composable private fun Workspace.DebtStatus(note:Note) {
        val date=note["date"].isoDay()
        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            DayBadge(note["state"].ifBlank { "Выполнить" })
            if(section(note["state"])==sections.first()) {
                val colors=MaterialTheme.colorScheme
                if(date==null) DayBadge("Без срока")
                else if(date<today) DayBadge("Просрочено · "+date.relativeTo(today),colors.errorContainer,colors.onErrorContainer)
                else DayBadge("Сдать · "+date.relativeTo(today))
            }
        }
    }
}
