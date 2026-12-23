package ru.aktime.feature.budget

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
val basis=Choice("budget.basis","Дни","study","study" to "Учебные","all" to "Календарные")
val kinds=listOf("Поступление","Расход","Платёж","Резерв","Транспорт","Питание","Печать")
fun kopecks(raw:String):Long? {
    if(!Regex("""[0-9]{1,10}([.,][0-9]{1,2})?""").matches(raw.trim())) return null
    return raw.trim().replace(',','.').toBigDecimal().movePointRight(2).longValueExact().takeIf { it>0 }
}
fun balance(entries:List<Note>)=entries.sumOf { it["amount"].toLong()*(if(it.title==kinds.first()) 1 else -1) }
fun rubles(value:Long)=java.math.BigDecimal.valueOf(value,2).toPlainString().replace('.',',')+" ₽"
object Feature : StudyModule("budget","До стипендии",Art.drawable.ic_tune,
    "Резерв и учебные дни","Студенческая жизнь","support",listOf(basis)) {
    @Composable override fun Workspace.Page() {
        val endSetting=records("budgetPeriod").firstOrNull()
        val f=draft("date" to ((endSetting?.get("date")?.isoDay() ?: today.plusDays(14)).toString()),"kind" to kinds.first(),"day" to today.toString())
        val dates=today.through(f.day(),367)
        val unknown=dates.filter { slots(it)==null }
        val study=dates.filter { !slots(it).isNullOrEmpty() && endSetting?.get(it.toString())!="1" }
        val days=if(profile[basis]=="study") study.size else dates.size
        val wallet=remember(mine,today,f.day()) { mine.spending(today,f.day()) }
        val balance=wallet.available
        val spent=mine.filter { it["date"]==today.toString() && it.title !in listOf(kinds.first(),"Резерв") }.sumOf { it["amount"].toLongOrNull() ?: 0L }
        val hide=profile[sensitive] || profile[Opt.privacy]
        var peek by rememberSaveable { mutableStateOf(false) }
        fun money(value:Long) = if(hide && !peek) "•••" else rubles(value)
        BoxCard("Осталось · "+money(balance),
            when {
                dates.size !in 1..366 -> "Выберите срок до года"
                unknown.isNotEmpty() && profile[basis]=="study" -> "Не все недели загружены. Итог на день пока неизвестен."
                days==0 -> "Учебных дней нет"
                balance<0 -> "Дефицит · "+money(-balance)
                else -> money(balance/days)+" в день"
            }) {
            if(hide) Go(if(peek)"Скрыть" else "Показать") {peek=!peek}
            if(mine.isNotEmpty()) {
                Text("На руках · "+money(wallet.now)+"   Дней · $days")
                if(wallet.reserved>0) Text("На платежи до выбранной даты · "+money(wallet.reserved))
                if(wallet.expected>0) Text("Ожидается · "+money(wallet.expected))
                if(wallet.expected>0 || wallet.reserved>0) Text("Прогноз к выплате · "+money(wallet.forecast))
                if(days>0 && !(profile[basis]=="study" && unknown.isNotEmpty()) && spent>(balance+spent)/days)
                    Text("Сегодня потрачено больше дневного лимита",color=MaterialTheme.colorScheme.error)
                if(!hide || peek) Fold("Расходы за неделю") {
                    val values=(6L downTo 0L).associate { offset ->
                        val d=today.minusDays(offset)
                        d to mine.filter { it["date"]==d.toString() && it.title !in listOf(kinds.first(),"Резерв") }.sumOf { it["amount"].toLongOrNull() ?: 0L }
                    }
                    val max=values.values.max().coerceAtLeast(1)
                    values.forEach { (d,v) ->
                        Text(d.relativeTo(today)+" · "+money(v))
                        LinearProgressIndicator(progress={ v.toFloat()/max },modifier=Modifier.fillMaxWidth())
                    }
                }
            } else Text("Доходы после сегодняшнего дня — только в прогнозе")
            f.Date(label="До")
            val period=endSetting ?: Note("budgetPeriod","period","Срок")
            Go("Сохранить срок") {save(period.change("date" to f["date"]))}
            if(unknown.isNotEmpty()) Go("Загрузить ближайшие недели") { perform {
                if(!repo.refresh(profile.group,unknown.map { it.monday() }.distinct().take(5))) feedback("Не все недели доступны.")
            } }
            Fold("Поездки и каникулы") {
                dates.filter { !slots(it).isNullOrEmpty() }.forEach { d ->
                    Tick(d.toString(),d in study) {save(period.change("date" to f["date"],d.toString() to if(it)"0" else "1"))}
                }
            }
        }
        BoxCard("Записать") {
            FlowRow { listOf("Расход","Питание","Транспорт","Поступление").forEach { type ->
                Go(type) { f["kind"]=type }
            } }
            f.Pick("kind","Операция",kinds)
            f.Date("day","Дата")
            f.Input("amount","Рубли",true)
            val amount=kopecks(f["amount"])
            Tick("Ежемесячно · 3 месяца",f["repeat"]=="1") { f["repeat"]=if(it)"1" else "" }
            Do("Добавить",amount!=null) {
                val count=if(f["repeat"]=="1") 3 else 1
                val day=LocalDate.parse(f["day"])
                repeat(count) { add(f["kind"],"amount" to amount.toString(),"date" to day.plusMonths(it.toLong()).toString()) }
                f["amount"]="";f["repeat"]=""
            }
        }
        if(mine.isNotEmpty()) Fold("Операции") {
            mine.forEach { n -> key(n.id) { Text(n["date"].displayDate(today)+" · "+n.title+" · "+money(n["amount"].toLongOrNull() ?: 0L));Delete(n) } }
            if(!hide || peek) ExportPdf("budget","Мой бюджет",mine.map { it["date"]+" "+it.title+" "+rubles(it["amount"].toLong()) })
        }
        Go("Меры поддержки АКТ") { nav.push(GuideKey("support")) }
    }
}
