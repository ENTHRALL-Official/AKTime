package ru.aktime.feature.contacts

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
val visit=NumberOption("contacts.visit","Минимальное окно, мин",30,listOf(15,30,45,60))
object Feature : StudyModule("contacts","Куда обратиться",Art.drawable.ic_info,
    "Маршрут обращения","Студенческая жизнь","forms",listOf(visit)) {
    @Composable override fun Workspace.Page() {
        val f=draft("date" to today.toString())
        val context=androidx.compose.ui.platform.LocalContext.current
        f.Input("query","Справка, общага, пропуск, практика…")
        val query=f["query"]
        val list by produceState(emptyList<GuideAnswer>(),answers,query,mine) {
            value=withContext(Dispatchers.Default) {
                val ids=listOf("forms-study","dorm-docs","digital-pass","practice-contact","support-social","work-contact")
                val found=if(query.isBlank()) answers.filter { a -> a.id in ids || mine.any { it.id==a.id } }
                else GuideSearch(answers).find(query).filter { it.official }
                found.sortedByDescending { a -> mine.find { it.id==a.id }?.get("star")=="1" }
            }
        }
        if(list.isEmpty()) Go("Искать в справочнике") { nav.push(GuideKey("forms")) }
        list.forEach { a -> key(a.id) {
            val n=mine.find { it.id==a.id } ?: Note(module.id,a.id,a.title)
            val plan=draft("date" to n["date"].ifBlank { today.toString() })
            BoxCard(a.title,listOf(a.contact,a.address).filter(String::isNotBlank).joinToString("\n")) {
                a.steps.firstOrNull()?.let { Text(it) }
                Go("Документы и порядок") { guide(a.id) }
                Tick("Избранное",n["star"]=="1") { save(n.change("star" to if(it)"1" else "0")) }
                if(a.phone.isNotBlank()) Go("Набрать · "+a.phone) {
                    val uri=android.net.Uri.fromParts("tel",a.phone,null)
                    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL,uri)) }
                        .onFailure { feedback("Набор недоступен на устройстве.") }
                }
                Fold("Подготовиться к визиту") {
                    Text("Часы приёма уточните у подразделения")
                plan.Date(label="Посетить")
                    val day=plan.day()
                    if(slots(day)==null) Go("Загрузить расписание") { perform {
                        if(!repo.refresh(profile.group,listOf(day))) feedback("Нет данных. Повторите позже.")
                    } } else {
                        val windows=Window(maxOf(day.atTime(9,0),now.withSecond(0).withNano(0).plusMinutes(1)),day.atTime(17,0)).gaps(busy(day),profile[visit])
                        Text(if(slots(day).orEmpty().any { it.bell==null }) "Не все часы занятий известны" else if(windows.isEmpty()) "Нет свободных окон" else "Вы свободны")
                        if(slots(day).orEmpty().none { it.bell==null }) windows.forEach { w ->
                            Go("${w.start.toLocalTime()} – ${w.end.toLocalTime()}") {
                                save(n.change("date" to day.toString(),"time" to w.start.toLocalTime().toString()))
                            }
                        }
                    }
                    if(n["time"]!="") Text("В планах · "+n["date"]+" "+n["time"])
                    a.steps.forEachIndexed { index,s ->
                        val step="step/"+(a.actionIds.getOrNull(index) ?: s)
                        Tick(s,n[step]=="1") { save(n.change(step to if(it)"1" else "0")) }
                    }
                    plan.Input("log","Результат обращения")
                    Do("Сохранить запись",plan["log"].isNotBlank()) {
                        save(n.change("history" to n["history"]+"\n$today · "+plan["log"]));plan["log"]=""
                    }
                    if(n["history"]!="") Text(n["history"])
                }
            }
        } }
    }
}
