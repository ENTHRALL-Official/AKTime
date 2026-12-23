package ru.aktime.feature.today

import java.time.Duration
import java.time.LocalDateTime
import ru.aktime.core.model.*

internal enum class Phase { OFFLINE, FREE, BEFORE, CLASS, BREAK, AFTER, UNTIMED }

internal data class DayDigest(
    val phase: Phase,
    val slots: List<Slot>,
    val done: Int,
    val lessons: Int,
    val minutes: Int,
    val longestBreak: Int,
    val hasUnknown: Boolean
)

internal fun digest(week: Week?, now: LocalDateTime, subgroup: Int, short: Boolean): DayDigest {
    val day = now.toLocalDate()
    val slots = week?.slots(day, subgroup, short).orEmpty()
    val bells = slots.mapNotNull { it.bell }
    val done = slots.count { it.finished(now) }
    val phase = when {
        week == null -> Phase.OFFLINE
        slots.isEmpty() -> Phase.FREE
        slots.any { it.current(now) } -> Phase.CLASS
        done == slots.size -> Phase.AFTER
        bells.isEmpty() || bells.last().end <= now.toLocalTime() -> Phase.UNTIMED
        done == 0 -> Phase.BEFORE
        else -> Phase.BREAK
    }
    val duration = bells.sumOf { Duration.between(it.start,it.end).toMinutes().toInt() }
    val pause = slots.zipWithNext().maxOfOrNull { (a,b) ->
        val end = a.bell?.end
        val start = b.bell?.start
        if (end != null && start != null) Duration.between(end,start).toMinutes().toInt() else 0
    } ?: 0
    return DayDigest(phase, slots, done, slots.count { it.number != 0 }, duration, pause, bells.size < slots.size)
}

internal fun minutesLabel(total: Int): String = when {
    total < 60 -> "$total мин"
    total % 60 == 0 -> "${total / 60} ч"
    else -> "${total / 60} ч ${total % 60} мин"
}
