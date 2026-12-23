package ru.aktime.feature.catchup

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
val limit=NumberOption("catchup.limit","Пар в день",2,(1..6).toList())
object Feature : StudyModule("catchup","Догнать после пропуска",Art.drawable.ic_menu_book,
    "Даты, пробелы и восстановление","Учёба","exams",listOf(limit)) {
    @Composable override fun Workspace.Page() {
        val form=draft("from" to (key.ref.isoDay() ?: today.minusDays(2)).toString(),"until" to (key.ref.isoDay() ?: today).toString(),"limit" to profile[limit].toString())
        FlowRow { form.Date("from","С");form.Date("until","По") }
        val dates=form.day("from").through(form.day("until"),32)
        if(dates.size !in 1..31) { Text("Выберите от одного до 31 дня.");return }
        val missing=dates.filter { slots(it)==null }.map { it.monday() }.distinct()
        if(missing.isNotEmpty()) {
            Text("Недель без данных · ${missing.size}. В плане только загруженные пары.")
            Go("Загрузить недели") { perform { if(!repo.refresh(profile.group,missing)) feedback("Проверьте сеть и повторите.") } }
        }
        val lessons=dates.flatMap { d -> slots(d).orEmpty().flatMap { s -> s.courses.map { s to it.title } } }.distinct().filter { key.text.isBlank() || it.second==key.text }
        val urgent=tasks.filter { enabled("tasks") && !it.done && (it.priority || (it.due ?: "~")<=today.plusDays(2).toString()) && it.subject in lessons.map { l -> l.second } }.ordered("due",true)
        fun record(slot:Slot,subject:String):Note {
            val id="${profile.group}/${slot.date}/${slot.number}/$subject"
            return mine.firstOrNull { it.id==id } ?: Note(module.id,id,subject,mapOf("group" to profile.group,"date" to slot.date.toString(),"number" to slot.number.toString()))
        }
        val pendingLessons=lessons.filter { form["exclude"+it.second]!="1" && record(it.first,it.second)["done"]!="true" }
            .sortedBy { row -> urgent.indexOfFirst { it.subject==row.second }.takeIf { it>=0 } ?: Int.MAX_VALUE }
        if(lessons.isNotEmpty()) BoxCard(if(pendingLessons.isEmpty()) "Всё разобрано" else "Сегодня догнать","Осталось · ${pendingLessons.size}") {
            urgent.forEach { t -> Text(listOfNotNull(t.due?.displayDate(today),t.title).joinToString(" · "),color=MaterialTheme.colorScheme.primary) }
            pendingLessons.take(form.number("limit",1).coerceIn(1,6)).forEach { (s,name) -> Text("$name · "+s.date.relativeTo(today)) }
            pendingLessons.groupBy { it.first.date }.filterValues { it.size>1 }.forEach { (day,items) ->
                Go("Разобрался · "+day.relativeTo(today)+" · ${items.size}") {
                    perform { items.forEach { (s,name) -> book.put(record(s,name).change("done" to "true")) } }
                }
            }
        }
        records("debts").filter { n -> n["subject"] in lessons.map { it.second } && n["state"]!="Принято" }
            .forEach { n -> Go(n.title+" · "+n["state"]) { link("debts",n.id) } }
        val active=pendingLessons+lessons.filter { form["exclude"+it.second]!="1" && record(it.first,it.second)["done"]=="true" }
        Fold("План восстановления") {
            form.Input("limit","Пар в день",true)
            lessons.map { it.second }.distinct().forEach { subject -> Tick(subject,form["exclude"+subject]!="1") { form["exclude"+subject]=if(it) "" else "1" } }
        }
        if(lessons.isEmpty()) Text("Выберите даты с занятиями. Само расписание не подтверждает, что пара состоялась.")
        val unknown=mutableListOf<String>()
        var pending=0
        active.forEach { (slot,subject) ->
            val n=record(slot,subject)
            val id=n.id
            val materials=records("materials").filter { it["subject"]==subject && it["date"]==slot.date.toString() && it["number"].ifBlank { it["slot"] }.let { p -> p.isBlank() || p==slot.number.toString() } }
            val done=n["done"]=="true"
            val date=today.plusDays((pending/form.number("limit",1).coerceIn(1,6)).toLong())
            if(!done) pending++
            if(materials.isEmpty() && !done) unknown+="$subject · ${slot.date}"
            key(id) {
                BoxCard(subject,"${slot.date} · № ${slot.number} · "+if(done) "Готово" else "Повторить $date") {
                    if(materials.isEmpty()) Text("Уточните тему и домашнюю работу")
                    materials.forEach { m -> Go(m.title) { link("materials",m.id) } }
                    Tick("Занятие состоялось",n["held"]=="true") { save(n.change("held" to it.toString())) }
                    Tick("Разобрался",done) { save(n.change("done" to it.toString())) }
                    if(enabled("review")) Go("Повторить") { link("review",subject,materials.firstOrNull()?.get("text").orEmpty()) }
                }
            }
        }
        val request=draft("text" to ("Привет! Подскажи, пожалуйста, темы и задания за эти пары\n"+unknown.distinct().joinToString("\n")))
        if(unknown.isNotEmpty()) Fold("Спросить одногруппника") {
            request.Input("text","Личное сообщение",lines=3)
            CopyText(request["text"])
        }
    }
}
