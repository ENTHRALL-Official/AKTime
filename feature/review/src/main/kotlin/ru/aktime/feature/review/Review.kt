package ru.aktime.feature.review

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
val limit=NumberOption("review.limit","Вопросов в день",10,listOf(3,5,10,15,20,30,50))
fun interval(previous:Int,grade:Int)=when(grade) { 0->1;1->maxOf(2,previous/2);else->maxOf(4,previous*2).coerceAtMost(365) }
object Feature : StudyModule("review","Повторение",Art.drawable.ic_done_all,
    "Ответы, интервалы и пауза","Учёба","app",listOf(limit)) {
    @Composable override fun Workspace.Page() {
        val f=draft("topic" to key.ref,"title" to key.text,"filter" to "Все")
        val subjects=mine.map { it["topic"] }.filter(String::isNotBlank).distinct()
        val paused=records("reviewState").firstOrNull()
        val cram=paused?.get("cram")=="1"
        val dayCount=mine.count { it["last"]==today.toString() }
        var errors by rememberSaveable { mutableStateOf(false) }
        val mistakes=mine.filter { it["again"].isNotBlank() }
        val remaining=(profile[limit]-dayCount).coerceAtLeast(0)+mistakes.count { errors || it["again"]<=now.toString() }
        val pool=mine.filter { f["filter"]=="Все" || f["filter"]==it["topic"] }
            .filter { if(it["again"].isNotBlank()) errors || it["again"]<=now.toString()
                else !errors && it["last"]!=today.toString() && (cram || it["date"]<=today.toString()) }
            .sortedWith(compareBy<Note> { it["again"].isBlank() }.thenBy { it["date"] })
        val current=pool.firstOrNull()
        LaunchedEffect(mistakes.size) { if(mistakes.isEmpty()) errors=false }
        val next=weeks.upcoming(now,profile.subgroup,profile.shortDays,true)?.interval()
        val gap=next?.let { ChronoUnit.MINUTES.between(now,it.start) }
        BoxCard("На сегодня · ${minOf(remaining,pool.size)}",
            if(gap!=null && gap in 3..60) "В окне $gap мин · можно повторить ${minOf(remaining,pool.size,gap.toInt()/2)}" else "За день · $dayCount из ${profile[limit]}") {
            if(mistakes.isNotEmpty()) {
                Text("К повтору · ${mistakes.size}   Ближайший · ${mistakes.minOf { it["again"] }.substringAfter('T').take(5)}")
                Go(if(errors)"Все вопросы на сегодня" else "Повторить ошибки сейчас") { errors=!errors }
            }
            if(subjects.isNotEmpty()) f.Pick("filter","Тема",listOf("Все")+subjects)
            val state=paused ?: Note("reviewState","main","Сессия")
            Tick("Перед контрольной · все сроки",cram) { save(state.change("cram" to if(it)"1" else "0")) }
            if(paused?.get("pause")=="1") Do("Продолжить") { save(state.change("pause" to "0")) }
            else if(current!=null && remaining>0) key(current.id) {
                var revealed by rememberSaveable { mutableStateOf(false) }
                Text(current.title,style=MaterialTheme.typography.titleLarge)
                if(!revealed) Do("Сверить ответ") { revealed=true } else {
                    Text(current["answer"])
                    if(current["origin"]!="") if(enabled("materials")) Go("Источник") { link("materials",current["origin"]) }
                    Text("Ошибки вернутся через 10 минут или сразу по кнопке.")
                    FlowRow { listOf("Не помню","Трудно","Знаю").forEachIndexed { i,label ->
                        val step=interval(current["step"].toIntOrNull() ?: 1,i)
                        Go(if(i==0) "Не помню · 10 мин" else "$label · $step дн.") {
                            errors=false;revealed=false
                            save(current.change("again" to if(i==0) now.plusMinutes(10).withSecond(0).withNano(0).toString() else "", "step" to step.toString(),"last" to today.toString(),"date" to today.plusDays(step.toLong()).toString()))
                        }
                    } }
                }
                Go("Пауза") { save(state.change("pause" to "1")) }
            } else Text(if(mine.isEmpty()) "Добавьте первый вопрос" else "На сегодня всё")
        }
        BoxCard("Новый вопрос") {
            if(enabled("materials") || enabled("exams")) Fold("Из материалов и сессии") {
                val sources=records("materials")+records("exams")
                if(sources.isEmpty()) Text("Сначала добавьте материал или вопросы к экзамену")
                sources.forEach { m ->
                    if(m.module=="exams") m["questions"].lines().filter(String::isNotBlank).forEach { q ->
                        Go(q) { f["title"]=q;f["topic"]=m.title;f["origin"]="" }
                    } else Go(m.title) { f["title"]=m.title;f["answer"]=m["text"];f["topic"]=m["subject"];f["origin"]=m.id }
                }
            }
            f.Input("topic","Тема");f.Input("title","Вопрос");f.Input("answer","Ответ",lines=2)
            Do("Добавить",f["title"].isNotBlank() && f["answer"].isNotBlank()) { save(f.note(module.id).change("date" to today.toString()));f.clear() }
        }
        if(mine.isNotEmpty()) Fold("Все вопросы") { mine.forEach { n -> key(n.id) { Text(n.title+" · "+n["date"].displayDate(today));Delete(n) } } }
    }
}
