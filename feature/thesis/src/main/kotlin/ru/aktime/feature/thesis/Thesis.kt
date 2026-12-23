package ru.aktime.feature.thesis

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.aktime.core.designsystem.DayBadge
import ru.aktime.core.designsystem.DayHero
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.files.*
import ru.aktime.core.model.*
import ru.aktime.core.navigation.PortfolioSource
import ru.aktime.core.preferences.NumberOption
import ru.aktime.core.study.*

val duration=NumberOption("thesis.minutes","Доклад, мин",7,(3..15).toList())
val checklist=listOf("Тема утверждена","План согласован","Текст проверен","Источники оформлены","Презентация готова","Защита")
private val projectKinds=listOf("Курсовая работа","Курсовой проект","Дипломный проект")

fun compare(old:String,next:String):String {
    val before=old.lines().toSet()
    val after=next.lines().toSet()
    return ((before-after).map { "− $it" }+(after-before).map { "+ $it" }).joinToString("\n").ifBlank { "Текст совпадает" }
}

private fun Note.versionFile()=this["file"].ifBlank { id }
private fun Note.versionTime()=this["created"].toLongOrNull() ?: updated

object Feature : StudyModule("thesis","Курсовая и диплом",Art.drawable.ic_school,
    "Этапы проекта, версии, защита и портфолио","Проекты и работа","projects",listOf(duration)) {
    @Composable override fun Workspace.Page() {
        var selected by rememberSaveable { mutableStateOf(key.ref) }
        val project=mine.firstOrNull { it.id==selected } ?: mine.firstOrNull()
        var pane by rememberSaveable(project?.id) { mutableStateOf("Этапы") }
        var editing by rememberSaveable { mutableStateOf(false) }
        val form=draft("kind" to projectKinds.first(),"date" to today.toString())
        LaunchedEffect(editing,pane,project?.id) { scroll.scrollTo(0) }

        if(editing) {
            var saving by remember { mutableStateOf(false) }
            BackHandler(enabled=!saving) { editing=false }
            DayHero(icon,"Курсовая и диплом",if(form["id"].isBlank()) "Новая тема" else "Изменить проект")
            BoxCard("О проекте") {
                form.Input("title","Тема")
                form.Pick("kind","Вид",projectKinds)
                form.Input("goal","Цель проекта",lines=2)
                FlowRow {
                    Do(if(form["id"].isBlank()) "Создать" else "Сохранить проект",!saving && form["title"].isNotBlank()) {
                        val note=form.note(module.id)
                        saving=true
                        perform {
                            try { book.put(note);selected=note.id;editing=false }
                            finally { saving=false }
                        }
                    }
                    Go("Отмена") { if(!saving) editing=false }
                }
            }
            return
        }

        if(project==null) {
            DayHero(icon,"Учебный проект","Курсовая и диплом","Заведите тему, чтобы следить за этапами и готовиться к защите.") {
                Do("Новая тема") { form.clear();editing=true }
            }
            Go("Шаблоны АКТ") { guide("projects-paper") }
            return
        }

        val versions=records("versions").filter { it["parent"]==project.id }.sortedBy { it.versionTime() }
        val comments=records("comments").filter { it["parent"]==project.id }
        val done=checklist.count { project[it]=="1" }
        val openComments=comments.count { it["done"]!="true" }
        val source=PortfolioSource("thesis",project.id)
        DayHero(icon,project["kind"].ifBlank { "Учебный проект" },project.title,project["goal"]) {
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                DayBadge("Этапы · $done из "+checklist.size)
                DayBadge("Замечания · $openComments")
            }
            LinearProgressIndicator(progress={ done.toFloat()/checklist.size },modifier=Modifier.fillMaxWidth())
            FlowRow {
                if(enabled("career")) Do(if(records("career").any { it["portfolioSource"]==source.reference }) "Открыть пример в портфолио" else "Добавить в портфолио") {
                    nav.push(source.key)
                }
                Go("Изменить проект") { form.load(project);editing=true }
            }
        }
        if(mine.size>1) Fold("Другие проекты") {
            mine.filterNot { it.id==project.id }.forEach { note -> Go(note.title) { selected=note.id } }
        }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(3.dp)) {
            listOf("Этапы","Текст","Версии","Защита").forEach { label -> FilterChip(pane==label,{ pane=label },{ Text(label) }) }
        }
        key(project.id) {
            when(pane) {
                "Этапы" -> Milestones(project)
                "Текст" -> ProjectText(project)
                "Версии" -> Revisions(project,versions,comments)
                else -> {
                    BoxCard("Подготовка к защите","Проверьте презентацию и проговорите доклад с таймером.") {
                        PickFile("Презентация") { save(project.change("slides" to it.id)) }
                        if(project["slides"].isNotBlank()) OpenFile(project["slides"],"Открыть презентацию")
                        Timer(project.id,profile[duration])
                    }
                    Fold("Управление проектом") { Delete(project) }
                }
            }
        }
        Go("Новая тема") { form.clear();editing=true }
    }
}

@Composable private fun Workspace.Milestones(project:Note) {
    val next=checklist.firstOrNull { project[it]!="1" }
    BoxCard("Готовность",next?.let { "Следующий этап · $it" } ?: "Все этапы отмечены") {
        checklist.forEach { step -> Tick(step,project[step]=="1") { save(project.change(step to if(it)"1" else "0")) } }
    }
    val fields=draft("date" to (project["date"].isoDay() ?: today).toString(),"meeting" to project["meeting"])
    val meeting=project["meeting"]
    if(meeting.isNotBlank()) BoxCard("Встреча с руководителем",project["date"].displayDate(today)) { Text(meeting) }
    Fold("Запланировать встречу") {
        fields.Date(label="Встреча")
        fields.Input("meeting","Что обсудить",lines=2)
        Do("Сохранить встречу") { save(project.change("date" to fields["date"],"meeting" to fields["meeting"])) }
    }
}

@Composable private fun Workspace.ProjectText(project:Note) {
    val form=draft("text" to project["text"],"sources" to project["sources"])
    BoxCard("Черновик проекта","Текст и библиография сохраняются внутри проекта.") {
        form.Input("text","Текст работы",lines=4)
        form.Input("sources","Библиография",lines=2)
        Do("Сохранить текст") { save(project.change("text" to form["text"],"sources" to form["sources"])) }
        FileAction("Бланк АКТ") { guide(if(project["kind"]=="Курсовая работа") "projects-paper" else "projects-project") }
        ExportPaper("project",Paper(project.title,listOf(project["kind"],form["text"],form["sources"])),word=true)
    }
}

@Composable private fun Workspace.Revisions(project:Note,versions:List<Note>,comments:List<Note>) {
    val context=LocalContext.current
    val form=draft("filter" to "Все")
    var openOnly by rememberSaveable { mutableStateOf(true) }
    val labels=versions.mapIndexed { i,n -> "${i+1} · ${n.title}" }
    BoxCard("Файлы проекта",versions.lastOrNull()?.let { "Текущая версия · "+it.title } ?: "Добавьте первую версию работы.") {
        PickFile("Новая версия") { file -> perform {
            val body=try { readText(context,file.id) }
            catch(e:CancellationException) { throw e }
            catch(_:Exception) { "" }
            val created=System.currentTimeMillis()
            book.put(Note("versions",UUID.randomUUID().toString(),file.name,mapOf("parent" to project.id,
                "file" to file.id,"text" to body,"created" to created.toString()),updated=created))
        } }
        versions.lastOrNull()?.let { OpenFile(it.versionFile(),"Открыть текущую версию") }
        if(versions.isNotEmpty()) Fold("Все версии · "+versions.size) {
            versions.asReversed().forEach { note -> key(note.id) {
                OpenFile(note.versionFile(),labels[versions.indexOf(note)])
                if(note["text"].isBlank()) ExtractText(note.versionFile()) { body ->
                    save(note.change("text" to body,"created" to note.versionTime().toString()))
                }
            } }
        }
        if(versions.size>1) Fold("Сравнить последние версии") {
            val before=versions[versions.lastIndex-1]["text"]
            val after=versions.last()["text"]
            if(before.isNotBlank() && after.isNotBlank()) {
                val diff by produceState("Сравнение…",before,after) { value=withContext(Dispatchers.Default) { compare(before,after) } }
                Text(diff)
            } else Text("Распознайте текст обеих версий в списке файлов.")
        }
    }

    BoxCard("Замечания") {
        Fold("Добавить замечание",comments.isEmpty()) {
            if(labels.isNotEmpty()) form.Pick("version","Исходная версия",listOf("Последняя")+labels)
            form.Input("section","Раздел")
            form.Input("comment","Что исправить")
            Do("Записать замечание",form["comment"].isNotBlank()) {
                val version=versions.getOrNull(labels.indexOf(form["version"])) ?: versions.lastOrNull()
                val title=listOf(form["section"],form["comment"]).filter(String::isNotBlank).joinToString(" · ")
                add(title,"parent" to project.id,"section" to form["section"],"version" to version?.id.orEmpty(),target="comments")
                form["comment"]=""
            }
        }
        if(comments.isNotEmpty()) {
            Tick("Только неисправленные",openOnly) { openOnly=it }
            if(labels.isNotEmpty()) form.Pick("filter","Версия",listOf("Все")+labels)
            val filter=versions.getOrNull(labels.indexOf(form["filter"]))?.id
            comments.filter { (!openOnly || it["done"]!="true") && (filter==null || it["version"]==filter) }.forEach { comment ->
                key(comment.id) { Correction(comment,versions) }
            }
        }
    }
}

@Composable private fun Workspace.Correction(comment:Note,versions:List<Note>) {
    val options=versions.mapIndexed { index,version -> "${index+1} · ${version.title}" to version }.toMap()
    val savedVersion=options.entries.firstOrNull { it.value.id==comment["fixedIn"] }?.key.orEmpty()
    val form=draft("corrected" to savedVersion)
    if(comment["done"]=="true") {
        Text(comment.title+" · исправлено"+savedVersion.takeIf(String::isNotBlank)?.let { " в версии $it" }.orEmpty())
        Go("Снова открыть замечание") {
            save(comment.change("done" to "false","fixedIn" to ""))
            form.clear()
        }
    } else Fold(comment.title) {
        versions.firstOrNull { it.id==comment["version"] }?.let { OpenFile(it.versionFile(),"Открыть исходную версию") }
        val noVersion="Без файла"
        if(options.isNotEmpty()) form.Pick("corrected","Исправлено в версии",options.keys.toList()+noVersion)
        Do("Отметить исправленным",options.isEmpty() || form["corrected"] in options || form["corrected"]==noVersion) {
            save(comment.change("done" to "true","fixedIn" to options[form["corrected"]]?.id.orEmpty()))
        }
    }
}
