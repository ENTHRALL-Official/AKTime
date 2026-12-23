package ru.aktime.feature.career

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.dp
import java.util.UUID
import ru.aktime.core.designsystem.DayBadge
import ru.aktime.core.designsystem.DayHero
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.files.ExportPdf
import ru.aktime.core.model.*
import ru.aktime.core.navigation.*
import ru.aktime.core.study.*

fun matches(requirement:String,skills:String)=skills.split(',').map { it.trim() }.any {
    it.isNotEmpty() && Regex("(?<![а-яa-z0-9])"+Regex.escape(it)+"(?![а-яa-z0-9])",RegexOption.IGNORE_CASE).containsMatchIn(requirement)
}
fun resume(entries:List<Note>)=entries.filter { it["public"]=="1" }.flatMap {
    listOf(it.title,it["problem"],it["role"],it["skills"],it["result"]).filter(String::isNotBlank)
}

private const val origin="portfolioSource"
private val applicationStages=listOf("Планирую","Отправил","Собеседование","Предложение","Отказ")
private val sourceLabels=mapOf("thesis" to "Учебный проект","practice" to "Практика",
    "diary" to "Запись дневника","materials" to "Материал")

object Feature : StudyModule("career","Первая работа",Art.drawable.ic_event_available,
    "Примеры работ, резюме и отклики","Проекты и работа","work") {
    @Composable override fun Workspace.Page() {
        val practices=records("practice")
        val practiceById=practices.associateBy { it.id }
        val diary=records("diary").filter { it["practice"] in practiceById }
        val sources=practices+diary+records("thesis")+records("materials").latestMaterials()
        fun sourceOf(note:Note)=PortfolioSource(note.module,if(note.module=="materials") note.materialRoot() else note.id)
        fun sourceLabel(note:Note)=sourceLabels[note.module].orEmpty()
        val requested=PortfolioSource.parse(key.ref)
        val incoming=sources.firstOrNull { if(requested!=null) sourceOf(it)==requested else it.id==key.text }
        val legacyTitle=key.ref.takeIf { requested==null && !it.startsWith("portfolio/") }.orEmpty()
        val form=draft()
        var pane by rememberSaveable { mutableStateOf("Портфолио") }
        var screen by rememberSaveable { mutableStateOf("") }
        var handled by rememberSaveable { mutableStateOf(false) }
        var jobEditor by rememberSaveable { mutableStateOf(false) }

        fun edit(note:Note) {
            form.load(note)
            screen="editor"
        }

        fun import(source:Note) {
            val ref=sourceOf(source).reference
            val saved=mine.firstOrNull { it[origin]==ref }
            if(saved!=null) {
                edit(saved)
                return
            }
            form.clear()
            form["title"]=source.title
            form[origin]=ref
            form["problem"]=when(source.module) {
                "practice" -> source["type"].takeIf(String::isNotBlank)?.let { "$it практика" } ?: "Практика"
                "diary" -> "Работа на практике"
                "thesis" -> source["goal"].ifBlank { source["kind"].ifBlank { "Учебный проект" } }
                else -> source["subject"]
            }
            if(source.module=="practice") form["role"]=diary.filter { it["practice"]==source.id }
                .map { it.title }.distinct().take(5).joinToString("\n")
            screen="editor"
        }

        LaunchedEffect(incoming?.id,legacyTitle) {
            if(!handled && incoming!=null) {
                handled=true
                import(incoming)
            } else if(!handled && legacyTitle.isNotBlank()) {
                handled=true
                form["title"]=legacyTitle
                screen="editor"
            }
        }
        LaunchedEffect(screen,pane,jobEditor) { scroll.scrollTo(0) }

        if(screen=="sources") {
            BackHandler { screen="" }
            DayHero(icon,"Портфолио","Выберите работу","Подставим название и описание. Перед сохранением их можно изменить.") {
                Do("Добавить вручную") { form.clear();screen="editor" }
            }
            val linked=mine.map { it[origin] }.toSet()
            practices.forEach { practice -> key(practice.id) {
                BoxCard(practice.title,"Практика") {
                    Go(if(sourceOf(practice).reference in linked) "Открыть пример практики" else "Вся практика") { import(practice) }
                    val entries=diary.filter { it["practice"]==practice.id }
                    if(entries.isNotEmpty()) Fold("Работы из дневника · "+entries.size) {
                        entries.sortedByDescending { it["date"] }.forEach { entry ->
                            val date=entry["date"].displayDate(today)
                            Go(entry.title+date.takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty()) { import(entry) }
                        }
                    }
                }
            } }
            sources.filter { it.module=="thesis" || it.module=="materials" }.forEach { source -> key(sourceOf(source).reference) {
                BoxCard(source.title,sourceLabel(source)) {
                    Go(if(sourceOf(source).reference in linked) "Открыть пример" else "Добавить в портфолио") { import(source) }
                }
            } }
            if(sources.isEmpty()) Text("Здесь появятся ваши практики, учебные проекты и материалы.")
            Go("К портфолио") { screen="" }
            return
        }

        if(screen=="editor") {
            var saving by remember { mutableStateOf(false) }
            BackHandler(enabled=!saving) { screen="" }
            val ref=PortfolioSource.parse(form[origin])
            val source=sources.firstOrNull { sourceOf(it)==ref }
            val label=source?.let(::sourceLabel) ?: ref?.let { sourceLabels[it.module] }.orEmpty()
            val linkedSource=if(source?.module=="diary") practiceById[source["practice"]]?.title.orEmpty() else source?.title.orEmpty()
            DayHero(icon,"Портфолио",if(form["id"].isBlank()) "Новый пример работы" else "Редактировать пример",
                listOf(label,linkedSource).filter(String::isNotBlank).distinct().joinToString(" · "))
            BoxCard("О работе") {
                form.Input("title","Название для показа")
                form.Input("problem","Какая была задача?",lines=2)
                form.Input("role","Что сделали сами?",lines=2)
                form.Input("result","Что получилось?",lines=2)
                form.Input("skills","Навыки через запятую")
                Text(if(form["public"]=="1") "Этот пример включён в PDF. Проверьте текст перед экспортом."
                    else "Запись сохранится как черновик. Включить её в PDF можно из портфолио.")
                FlowRow {
                    Do("Сохранить в портфолио",!saving && form["title"].isNotBlank()) {
                        val entryId=form["id"].ifBlank { ref?.reference ?: UUID.randomUUID().toString() }
                        val entry=form.note(module.id,id=entryId)
                        saving=true
                        perform {
                            try {
                                book.put(entry)
                                pane="Портфолио"
                                screen=""
                            } finally { saving=false }
                        }
                    }
                    Go("Отмена") { if(!saving) screen="" }
                }
            }
            return
        }

        val jobs=records("jobs")
        val active=jobs.firstOrNull { it["active"]=="1" && it["source"].isBlank() }
            ?: jobs.firstOrNull { it["source"].isBlank() }
        val selected=mine.filter { it["public"]=="1" }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf("Портфолио","Вакансии","Резюме").forEach { label ->
                FilterChip(pane==label,{ pane=label;jobEditor=false },{ Text(label) })
            }
        }
        when(pane) {
            "Портфолио" -> {
                DayHero(icon,"Первая работа","Портфолио",
                    if(mine.isEmpty()) "Соберите первый пример из практики или учебного проекта."
                    else "Опишите свою задачу, вклад и результат.") {
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        DayBadge("Работ · "+mine.size)
                        DayBadge("В резюме · "+selected.size)
                    }
                    Do("Добавить работу") { screen="sources" }
                    if(requested!=null && incoming==null && !handled) Text("Исходная работа недоступна.")
                }
                mine.forEach { note -> key(note.id) {
                    val source=PortfolioSource.parse(note[origin])
                    val info=source?.let { sourceLabels[it.module] }.orEmpty()
                    BoxCard(note.title,info) {
                        DayBadge(if(note["public"]=="1") "В резюме" else "Черновик")
                        if(note["role"].isNotBlank()) Text(note["role"].take(240))
                        if(note["result"].isNotBlank()) Text(note["result"].take(240))
                        if(note["skills"].isNotBlank()) Text(note["skills"],style=MaterialTheme.typography.labelLarge)
                        if(note["role"].isBlank() || note["result"].isBlank()) Text("Добавьте свой вклад и результат.")
                        FlowRow {
                            Go("Изменить пример") { edit(note) }
                            Delete(note)
                        }
                        Tick("Разрешено показать в резюме",note["public"]=="1") {
                            save(note.change("public" to if(it)"1" else "0"))
                        }
                    }
                } }
            }
            "Резюме" -> {
                val pdf=resume(selected)
                DayHero(Art.drawable.ic_task_alt,"Первая работа","Предпросмотр PDF",
                    if(pdf.isEmpty()) "Выберите, какие работы включить в резюме." else "Включено работ · "+selected.size) {
                    if(pdf.isEmpty()) Go("К портфолио") { pane="Портфолио" }
                    else ExportPdf("resume",active?.title ?: "Портфолио",pdf)
                }
                selected.forEach { note -> key(note.id) {
                    BoxCard(note.title) {
                        listOf("Задача" to note["problem"],"Мой вклад" to note["role"],"Навыки" to note["skills"],
                            "Результат" to note["result"]).filter { it.second.isNotBlank() }.forEach { (label,value) ->
                            Text(label,style=MaterialTheme.typography.labelLarge)
                            Text(value)
                        }
                    }
                } }
            }
            else -> Vacancies(jobs,active,jobEditor,{ jobEditor=it })
        }
    }

    @Composable private fun Workspace.Vacancies(jobs:List<Note>,active:Note?,editing:Boolean,edit:(Boolean)->Unit) {
        val form=draft("stage/"+active?.id.orEmpty() to active?.get("stage").orEmpty().ifBlank { applicationStages.first() })
        if(editing) {
            BackHandler { edit(false) }
            BoxCard("Новая вакансия") {
                form.Input("job","Должность")
                form.Input("company","Работодатель")
                form.Input("text","Вакансия и навыки через запятую",lines=3)
                FlowRow {
                    Do("Сохранить вакансию",form["job"].isNotBlank()) {
                        val added=form.note("jobs",form["job"]).change("active" to "1")
                        perform {
                            book.putAll(jobs.filter { it["active"]=="1" }.map { it.change("active" to "0") }+added)
                            form.clear()
                            edit(false)
                        }
                    }
                    Go("Отмена") { edit(false) }
                }
            }
            return
        }
        DayHero(icon,"Первая работа","Вакансии",active?.title ?: "Добавьте вакансию и сравните требования со своими работами.") {
            Do("Добавить вакансию") { form.clear();edit(true) }
        }
        if(active!=null) {
            BoxCard(active.title,active["company"]) {
                val stage=form.pickStage(active)
                Do("Обновить этап",stage!=active["stage"].ifBlank { applicationStages.first() }) { save(active.change("stage" to stage)) }
            }
            val requirements=active["text"].split(',', '\n',';').map { it.trim() }.filter(String::isNotEmpty).distinct()
            if(requirements.isNotEmpty()) Fold("Проверить навыки") {
                requirements.forEach { requirement ->
                    val matching=mine.filter { it["role"].isNotBlank() && it["result"].isNotBlank() && matches(requirement,it["skills"]) }
                    if(matching.isEmpty()) {
                        Text("Изучить · $requirement")
                        if(enabled("tasks")) Go("Добавить в план") {
                            perform { book.importTask("career/"+active.id+"/"+requirement,Assignment(title="Изучить · $requirement")) }
                        }
                    } else Text(requirement+" · "+matching.joinToString { it.title })
                }
            }
        }
        if(jobs.isNotEmpty()) Fold("Сохранённое") {
            jobs.forEach { note -> key(note.id) {
                Text(listOf(note.title,note["company"]).filter(String::isNotBlank).joinToString(" · "))
                FlowRow {
                    if(note["source"].isNotBlank()) Go("Открыть источник") { guide(note["source"]) }
                    else if(note.id!=active?.id) Go("Выбрать вакансию") { perform {
                        book.putAll(jobs.filter { it.id==note.id || it["active"]=="1" }
                            .map { it.change("active" to (if(it.id==note.id)"1" else "0")) })
                    } }
                    Delete(note)
                }
            } }
        }
        Fold("Вакансии и работодатели") {
            answers.filter { it.topicId=="work" }.forEach { answer ->
                Go(answer.title) { guide(answer.id) }
                if(answer.id in setOf("work-vacancies","work-employers") && jobs.none { it["source"]==answer.id }) {
                    Go("Сохранить источник · "+answer.title) { add(answer.title,"source" to answer.id,target="jobs",id=answer.id) }
                }
            }
        }
    }

    @Composable private fun Draft.pickStage(job:Note):String {
        val key="stage/"+job.id
        Pick(key,"Отклик",applicationStages)
        return this[key].ifBlank { job["stage"].ifBlank { applicationStages.first() } }
    }
}
