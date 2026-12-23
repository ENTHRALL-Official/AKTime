package ru.aktime.feature.changes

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

private val depth=NumberOption("changes.days","История в днях",30,listOf(7,14,30,90,180))
private val type=Choice("changes.kind","Показывать","Все",*listOf("Все","Аудитория","Преподаватель","Перенос","Отмена","Добавление").map { it to it }.toTypedArray())
val checkAt=NumberOption("changes.check","Дополнительная проверка с",7,(0..23).toList())

object Feature : StudyModule("changes","Замены",Art.drawable.ic_refresh,
    "Смена кабинета и отмена по подгруппам","Моя неделя","schedule",listOf(depth,type,checkAt)) {
    @Composable override fun Workspace.Page() {
        val checks = records("checked").filter { it.title in setOf(today.monday().toString(),today.monday().plusWeeks(1).toString()) }
        val check=checks.maxByOrNull { it.updated }
        val compared=checks.any { it["compared"]=="true" }
        val cutoff = System.currentTimeMillis()-profile[depth]*86400000L
        val list = mine.filter { it.updated>=cutoff && (profile[type]=="Все" || it["kind"]==profile[type]) }.sortedWith(
            compareBy<Note> { it["date"]<today.toString() }
                .thenBy { if(it["date"]<today.toString()) "" else it["date"] }
                .thenBy { it["newSlot"].ifBlank { it["oldSlot"] } }.thenByDescending { it.updated })
        var failed by rememberSaveable { mutableStateOf(false) }
        var result by rememberSaveable { mutableStateOf("") }
        var refreshing by remember { mutableStateOf(false) }
        BoxCard(when {
            failed -> "Не удалось проверить"
            list.isNotEmpty() -> "Изменений · ${list.size}"
            !compared -> "Сравнивать пока не с чем"
            profile[type]!="Все" -> "По фильтру ничего нет"
            else -> "Изменений нет"
        },
            check?.let { "Последняя проверка · "+Instant.ofEpochMilli(it.updated).atZone(ZoneId.of("Europe/Moscow")).format(java.time.format.DateTimeFormatter.ofPattern("dd.MM HH:mm")) } ?: "Для сравнения нужны две загрузки недели") {
            Do(if(refreshing) "Обновляем…" else "Проверить", !refreshing) {
                refreshing=true
                perform {
                    try {
                        val ok=repo.refresh(profile.group,listOf(today.monday(),today.monday().plusWeeks(1)),true)
                        failed=!ok
                        result=if(ok) "Проверено" else "Не удалось загрузить все недели. Доступны сохранённые данные."
                    } finally { refreshing=false }
                }
            }
            if(result.isNotEmpty()) Text(result)
        }
        list.forEachIndexed { index,n ->
            if(index==0 || list[index-1]["date"]!=n["date"])
                Text(n["date"].displayDate(today),style=MaterialTheme.typography.titleLarge)
            key(n.id) {
                BoxCard(n.title, n["subgroup"].takeIf { it.isNotBlank() }?.let { "Подгруппа $it" }.orEmpty()) {
                    if(n["before"].isNotEmpty()) Text("Было · "+n["before"])
                    if(n["after"].isNotEmpty()) Text("Стало · "+n["after"],color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.titleMedium)
                    FlowRow {
                        if(enabled("commute")) Go("Выход") { link("commute",n["date"]) }
                        if(enabled("planner")) Go("План") { link("planner",n["date"]) }
                    }
                }
            }
        }
        Go("Графики АКТ") { nav.push(GuideKey("schedule")) }
    }
}
