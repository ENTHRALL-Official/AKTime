package ru.aktime.feature.support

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
val states=listOf("Собираю документы","Готово","Подано","Уточнить","Есть ответ")
fun year(day:LocalDate)=if(day.monthValue<9) day.year-1 else day.year
object Feature : StudyModule("support","Стипендии и поддержка",Art.drawable.ic_check_circle,
    "Комплект и срок заявки","Студенческая жизнь","support") {
    @Composable override fun Workspace.Page() {
        val cards=answers.filter { it.topicId=="support" }
        if(cards.isEmpty()) Go("Открыть меры поддержки") { nav.push(GuideKey("support")) }
        if(mine.isNotEmpty()) BoxCard("Мои отметки","Личный список. Заявление в колледж не отправлено.") {
            mine.forEach { saved ->
                cards.firstOrNull { it.id==saved.id }?.let { answer ->
                    Text(saved.title+" · "+saved["state"],style=MaterialTheme.typography.titleMedium)
                    val index=answer.steps.indices.firstOrNull { saved["step/"+(answer.actionIds.getOrNull(it) ?: answer.steps[it])]!="1" }
                    Text(index?.let { answer.steps[it] } ?: "Все шаги отмечены")
                }
            }
        }
        val visible=cards.sortedByDescending { a -> mine.any { it.id==a.id && it["star"]=="1" } }
        visible.forEach { a -> key(a.id) {
            val record=mine.find { it.id==a.id }
            val n=record ?: Note(module.id,a.id,a.title,mapOf("version" to a.version,"year" to year(today).toString(),"state" to states.first()))
            val f=draft("state" to n["state"])
            BoxCard(a.title,a.sourceTitle+" · "+a.checked.displayDate(today)) {
                    Fold("Условия") { Text(a.answer) }
                if(a.needsReview(today) || n["version"]!=a.version || n["year"]!=year(today).toString())
                    Text("Перепроверьте срок, размер и документы в новой редакции. Сумма не подтверждена.")
                if(a.contact.isNotBlank()) Text(a.contact)
                Go("Основание · "+a.section) { guide(a.id) }
                Tick("В избранном",n["star"]=="1") {save(n.change("star" to if(it)"1" else "0"))}
                Fold("Моя заявка · "+n["state"],record!=null) {
                    val steps=a.steps.mapIndexed { index,step -> step to ("step/"+(a.actionIds.getOrNull(index) ?: step)) }
                    Text("Готово · ${steps.count { n[it.second]=="1" }} из ${steps.size}")
                    steps.forEach { (step,id) -> Tick(step,n[id]=="1") { save(n.change(id to if(it)"1" else "0")) } }
                    f.Pick("state","Статус",states)
                    Do("Записать в журнал") {
                        save(n.change("state" to f["state"],"history" to n["history"]+"\n$today · "+f["state"]))
                    }
                    if(n["history"]!="") Text(n["history"])
                    if(!a.needsReview(today) && record!=null) Go("Проверил условия") {
                        save(n.change("version" to a.version,"year" to year(today).toString()))
                    }
                    Text("Решение принимает колледж. Не добавляйте личные документы.")
                    if(record!=null) Delete(n)
                }
            }
        } }
    }
}
