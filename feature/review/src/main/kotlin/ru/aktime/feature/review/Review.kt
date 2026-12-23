package ru.aktime.feature.review

import androidx.compose.foundation.layout.*
import androidx.activity.compose.BackHandler
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.model.*
import ru.aktime.core.preferences.*
import ru.aktime.core.study.*

val limit=NumberOption("review.limit","Вопросов в день",10,listOf(3,5,10,15,20,30,50))
fun interval(previous:Int,grade:Int)=when(grade) { 0->1;1->maxOf(2,previous/2);else->maxOf(4,previous*2).coerceAtMost(365) }

private fun Note.retryAt():LocalDateTime? = runCatching { LocalDateTime.parse(this["again"]) }.getOrNull()

object Feature : StudyModule("review","Повторение",Art.drawable.ic_done_all,
    "Карточки и интервальное повторение","Учёба","app",listOf(limit)) {
    @Composable override fun Workspace.Page() {
        val linked=mine.firstOrNull { it.title==key.text && it["topic"]==key.ref }
        var editing by rememberSaveable { mutableStateOf(key.text.isNotBlank() && linked==null) }
        LaunchedEffect(editing) { scroll.scrollTo(0) }
        val material=records("materials").firstOrNull { it.title==key.text && it["subject"]==key.ref }
        val form=draft("topic" to key.ref,"title" to key.text,"answer" to material?.get("text").orEmpty(),
            "origin" to material?.id.orEmpty())
        val filters=draft("topic" to "Все")
        val state=records("reviewState").firstOrNull() ?: Note("reviewState","main","Сессия")
        val cram=state["cram"]=="1"
        val paused=state["pause"]=="1"
        var errors by rememberSaveable { mutableStateOf(false) }
        val dayCount=mine.count { it["last"]==today.toString() }
        val filtered=mine.filter { filters["topic"]=="Все" || it["topic"]==filters["topic"] }
        val mistakes=filtered.filter { it.retryAt()!=null }.sortedBy { it.retryAt() }
        val retries=mistakes.filter { errors || it.retryAt()?.let { at -> at<=now }==true }
        val daily=filtered.filter { it.retryAt()==null && it["last"]!=today.toString() &&
            (cram || it["date"]<=today.toString()) }.sortedBy { it["date"] }
            .take((profile[limit]-dayCount).coerceAtLeast(0))
        val queue=if(errors) retries else retries+daily
        val current=queue.firstOrNull { it.id==linked?.id } ?: queue.firstOrNull()
        LaunchedEffect(mistakes.isEmpty()) { if(mistakes.isEmpty()) errors=false }

        if(!editing) {
            val next=weeks.upcoming(now,profile.subgroup,profile.shortDays,true)?.interval()
            val gap=next?.let { ChronoUnit.MINUTES.between(now,it.start) }
            BoxCard(if(errors) "Работа над ошибками" else "Повторение на сегодня",
                "Разобрано $dayCount из "+profile[limit]+if(queue.isNotEmpty()) " · в очереди "+queue.size else "") {
                if(gap!=null && gap in 3..60 && queue.isNotEmpty()) Text("До пары $gap мин")
                when {
                    mine.isEmpty() -> {
                        Text("Добавьте вопрос с ответом или возьмите вопрос из «Сессии».")
                        Do("Добавить вопрос") { form.clear();editing=true }
                    }
                    paused -> Do("Продолжить") { save(state.change("pause" to "0")) }
                    current==null -> Text(if(mistakes.isEmpty()) "На сегодня всё" else "Следующая карточка в "+mistakes.first().retryAt()?.toLocalTime())
                }
            }

            if(current!=null && !paused) key(current.id) {
                var revealed by rememberSaveable { mutableStateOf(false) }
                var saving by remember { mutableStateOf(false) }
                BoxCard(current.title,current["topic"]) {
                    if(!revealed) Do("Сверить ответ") { revealed=true } else {
                        if(current["answer"].isNotBlank()) Text(current["answer"],style=MaterialTheme.typography.bodyLarge)
                        if(current["origin"].isNotBlank() && enabled("materials")) Go("Открыть материал") { link("materials",current["origin"]) }
                        else if(current["answer"].isBlank()) Text("Источник недоступен. Можно дописать ответ в списке вопросов.")
                        FlowRow {
                            listOf("Не помню","Трудно","Знаю").forEachIndexed { grade,label ->
                                val step=interval(current["step"].toIntOrNull() ?: 1,grade)
                                Do(if(grade==0) "$label · 10 мин" else "$label · $step дн.",!saving) {
                                    saving=true
                                    perform {
                                        try {
                                            val retry=if(grade==0) now.plusMinutes(10).withSecond(0).withNano(0).toString() else ""
                                            book.put(current.change("again" to retry,"step" to step.toString(),
                                                "last" to today.toString(),"date" to today.plusDays(step.toLong()).toString()))
                                            revealed=false
                                            if(grade==0) errors=false
                                        } finally { saving=false }
                                    }
                                }
                            }
                        }
                    }
                    Go("Пауза") { save(state.change("pause" to "1")) }
                }
            }

            if(mine.isNotEmpty()) FlowRow {
                Go("Добавить вопрос") { form.clear();editing=true }
                if(mistakes.isNotEmpty()) Go(if(errors) "Вернуться к очереди" else "Повторить ошибки сейчас") {
                    errors=!errors
                    if(paused) save(state.change("pause" to "0"))
                }
            }
            if(mine.isNotEmpty()) Fold("Темы и режим") {
                val subjects=mine.map { it["topic"] }.filter(String::isNotBlank).distinct()
                if(subjects.isNotEmpty()) filters.Pick("topic","Тема",listOf("Все")+subjects)
                Tick("Перед контрольной · все сроки",cram) { save(state.change("cram" to if(it)"1" else "0")) }
            }
            if(mine.isNotEmpty()) Fold("Все вопросы") {
                filtered.forEach { note -> key(note.id) {
                    Text(note.title+" · "+note["date"].displayDate(today))
                    FlowRow {
                        Go("Изменить") { form.load(note);editing=true }
                        Delete(note)
                    }
                } }
            }
        } else {
            val sources=records("materials")+records("exams")
            val origin=records("materials").find { it.id==form["origin"] }
            var saving by remember { mutableStateOf(false) }
            BackHandler(enabled=!saving) { editing=false }
            BoxCard(if(form["id"].isBlank()) "Новый вопрос" else "Изменить вопрос") {
                form.Input("topic","Тема")
                form.Input("title","Вопрос")
                form.Input("answer","Ответ",lines=2)
                if(origin!=null && origin["text"].isBlank()) Text("У материала нет текста. Добавьте свой ответ или открывайте источник при повторении.")
                if(sources.isNotEmpty()) Fold("Из материалов и сессии") {
                    sources.forEach { note ->
                        if(note.module=="exams") Fold(note.title) {
                            note["questions"].lines().map(String::trim).filter(String::isNotBlank).distinct().forEach { question ->
                                Go(question) {
                                    form["title"]=question
                                    form["topic"]=note.title
                                    form["origin"]=""
                                    form["answer"]=""
                                }
                            }
                        } else Go(note.title) {
                            form["title"]=note.title
                            form["answer"]=note["text"]
                            form["topic"]=note["subject"]
                            form["origin"]=note.id
                        }
                    }
                }
                FlowRow {
                    Do("Сохранить",!saving && form["title"].isNotBlank() && (form["answer"].isNotBlank() || origin!=null)) {
                        val note=form.note(module.id)
                        saving=true
                        perform {
                            try {
                                book.put(if(note["date"].isBlank()) note.change("date" to today.toString()) else note)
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
