package ru.aktime.feature.widgets

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import org.koin.core.context.GlobalContext
import ru.aktime.core.common.MoscowClock
import ru.aktime.core.model.ScheduleRepository
import ru.aktime.core.model.monday
import ru.aktime.core.model.onDate
import ru.aktime.core.preferences.Personalization
import ru.aktime.core.preferences.Profile
import ru.aktime.core.preferences.Opt
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

private const val ACTION_PIN = "ru.aktime.widget.PIN"
private const val ACTION_CLOCK = "ru.aktime.widget.CLOCK"
private const val EXTRA_SETTINGS = "settings"
private const val FETCH_WORK = "schedule-widgets-fetch"

object ScheduleWidgets {
    internal val changes = MutableStateFlow(0)
    private val zone = ZoneId.of("Europe/Moscow")
    private val renderLock = Any()

    private fun component(context: Context, day: WidgetDay) = ComponentName(context, when (day) {
        WidgetDay.TODAY -> ScheduleWidgetProvider::class.java
        WidgetDay.TOMORROW -> TomorrowScheduleWidgetProvider::class.java
    })

    internal fun ids(context: Context): IntArray {
        val manager = AppWidgetManager.getInstance(context)
        return WidgetDay.entries.flatMap { manager.getAppWidgetIds(component(context, it)).asList() }.toIntArray()
    }
    private fun store(context: Context) = context.getSharedPreferences("schedule_widgets", Context.MODE_PRIVATE)

    internal fun settings(context: Context, id: Int): WidgetSettings {
        val provider = AppWidgetManager.getInstance(context).getAppWidgetInfo(id)?.provider
        val day = if (provider == component(context, WidgetDay.TOMORROW)) WidgetDay.TOMORROW else WidgetDay.TODAY
        return WidgetSettings.decode(store(context).getString(id.toString(), null), day)
    }

    internal fun save(
        context: Context, id: Int, settings: WidgetSettings, day: DayContent? = null, profile: Profile = Profile(),
    ) {
        if (id !in ids(context)) return
        val refresh = synchronized(renderLock) {
            val previous = this.settings(context, id)
            store(context).edit { putString(id.toString(), settings.encode()) }
            if (day != null) {
                updateWidget(context, AppWidgetManager.getInstance(context), id, settings, day, profile)
            }
            day == null || previous.day != settings.day || previous.highlight != settings.highlight
        }
        changes.update { it + 1 }
        if (refresh) enqueue(context)
    }

    internal fun removed(context: Context, ids: IntArray) {
        store(context).edit { ids.forEach { remove(it.toString()) } }
        changed(context)
    }

    internal fun restore(context: Context, old: IntArray, new: IntArray) {
        val preferences = store(context)
        val entries = old.zip(new).map { (before, after) -> after to preferences.getString(before.toString(), null) }
        preferences.edit {
            old.forEach { remove(it.toString()) }
            entries.forEach { (after, value) -> if (value != null) putString(after.toString(), value) }
        }
        changed(context)
    }

    internal fun pin(context: Context, settings: WidgetSettings): Boolean {
        val manager = AppWidgetManager.getInstance(context)
        if (!manager.isRequestPinAppWidgetSupported) return false
        val provider = component(context, settings.day)
        val callback = Intent(ACTION_PIN).setComponent(provider)
            .setData("aktime-widget://pin/${UUID.randomUUID()}".toUri())
            .putExtra(EXTRA_SETTINGS, settings.encode())
        val flags = PendingIntent.FLAG_ONE_SHOT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val result = PendingIntent.getBroadcast(context, 0, callback, flags)
        return manager.requestPinAppWidget(provider, null, result).also { requested ->
            if (!requested) result.cancel()
        }
    }

    internal fun changed(context: Context) {
        changes.update { it + 1 }
        enqueue(context)
    }

    fun enqueue(context: Context) {
        val request = OneTimeWorkRequestBuilder<ScheduleWidgetWorker>().build()
        WorkManager.getInstance(context).enqueueUniqueWork("schedule-widgets-render",
            ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    fun onConfigurationChanged(context: Context) {
        if (ids(context).isNotEmpty()) enqueue(context)
    }

    // In-process changes are delivered by Room; launcher and clock events cover a stopped app.
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun observe(context: Context, preferences: Personalization, repository: ScheduleRepository) {
        val selection = preferences.flow.distinctUntilChanged { previous, current ->
            previous.group == current.group && previous.subgroup == current.subgroup &&
                previous.shortDays == current.shortDays && previous[Opt.accent] == current[Opt.accent] &&
                previous[Opt.dynamic] == current[Opt.dynamic]
        }
        val date = MoscowClock.minutes.map { it.toLocalDate() }.distinctUntilChanged()
        combine(selection, date) { profile, today -> profile to today }
            .flatMapLatest { (profile, today) ->
                if (profile.group.isBlank()) flowOf(Unit)
                else repository.weeks(profile.group, today, today.plusDays(1)).map { Unit }
            }.collect { if (ids(context).isNotEmpty()) enqueue(context) }
    }

    internal suspend fun render(context: Context, profile: Profile, repository: ScheduleRepository) {
        val manager = AppWidgetManager.getInstance(context)
        val active = ids(context)
        val alarm = context.getSystemService(AlarmManager::class.java)
        val tick = PendingIntent.getBroadcast(context, 0,
            Intent(context, ScheduleWidgetProvider::class.java).setAction(ACTION_CLOCK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (active.isEmpty()) {
            alarm.cancel(tick)
            WorkManager.getInstance(context).cancelUniqueWork(FETCH_WORK)
            return
        }
        val now = MoscowClock.now()
        val today = now.toLocalDate()
        val weeks = if (profile.group.isEmpty()) emptyList()
            else repository.weeks(profile.group, today, today.plusDays(1)).first()
        val dayContents = WidgetDay.entries.associateWith { mode ->
            val day = today.plusDays(mode.offset)
            widgetDay(day, now, weeks.onDate(day), profile.subgroup, day.toString() in profile.shortDays,
                profile.group.isNotEmpty())
        }
        val highlights = mutableListOf<DayContent>()
        var missing = false
        active.forEach { id ->
            synchronized(renderLock) {
                val settings = settings(context, id)
                val day = dayContents.getValue(settings.day)
                missing = missing || day.state == DayState.MISSING
                if (settings.highlight) highlights += day
                updateWidget(context, manager, id, settings, day, profile)
            }
        }
        val next = nextWidgetUpdate(now, highlights).atZone(zone).toInstant().toEpochMilli()
        alarm.set(AlarmManager.RTC, next, tick)
        if (missing) {
            val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            WorkManager.getInstance(context).enqueueUniqueWork(FETCH_WORK, ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<ScheduleWidgetFetchWorker>().setConstraints(online).build())
        }
    }

    private fun updateWidget(
        context: Context, manager: AppWidgetManager, id: Int, settings: WidgetSettings, day: DayContent, profile: Profile,
    ) {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            action = Intent.ACTION_VIEW
            data = Uri.Builder().scheme("aktime").authority("schedule").appendPath(day.date.toString()).build()
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        } ?: return
        val open = PendingIntent.getActivity(context, id, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.updateAppWidget(id, sizedWidget(context, manager, id, settings, day, open, profile))
    }
}

open class ScheduleWidgetProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_CLOCK -> ScheduleWidgets.enqueue(context)
            ACTION_PIN -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    ScheduleWidgets.save(context, id, WidgetSettings.decode(intent.getStringExtra(EXTRA_SETTINGS)))
                }
            }
            else -> super.onReceive(context, intent)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        ScheduleWidgets.changed(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        ScheduleWidgets.enqueue(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) = ScheduleWidgets.removed(context, appWidgetIds)

    override fun onRestored(context: Context, oldWidgetIds: IntArray, newWidgetIds: IntArray) =
        ScheduleWidgets.restore(context, oldWidgetIds, newWidgetIds)
}

class TomorrowScheduleWidgetProvider : ScheduleWidgetProvider()

class ScheduleWidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val koin = GlobalContext.get()
        ScheduleWidgets.render(applicationContext, koin.get<Personalization>().flow.first(), koin.get())
        return Result.success()
    }
}

class ScheduleWidgetFetchWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val koin = GlobalContext.get()
        val repository = koin.get<ScheduleRepository>()
        val profile = koin.get<Personalization>().flow.first()
        val active = ScheduleWidgets.ids(applicationContext)
        if (profile.group.isBlank() || active.isEmpty()) return Result.success()
        val today = MoscowClock.now().toLocalDate()
        val dates: List<LocalDate> = active.map {
            today.plusDays(ScheduleWidgets.settings(applicationContext, it).day.offset)
        }.distinct()
        val weeks = repository.weeks(profile.group, dates.min(), dates.max()).first()
        val missing = dates.filter { weeks.onDate(it) == null }.map { it.monday() }.distinct()
        if (missing.isNotEmpty() && !repository.refresh(profile.group, missing)) return Result.retry()
        ScheduleWidgets.enqueue(applicationContext)
        return Result.success()
    }
}

class AndroidWidgetController(private val context: Context) : ru.aktime.core.navigation.WidgetController {
    private fun WidgetSettings.toInfo(id: Int) = ru.aktime.core.navigation.HomeScreenWidgetInfo(
        widgetId = id, day = day.name, theme = theme.name, accent = accent.name,
        opacity = opacity, highlight = highlight, teacher = teacher, endTime = endTime
    )

    private fun WidgetSettings.applyPatch(patch: ru.aktime.core.navigation.HomeScreenWidgetPatch): WidgetSettings = copy(
        day = patch.day?.let { name -> WidgetDay.entries.firstOrNull { it.name.equals(name, true) } } ?: day,
        theme = patch.theme?.let { name -> WidgetTheme.entries.firstOrNull { it.name.equals(name, true) } } ?: theme,
        accent = patch.accent?.let { name -> WidgetAccent.entries.firstOrNull { it.name.equals(name, true) } } ?: accent,
        opacity = patch.opacity?.coerceIn(65, 100) ?: opacity,
        highlight = patch.highlight ?: highlight,
        teacher = patch.teacher ?: teacher,
        endTime = patch.endTime ?: endTime
    )

    override fun listWidgets(): List<ru.aktime.core.navigation.HomeScreenWidgetInfo> =
        ScheduleWidgets.ids(context).sorted().map { id -> ScheduleWidgets.settings(context, id).toInfo(id) }

    override fun updateWidget(widgetId: Int, patch: ru.aktime.core.navigation.HomeScreenWidgetPatch): Boolean {
        if (widgetId !in ScheduleWidgets.ids(context)) return false
        val updated = ScheduleWidgets.settings(context, widgetId).applyPatch(patch)
        ScheduleWidgets.save(context, widgetId, updated)
        return true
    }

    override fun requestPinWidget(day: String, patch: ru.aktime.core.navigation.HomeScreenWidgetPatch): Boolean {
        val targetDay = WidgetDay.entries.firstOrNull { it.name.equals(day, true) } ?: WidgetDay.TODAY
        val settings = WidgetSettings(day = targetDay).applyPatch(patch.copy(day = targetDay.name))
        return ScheduleWidgets.pin(context, settings)
    }
}
