package ru.aktime.core.study

import java.time.*
import java.time.temporal.ChronoUnit
import ru.aktime.core.model.*
import ru.aktime.core.preferences.NumberOption

data class Window(val start:LocalDateTime,val end:LocalDateTime) {
    val minutes get()=ChronoUnit.MINUTES.between(start,end).toInt().coerceAtLeast(0)
    fun intersects(other:Window) = start<other.end && end>other.start
    fun expand(before:Int,after:Int=before) = Window(start.minusMinutes(before.toLong()),end.plusMinutes(after.toLong()))
    override fun toString() = "$start – "+(if(end.toLocalDate()==start.toLocalDate()) end.toLocalTime() else end)
        .toString().replace('T',' ')
}

fun Window.gaps(events:List<Window>,minSize:Int=1):List<Window> {
    var cursor=start
    val result=mutableListOf<Window>()
    for(event in events.filter { intersects(it) }.sortedBy { it.start }) {
        val free=Window(cursor,event.start)
        if(free.minutes>=minSize) result+=free
        cursor=maxOf(cursor,event.end)
    }
    return result+listOf(Window(cursor,end)).filter { it.minutes>=minSize }
}

fun Slot.interval():Window?=bell?.let { Window(date.atTime(it.start),date.atTime(it.end)) }
fun Note.interval():Window?=runCatching {
    val day=LocalDate.parse(this["date"])
    val start=day.atTime(LocalTime.parse(this["start"]))
    val end=day.atTime(LocalTime.parse(this["end"]))
    Window(start,if(end>start) end else end.plusDays(1))
}.getOrNull()

val shiftRest=NumberOption("shifts.rest","После смены, мин",60,listOf(30,60,90,120,480))

fun Note.shiftCommitment(rest:Int):Window? {
    val travel=minutes("travel")
    return interval()?.expand(travel,travel+rest)
}

fun Workspace.busy(date:LocalDate,travel:Int=0,excludingPlanId:String?=null):List<Window> =
    slots(date).orEmpty().mapNotNull { it.interval()?.expand(travel) }+
        constraints("shifts").mapNotNull { it.shiftCommitment(profile[shiftRest]) }+
        constraints("planner").filterNot { it.id==excludingPlanId }.mapNotNull { it.interval() }

data class Allocation(val slots:List<Window>,val missing:Int)
fun allocate(minutes:Int,windows:List<Window>,split:Boolean,buffer:Int):Allocation {
    var left=minutes
    val result=mutableListOf<Window>()
    windows.forEach { gap ->
        val available=gap.minutes-buffer
        if(left>0 && available>0 && (split || available>=left)) {
            val used=minOf(left,available)
            result+=Window(gap.start,gap.start.plusMinutes(used.toLong()))
            left-=used
        }
    }
    return Allocation(result,left)
}

fun Note.minutes(key:String,default:Int=0)=this[key].toIntOrNull()?.coerceIn(0,1440) ?: default
fun LocalDate.through(until:LocalDate,limit:Int=366)=generateSequence(this) { it.plusDays(1) }.take(limit).takeWhile { it<=until }.toList()
fun validTime(value:String)=runCatching { LocalTime.parse(value) }.isSuccess
fun String.isoDay()=runCatching { LocalDate.parse(this) }.getOrNull()

fun Window.conflictHint(lesson:Window, travel:Int):String? {
    val blocked=lesson.expand(travel)
    if(!intersects(blocked))return null
    val earlier=ChronoUnit.MINUTES.between(blocked.start,end)
    val later=ChronoUnit.MINUTES.between(start,blocked.end)
    val day=start.toLocalDate()
    fun stamp(t:LocalDateTime)=if(t.toLocalDate()==day) t.toLocalTime().toString() else t.toString().replace('T',' ')
    val before="Закончить до ${stamp(blocked.start)} · на $earlier мин раньше"
    val after="Начать с ${stamp(blocked.end)} · на $later мин позже"
    return when {
        start>=blocked.start && end<=blocked.end -> "Смена внутри пары с дорогой. Перенесите за пределы ${stamp(blocked.start)} – ${stamp(blocked.end)}"
        start>=blocked.start -> after
        end<=blocked.end -> before
        else -> "$before или $after"
    }
}
fun Workspace.freeMinutes(day:LocalDate):Int? {
    val timetable=slots(day) ?: return null
    if (timetable.any { it.bell==null }) return null
    return Window(maxOf(now,day.atTime(9,0)),day.atTime(21,0))
        .gaps(busy(day,constraints("commute").activeRoute()?.minutes("minutes") ?: 0),30).sumOf { it.minutes }
}
fun spreadQuestions(count:Int,capacity:List<Int>):List<Int> {
    val total=capacity.sum().coerceAtLeast(1)
    var sum=0
    var placed=0
    return capacity.map {
        sum+=it
        val target=(sum.toLong()*count/total).toInt()
        (target-placed).also { placed=target }
    }
}
