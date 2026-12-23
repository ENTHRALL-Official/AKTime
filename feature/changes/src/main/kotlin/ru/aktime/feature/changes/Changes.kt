package ru.aktime.feature.changes

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.designsystem.DayBadge
import ru.aktime.core.designsystem.DayHero
import ru.aktime.core.model.*
import ru.aktime.core.navigation.*
import ru.aktime.core.preferences.*
import ru.aktime.core.study.*

private val kinds=listOf("Все","Аудитория","Преподаватель","Перенос","Отмена","Добавление")
private val depth=NumberOption("changes.days","История в днях",30,listOf(7,14,30,90,180))
private val type=Choice("changes.kind","Показывать","Все",*kinds.map { it to it }.toTypedArray())
val checkAt=NumberOption("changes.check","Дополнительная проверка с",7,(0..23).toList())
private val checkedAt=DateTimeFormatter.ofPattern("dd.MM · HH:mm").withZone(ZoneId.of("Europe/Moscow"))

object Feature : StudyModule("changes","Замены",Art.drawable.ic_refresh,
    "Изменения в расписании вашей группы","Моя неделя","schedule",listOf(depth,type,checkAt)) {
    @Composable override fun Workspace.Page() {
        val fromLink=key.ref.isoDay()
        val form=draft("date" to (fromLink ?: today).toString(),"kind" to profile[type])
        var section by rememberSaveable { mutableStateOf(if(fromLink==null) "Ближайшие" else "День") }
        val day=form.day()
        val weeks=if(section=="День") listOf(day.monday()) else listOf(today.monday(),today.monday().plusWeeks(1))
        val checks=records("checked").filter { it.title.isoDay() in weeks }
        val last=checks.maxOfOrNull { it.updated }
        val cutoff=now.atZone(ZoneId.of("Europe/Moscow")).minusDays(profile[depth].toLong()).toInstant().toEpochMilli()
        val inSection=mine.filter { note ->
            note.updated>=cutoff && when(section) {
                "День" -> day.toString() in setOf(note["date"],note["oldDate"],note["newDate"])
                "История" -> note["date"].isoDay()?.let { it<today }==true
                else -> note["date"].isoDay()?.let { it>=today }==true
            }
        }
        val visible=inSection.filter { form["kind"]=="Все" || it["kind"]==form["kind"] }
        var refreshing by remember { mutableStateOf(false) }
        var result by rememberSaveable(section,day.toString()) { mutableStateOf("") }
        val title=when {
            visible.isNotEmpty() -> "Изменений · "+visible.size
            inSection.isNotEmpty() -> "По этому фильтру пусто"
            section=="История" -> "История пока пуста"
            checks.none { it["compared"]=="true" } -> "Ждём первое сравнение"
            checks.count { it["compared"]=="true" }<weeks.size -> "В проверенной неделе без изменений"
            else -> "Изменений нет"
        }
        DayHero(icon,if(section=="День") day.relativeTo(today) else "Замены",title,
            last?.let { "Последняя проверка "+checkedAt.format(Instant.ofEpochMilli(it)) }
                ?: inSection.maxOfOrNull { it.updated }?.let { "Последнее изменение "+checkedAt.format(Instant.ofEpochMilli(it)) }
                ?: "Первая загрузка сохраняет расписание для сравнения.") {
            if(section!="История") Do(if(refreshing) "Проверяем…" else "Проверить расписание",!refreshing && profile.group.isNotBlank()) {
                refreshing=true
                perform {
                    try {
                        result=if(repo.refresh(profile.group,weeks,true)) "Расписание обновлено"
                            else "Загрузились не все данные. Показаны сохранённые изменения."
                    } finally { refreshing=false }
                }
            }
            if(result.isNotBlank()) Text(result)
        }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf("Ближайшие","День","История").forEach { label ->
                FilterChip(section==label,{ section=label },{ Text(label) })
            }
        }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            if(section=="День") form.Date(label="День")
            form.Pick("kind","Тип",kinds)
        }
        if(section=="День") FlowRow {
            Go("Расписание дня") { nav.push(ScheduleDayKey(day.toString())) }
            if(enabled("planner")) Go("План недели") { link("planner",day.toString()) }
        }
        val byDay=visible.groupBy { it["date"] }.toSortedMap()
        val dateGroups=if(section=="История") byDay.entries.reversed() else byDay.entries.toList()
        dateGroups.forEach { (date,items) ->
            if(section!="День") Text(date.displayDate(today),style=MaterialTheme.typography.titleLarge)
            items.sortedWith(compareBy<Note> { it["newSlot"].ifBlank { it["oldSlot"] }.toIntOrNull() ?: 99 }
                .thenByDescending { it.updated }).forEach { note -> key(note.id) {
                val target=note["newDate"].ifBlank { date }
                val category=note["kind"].ifBlank { "Изменение" }
                val room=slots(target.isoDay() ?: day).orEmpty().firstOrNull { it.number.toString()==note["newSlot"] }
                    ?.courses?.firstOrNull { it.title==note["subject"] }?.variants
                    ?.firstOrNull { it.room.isNotBlank() && (note["subgroup"].isBlank() || it.subgroup.toString()==note["subgroup"]) }?.room
                BoxCard(note["subject"].ifBlank { note.title.substringAfter(" · ") },
                    note["subgroup"].takeIf(String::isNotBlank)?.let { "Подгруппа $it" }.orEmpty()) {
                    val colors=MaterialTheme.colorScheme
                    if(category=="Отмена") DayBadge(category,colors.errorContainer,colors.onErrorContainer)
                    else DayBadge(category)
                    if(note["before"].isNotBlank()) ChangeValue("Было",note["before"],false)
                    if(note["after"].isNotBlank()) ChangeValue("Стало",note["after"],true)
                    FlowRow {
                        Go("Расписание") { nav.push(ScheduleDayKey(target)) }
                        if(enabled("commute") && category!="Отмена") Go(if(room==null) "Дорога" else "Кабинет $room") {
                            link("commute",target,room.orEmpty())
                        }
                        if(enabled("planner")) Go("План недели") { link("planner",target) }
                    }
                }
            } }
        }
        if(section!="История") Fold("Статус по неделям") {
            weeks.forEach { week ->
                val mark=checks.firstOrNull { it.title==week.toString() }
                val state=when {
                    mark==null -> "Ещё не загружена"
                    mark["compared"]=="true" -> "Сравнение выполнено"
                    else -> "Сохранена для следующего сравнения"
                }
                Text(week.relativeTo(today)+" · "+state)
            }
        }
        Go("Графики АКТ") { nav.push(GuideKey("schedule")) }
    }
}

@Composable private fun ChangeValue(label:String,value:String,current:Boolean) {
    val colors=MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.small,
        color=if(current) colors.secondaryContainer else colors.surfaceContainer) {
        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text(label,style=MaterialTheme.typography.labelMedium,color=colors.onSurfaceVariant)
            Text(value,style=MaterialTheme.typography.bodyMedium)
        }
    }
}
