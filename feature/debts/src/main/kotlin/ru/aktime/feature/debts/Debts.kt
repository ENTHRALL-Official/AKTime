package ru.aktime.feature.debts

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
val stages=listOf("Выполнить","Исправить","Жду проверки","Защитить","Принято")
val initial=Choice("debts.start","Начальный фильтр","Все",*(listOf("Все")+stages).map { it to it }.toTypedArray())
object Feature : StudyModule("debts","Долги и пересдачи",Art.drawable.ic_task_alt,
    "Версии и этапы сдачи","Учёба","exams",listOf(initial)) {
    @Composable override fun Workspace.Page() {
        val initialTask=tasks.find { it.id.toString()==key.text }
        var create by rememberSaveable { mutableStateOf(mine.isEmpty() || initialTask!=null) }
        val f=draft("task" to (initialTask?.let { "${it.id} · ${it.title}" } ?: ""),"date" to today.toString(),"state" to stages.first(),"filter" to profile[initial])
        val linked=tasks.associateBy { "${it.id} · ${it.title}" }
        Go("Правила пересдачи") { guide("exams-retake") }
        f.Pick("filter","Статус",listOf("Все")+stages)
        if(!create) Do("Добавить работу") { create=true }
        else BoxCard("Добавить работу") {
            f.Pick("task","Связать с заданием",listOf("Без связи")+linked.keys)
            val task=linked[f["task"]]
            if(task==null) { f.Input("title","Работа");f.Input("subject","Предмет") }
            f.Input("teacher","Преподаватель")
            f.Date(label="Уточнить")
            f.Input("comment","Комментарий")
            Do("Добавить",task!=null || f["title"].isNotBlank()) {
                save(f.note(module.id,task?.title ?: f["title"]).change("task" to task?.id?.toString().orEmpty(),
                    "subject" to (task?.subject ?: f["subject"]),"history" to "$today · Выполнить "+f["comment"]))
                f.clear()
                create=false
            }
            Go("Отмена") { create=false }
        }
        val groups=listOf("Просрочено","Сдать на неделе","Жду проверки","Позже","Принято")
        fun stage(n:Note)=when {
            n["state"]=="Принято" -> 4
            n["state"]=="Жду проверки" -> 2
            n["date"]<today.toString() -> 0
            n["date"]<=today.plusDays(7).toString() -> 1
            else -> 3
        }
        val rows=mine.filter { f["filter"]=="Все" || it["state"]==f["filter"] }.sortedWith(compareBy<Note> { stage(it) }.thenBy { it["date"] })
        rows.forEachIndexed { i,n -> key(n.id) {
            if(i==0 || stage(n)!=stage(rows[i-1])) Text(groups[stage(n)],style=MaterialTheme.typography.titleLarge)
            val task=tasks.find { it.id.toString()==n["task"] }
            val who=n["teacher"]
            val whenNext=weeks.flatMap { it.lessons }.filter { it.date>=today.toString() && who.isNotBlank() &&
                it.teacher.contains(who,true) && (it.subgroup==null || profile.subgroup==0 || it.subgroup==profile.subgroup) }.minByOrNull { it.date }
            Fold(listOf(task?.title ?: n.title, task?.subject ?: n["subject"], n["date"].displayDate(today), n["state"],who).filter(String::isNotBlank).joinToString(" · "),start=n.id==key.ref || mine.size==1) {
                if(whenNext!=null) Text("Можно спросить после пары ${whenNext.date} № ${whenNext.number}. Время консультации уточните отдельно.")
                if(task?.done==true) Text("Задание завершено. Статус работы меняется вручную.")
                val d=draft("state" to n["state"],"date" to n["date"])
                d.Pick("state","Следующий этап",stages)
                d.Date()
                d.Input("comment","Комментарий")
                PickFile("Прикрепить версию") { d["version"]=it.id;d["file"]=it.name }
                if(d["file"].isNotEmpty()) Text(d["file"])
                Do("Записать этап") {
                    save(n.change("state" to d["state"],"date" to d["date"],"done" to (d["state"]=="Принято").toString(),
                        "history" to n["history"]+"\n$today · "+d["state"]+" "+d["comment"],
                        "versions" to (n["versions"]+"\n"+d["version"]).trim()))
                    d.clear()
                }
                Fold("История") {
                    Text(n["history"])
                    n["versions"].lines().filter(String::isNotBlank).forEachIndexed { i,id -> OpenFile(id,"Версия ${i+1}") }
                    Delete(n)
                }
            }
        } }
    }
}
