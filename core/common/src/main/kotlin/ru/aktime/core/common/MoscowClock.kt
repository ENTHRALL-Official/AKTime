package ru.aktime.core.common

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toJavaLocalDateTime
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import ru.aktime.core.model.CollegeClock

object MoscowClock : CollegeClock {
    private val zone = TimeZone.of("Europe/Moscow")
    override fun now() = Clock.System.now().toLocalDateTime(zone).toJavaLocalDateTime()
    override val minutes = flow {
        while (true) {
            val now = now()
            emit(now)
            delay(60_000L - now.second * 1000L - now.nano / 1_000_000L)
        }
    }
}
