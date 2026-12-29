package ru.aktime.core.model

import java.time.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

@Serializable
data class CatalogItem(val id: String, val name: String, val program: Boolean = false)

@Serializable
data class Lesson(
    val date: String, val number: Int, val raw: String, val subject: String,
    val subgroup: Int? = null, val teacher: String = "", val room: String = "",
    val building: String = "", val kind: String = ""
)

@Serializable
data class Week(
    val group: String, val monday: String, val number: Int, val even: Boolean,
    val period: String, val previous: String?, val next: String?, val lessons: List<Lesson>
)

@Serializable
data class Assignment(
    val id: Long = 0, val title: String, val subject: String = "",
    val notes: String = "", val due: String? = null, val done: Boolean = false,
    val priority:Boolean=false, val steps:List<String> = emptyList(), val checked:Set<Int> = emptySet(),
    val repeatWeeks:Int=0, val material:String=""
)

interface ScheduleRepository {
    val groups: Flow<List<CatalogItem>>
    val tasks: Flow<List<Assignment>>
    fun weeks(group: String, start: LocalDate, end: LocalDate): Flow<List<Week>>
    suspend fun refresh(group: String, mondays: List<LocalDate>, force: Boolean = false): Boolean
    suspend fun teacherWeek(group: String, monday: LocalDate, download: Boolean): Week? =
        weeks(group, monday, monday).first().firstOrNull()
    suspend fun refreshCatalog(): Boolean
    suspend fun save(task: Assignment)
    suspend fun saveAll(items:List<Assignment>) { items.forEach { save(it) } }
    suspend fun remove(task: Assignment)
}

interface CollegeClock {
    fun now(): LocalDateTime
    val minutes: Flow<LocalDateTime>
}

fun LocalDate.monday(): LocalDate = minusDays(dayOfWeek.value - 1L)
fun YearMonth.mondays(): List<LocalDate> = generateSequence(atDay(1).monday()) { it.plusWeeks(1) }
    .takeWhile { !it.isAfter(atEndOfMonth()) }.toList()

fun String.searchKey() = lowercase().filter(Char::isLetterOrDigit)
fun List<CatalogItem>.search(input: String): List<CatalogItem> {
    val key = input.searchKey()
    return filter { !it.program && it.name.searchKey().contains(key) }
}

fun List<Assignment>.ordered(sort: String, hideDone: Boolean): List<Assignment> {
    val byTime = compareBy<Assignment> { it.due ?: "~" }.thenByDescending { it.priority }.thenByDescending { it.id }
    return filterNot { it.done && hideDone }.sortedWith(when (sort) {
        "subject" -> compareBy<Assignment> { it.subject.lowercase() }.then(byTime)
        "created" -> compareByDescending { it.id }
        else -> byTime
    })
}

private val displayDate = java.time.format.DateTimeFormatter.ofPattern("d MMMM",java.util.Locale.forLanguageTag("ru"))
fun LocalDate.relativeTo(today:LocalDate):String = when(this) {
    today -> "Сегодня"
    today.plusDays(1) -> "Завтра"
    today.minusDays(1) -> "Вчера"
    else -> format(displayDate)+(if(year!=today.year) " $year" else "")
}
fun String.displayDate(today:LocalDate):String =
    runCatching { LocalDate.parse(this).relativeTo(today) }.getOrDefault(this)
fun List<Note>.activeRoute() = filter { it.module=="commute" }.maxWithOrNull(
    compareBy<Note> { it["active"]=="true" }.thenBy { it.updated }
)
fun List<Slot>.nextDeparture(now:LocalDateTime) = firstOrNull { slot ->
    slot.date>now.toLocalDate() || (slot.date==now.toLocalDate() &&
        (slot.bell?.start?.let { it>now.toLocalTime() } ?: true))
}
fun Slot.roomGroups():String = courses.flatMap { it.variants }.map { it.room }.filter(String::isNotBlank)
    .distinct().joinToString(" / ")
fun List<Note>.spending(today:LocalDate,end:LocalDate):Wallet {
    val actual=filter { it.module=="budget" && it["date"]<=today.toString() }
    val future=filter { it.module=="budget" && it["date"]>today.toString() && it["date"]<=end.toString() }
    fun Note.cost()=this["amount"].toLongOrNull()?.coerceAtLeast(0) ?: 0L
    fun Note.income()=title=="Поступление"
    val now=actual.sumOf { if(it.income()) it.cost() else -it.cost() }
    val booked=future.filterNot { it.income() }.sumOf { it.cost() }
    val expected=future.filter { it.income() }.sumOf { it.cost() }
    return Wallet(now,booked,expected)
}
data class Wallet(val now:Long,val reserved:Long,val expected:Long) {
    val available get()=now-reserved
    val forecast get()=available+expected
}
