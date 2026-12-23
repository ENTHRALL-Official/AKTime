package ru.aktime.feature.thesis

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
val duration=NumberOption("thesis.minutes","Доклад, мин",7,(3..15).toList())
val checklist=listOf("Тема утверждена","План согласован","Текст проверен","Источники оформлены","Презентация готова","Защита")
fun compare(old:String,next:String):String {
    val before=old.lines().toSet()
    val after=next.lines().toSet()
    return ((before-after).map { "− $it" }+(after-before).map { "+ $it" }).joinToString("\n").ifBlank { "Текст совпадает" }
}
object Feature : StudyModule("thesis","Курсовая и диплом",Art.drawable.ic_school,
    "Правка раздела и защита","Проекты и работа","projects",listOf(duration)) {
    @Composable override fun Workspace.Page() {
        val f=draft("kind" to "Курсовая работа","date" to today.toString())
        val context=androidx.compose.ui.platform.LocalContext.current
        val next=mine.filter { it["meeting"].isNotBlank() && it["date"]>=today.toString() }.minByOrNull { it["date"] }
        if(next!=null) BoxCard("Встреча · "+next["date"].displayDate(today),next.title) { Text(next["meeting"]) }
        val comments=records("comments").filter { c -> mine.any { it.id==c["parent"] } }
        if(comments.isNotEmpty()) {
            var uncorrected by rememberSaveable { mutableStateOf(true) }
            BoxCard("Замечания · ${comments.count { it["done"]!="true" }}") {
                Tick("Только неисправленные",uncorrected) { uncorrected=it }
                val labels=records("versions").associateBy { it.title+" · "+it.id.take(6) }
                if(labels.isNotEmpty()) f.Pick("revision","Файл",listOf("Все")+labels.keys)
                comments.filter { (!uncorrected || it["done"]!="true") && (labels[f["revision"]]?.id ?: it["version"])==it["version"] }.forEach { c ->
                    val project=mine.first { it.id==c["parent"] }
                    val versions=records("versions").filter { it["parent"]==project.id }.sortedBy { it.updated }
                    Tick(project.title+" · "+c.title,c["done"]=="true") { done ->
                        save(c.change("done" to done.toString(),"fixedIn" to if(done) versions.lastOrNull()?.id.orEmpty() else ""))
                    }
                    versions.find { it.id==c["version"] }?.let { OpenFile(it.id,"Версия · "+it.title) }
                }
            }
        }
        Fold("Новая тема",mine.isEmpty()) {
            f.Input("title","Тема")
            f.Pick("kind","Вид",listOf("Курсовая работа","Курсовой проект","Дипломный проект"))
            Do("Создать",f["title"].isNotBlank()) { save(f.note(module.id));f.clear() }
        }
        mine.forEach { n -> key(n.id) {
            val d=draft("kind" to n["kind"],"text" to n["text"],"date" to n["date"],"sources" to n["sources"],"meeting" to n["meeting"])
            BoxCard(n.title,n["kind"]) {
                LinearProgressIndicator(progress={ checklist.count { n[it]=="1" }.toFloat()/checklist.size },modifier=Modifier.fillMaxWidth())
                checklist.forEach { item -> Tick(item,n[item]=="1") {save(n.change(item to if(it)"1" else "0"))} }
                val gaps=checklist.filter { n[it]!="1" }
                Text(if(gaps.isEmpty()) "Комплект отмечен" else "Осталось · ${gaps.size}")
                Fold("Руководитель и шаблон") {
                    d.Date(label="Встреча")
                    d.Input("meeting","План встречи и критерии")
                    d.Pick("kind","Шаблон",listOf("Курсовая работа","Курсовой проект","Дипломный проект"))
                    val question=if(d["kind"]=="Курсовая работа") "projects-paper" else "projects-project"
                    Go("Бланк АКТ") { guide(question) }
                    d.Input("text","Текст работы",lines=4)
                    d.Input("sources","Библиография",lines=2)
                    Do("Сохранить текст") { save(n.change("kind" to d["kind"],"date" to d["date"],"meeting" to d["meeting"],
                        "text" to d["text"],"sources" to d["sources"])) }
                    ExportPaper("project",Paper(n.title,listOf(d["kind"],d["text"],d["sources"])),word=true)
                }
                Fold("Версии и замечания") {
                    val versions=records("versions").filter { it["parent"]==n.id }.sortedBy { it.updated }
                    PickFile("Новая версия") { file -> perform {
                        val text=runCatching { readText(context,file.id) }.getOrDefault("")
                        book.put(Note("versions",file.id,file.name,mapOf("parent" to n.id,"text" to text)))
                    } }
                    versions.forEachIndexed { index,v ->
                        OpenFile(v.id,"${index+1} · ${v.title}")
                        if (v["text"].isBlank()) key(v.id) {
                            ExtractText(v.id) { text -> perform { book.put(v.change("text" to text)) } }
                        }
                    }
                    if(versions.size>1) {
                        val a=versions[versions.lastIndex-1]["text"]
                        val b=versions.last()["text"]
                        if(a.isNotBlank() && b.isNotBlank()) {
                            val diff by produceState("Сравнение…",a,b) { value=withContext(Dispatchers.Default) { compare(a,b) } }
                            Text(diff)
                        } else Text("Для сравнения откройте обе версии. Текст не распознан.")
                    }
                    val labels=versions.mapIndexed { i,v -> "${i+1} · ${v.title}" }
                    if(labels.isNotEmpty()) d.Pick("version","Версия",listOf("Последняя")+labels)
                    d.Input("section","Раздел")
                    d.Input("comment","Что исправить")
                    Do("Записать замечание",d["comment"].isNotBlank()) {
                        add(listOf(d["section"],d["comment"]).filter(String::isNotBlank).joinToString(" · "),"parent" to n.id,"section" to d["section"],"version" to (versions.getOrNull(labels.indexOf(d["version"])) ?: versions.lastOrNull())?.id.orEmpty(),target="comments")
                        d["comment"]=""
                    }
                    records("comments").filter { it["parent"]==n.id }.forEach { c ->
                        Tick(c.title.removePrefix(" · ")+" · исправлено",c["done"]=="true") {
                            save(c.change("done" to it.toString(),"fixedIn" to versions.lastOrNull()?.id.orEmpty()))
                        }
                    }
                }
                Fold("Защита") {
                    PickFile("Презентация") { save(n.change("slides" to it.id)) }
                    if(n["slides"].isNotEmpty()) OpenFile(n["slides"])
                    Timer(n.id,profile[duration])
                    if(enabled("career")) Go("В портфолио") { link("career",n.title) }
                    Delete(n)
                }
            }
        } }
    }
}
