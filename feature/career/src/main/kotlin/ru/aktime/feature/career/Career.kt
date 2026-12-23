package ru.aktime.feature.career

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
fun matches(requirement:String,skills:String)=skills.split(',').map { it.trim() }.any {
    it.isNotEmpty() && Regex("(?<![а-яa-z0-9])"+Regex.escape(it)+"(?![а-яa-z0-9])",RegexOption.IGNORE_CASE).containsMatchIn(requirement)
}
fun resume(entries:List<Note>)=entries.filter { it["public"]=="1" }.flatMap {
    listOf(it.title,it["problem"],it["role"],it["skills"],it["result"]).filter(String::isNotBlank)
}
object Feature : StudyModule("career","Первая работа",Art.drawable.ic_event_available,
    "Навыки и экспорт резюме","Проекты и работа","work") {
    @Composable override fun Workspace.Page() {
        val f=draft("title" to key.ref,"role" to "","result" to "","skills" to "")
        val jobs=records("jobs")
        val active=jobs.firstOrNull { it["active"]=="1" } ?: jobs.firstOrNull()
        val target=active?.title.orEmpty()
        BoxCard("Пример работы") {
            Fold("Из практики и проектов",mine.isEmpty()) {
                val projects=records("practice")+records("thesis")+records("materials")
                if(projects.isEmpty()) Text("Можно описать лабораторную работу вручную")
                projects.forEach { p -> Go(p.title) { f["title"]=p.title } }
            }
            f.Input("title","Название для показа")
            f.Input("problem","Какая была задача?")
            f.Input("role","Что сделали сами?")
            f.Input("skills","Навыки через запятую")
            f.Input("result","Что получилось? Без закрытых данных",lines=2)
            Do("В портфолио",f["title"].isNotBlank() && f["skills"].isNotBlank()) {
                add(f["title"],"problem" to f["problem"],"role" to f["role"],"skills" to f["skills"],"result" to f["result"],id=f["id"].ifBlank { java.util.UUID.randomUUID().toString() });f.clear()
            }
        }
        BoxCard(target.ifBlank { "Кем хотите работать?" }) {
            Fold("Вакансии и работодатели",active==null) {
                f.Input("job","Должность")
                f.Input("company","Работодатель")
                f.Input("text","Вакансия и навыки через запятую",lines=3)
                answers.filter { it.topicId=="work" }.forEach { a ->
                    Go(a.title) { guide(a.id) }
                    if(a.id in listOf("work-vacancies","work-employers")) Go("Сохранить источник · "+a.title) {
                        add(a.title,"source" to a.id,target="jobs",id=a.id)
                    }
                }
                Do("Сохранить вакансию",f["job"].isNotBlank()) {
                    jobs.forEach { save(it.change("active" to "0")) }
                    add(f["job"],"company" to f["company"],"text" to f["text"],"active" to "1",target="jobs")
                    f["job"]="";f["text"]="";f["company"]=""
                }
                jobs.forEach { j -> key(j.id) {
                    Go(j.title+" "+j["company"]) {
                        if(j["source"]!="") guide(j["source"])
                        else jobs.forEach { save(it.change("active" to if(it==j)"1" else "0")) }
                    }
                    Delete(j)
                } }
            }
        }
        mine.forEach { n -> key(n.id) {
            BoxCard(n.title,n["role"]+" · "+n["result"]) {
                Text((if(n["role"].isNotBlank() && n["result"].isNotBlank()) "Есть пример · " else "Добавьте вклад и результат · ")+n["skills"])
                Go("Дополнить пример") { f.load(n);feedback("Измените пример в начале страницы") }
                Tick("Разрешено показать в резюме",n["public"]=="1") { save(n.change("public" to if(it)"1" else "0")) }
                Delete(n)
            }
        } }
        if(active!=null) {
            if(active["source"].isEmpty()) Fold("Отклик · "+active["stage"].ifEmpty { "Планирую" }) {
                listOf("Планирую","Отправил","Собеседование","Предложение","Отказ").forEach { status ->
                    Go(status) { save(active.change("stage" to status)) }
                }
            }
            val requirements=active["text"].split(',', '\n',';').map { it.trim() }.filter(String::isNotEmpty).distinct()
            requirements.forEach { requirement ->
                val matching=mine.filter { n -> n["role"].isNotBlank() && n["result"].isNotBlank() && matches(requirement,n["skills"]) }
                if(matching.isEmpty()) {
                    Text("Изучить · $requirement")
                    if(enabled("tasks")) Go("Добавить в план") { perform { book.importTask("career/"+active.id+"/"+requirement,Assignment(title="Изучить · $requirement")) } }
                } else Text(requirement+" · "+matching.joinToString { it.title })
            }
        }
        val pdf=resume(mine)
        if(pdf.isNotEmpty()) BoxCard("Предпросмотр",target) {
            pdf.forEach { Text(it) }
            ExportPdf("resume",target.ifBlank { "Портфолио" },pdf)
        }
    }
}
