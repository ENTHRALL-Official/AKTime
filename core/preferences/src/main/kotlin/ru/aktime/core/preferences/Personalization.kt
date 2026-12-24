package ru.aktime.core.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.*
import java.io.IOException
import java.time.DayOfWeek

val Context.akPreferences by preferencesDataStore(name = "aktime")

private val groupKey = stringPreferencesKey("student.group")
private val nameKey = stringPreferencesKey("student.name")
private val subgroupKey = intPreferencesKey("student.subgroup")
private val shortKey = stringSetPreferencesKey("student.short")
private val lastKey = stringPreferencesKey("schedule.last")
private val weekdayLabelKeys = DayOfWeek.entries.associateWith { stringPreferencesKey("schedule.weekdayLabel.${it.value}") }

const val WEEKDAY_LABEL_LIMIT = 30

fun String.limitWeekdayLabel(): String =
    if (codePointCount(0, length) <= WEEKDAY_LABEL_LIMIT) this
    else substring(0, offsetByCodePoints(0, WEEKDAY_LABEL_LIMIT))

private fun MutablePreferences.writeWeekdayLabel(key: Preferences.Key<String>, label: String) {
    if (label.isEmpty()) remove(key) else this[key] = label.limitWeekdayLabel()
}

data class Profile(private val data: Preferences = emptyPreferences()) {
    val group get() = data[groupKey].orEmpty()
    val name get() = data[nameKey].orEmpty()
    val subgroup get() = data[subgroupKey] ?: 0
    val shortDays get() = data[shortKey].orEmpty()
    val last get() = data[lastKey] ?: "today"
    fun weekdayLabel(day: DayOfWeek): String? = data[weekdayLabelKeys.getValue(day)]
    operator fun <T : Any> get(option: Option<T>): T = data[option.key] ?: option.default
    fun hasSaved(option: Option<*>): Boolean = option.key in data
    fun <T> sorted(items: List<T>, order: Order, id: (T) -> String): List<T> {
        val keys = get(order).split(",")
        return items.sortedBy { item -> keys.indexOf(id(item)).takeIf { it >= 0 } ?: Int.MAX_VALUE }
    }
}

class Personalization(private val store: DataStore<Preferences>) {
    val flow = store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map(::Profile).distinctUntilChanged()

    suspend fun exportSettings():Map<String,List<String>> = store.data.first().asMap().entries.associate { (key,v) ->
        key.name to if(v is Set<*>) v.filterIsInstance<String>() else listOf(v.toString())
    }
    suspend fun importSettings(data:Map<String,List<String>>,options:List<Option<*>>) {
        store.edit { target ->
            val group=data[groupKey.name]?.singleOrNull().orEmpty()
            if(group.isNotBlank()) {
                target[groupKey]=group
                target[nameKey]=data[nameKey.name]?.singleOrNull() ?: group
                target[subgroupKey]=data[subgroupKey.name]?.singleOrNull()?.toIntOrNull()?.coerceIn(0,2) ?: 0
            }
            target[shortKey]=data[shortKey.name].orEmpty().filter { runCatching { java.time.LocalDate.parse(it) }.isSuccess }.toSet()
            target.remove(lastKey)
            data[lastKey.name]?.singleOrNull()?.takeIf { it in setOf("today","tomorrow","month") }?.let { target[lastKey]=it }
            weekdayLabelKeys.values.forEach { key ->
                target.writeWeekdayLabel(key, data[key.name]?.singleOrNull().orEmpty())
            }
            (options+Opt.pins).distinctBy { it.id }.forEach { option ->
                target.remove(option.key)
                val items=data[option.id] ?: return@forEach
                val value=items.singleOrNull()
                when(option) {
                    is Flag -> value?.toBooleanStrictOrNull()?.let { target[option.key]=it }
                    is Hidden -> target[option.key]=items.toSet()
                    is Order -> if(value!=null) target[option.key]=value
                    is Choice -> if(value!=null && (option==Opt.start || option.items.any { it.first==value })) target[option.key]=value
                    is NumberOption -> value?.toIntOrNull()?.takeIf { it in option.values }?.let { target[option.key]=it }
                }
            }
        }
    }
    suspend fun choose(group: String, name: String, subgroup: Int) {
        store.edit { it[groupKey] = group; it[nameKey] = name; it[subgroupKey] = subgroup }
    }
    suspend fun subgroup(index: Int) { store.edit { it[subgroupKey] = index } }
    suspend fun toggleShort(date: String) {
        store.edit {
            val days = it[shortKey].orEmpty()
            it[shortKey] = if (date in days) days - date else days + date
        }
    }
    suspend fun moduleEnabled(id: String, enabled: Boolean) {
        store.edit { data ->
            val hidden = data[Opt.hidden.key].orEmpty()
            data[Opt.hidden.key] = if (enabled) hidden - id else hidden + id
            if (!enabled && data[Opt.start.key] == id) data.remove(Opt.start.key)
        }
    }
    suspend fun configure(hidden: Set<String>, pins: String, start: String, widgets: Set<String>? = null, order: String? = null) {
        store.edit {
            it[Opt.hidden.key] = hidden
            it[Opt.pins.key] = pins
            it[Opt.start.key] = start
            if (widgets != null) it[Opt.widgets.key] = widgets
            if (order != null) it[Opt.tabs.key] = order
        }
    }
    suspend fun last(mode: String) { store.edit { it[lastKey] = mode } }
    suspend fun setWeekdayLabel(day: DayOfWeek, label: String) {
        store.edit { it.writeWeekdayLabel(weekdayLabelKeys.getValue(day), label) }
    }
    suspend fun <T : Any> set(option: Option<T>, value: T) {
        store.edit {
            it[option.key] = value
            if ((option == Opt.hidden && it[Opt.start.key] in it[Opt.hidden.key].orEmpty()) ||
                (option == Opt.catalogTab && it[Opt.catalogTab.key] == false && it[Opt.start.key] == "catalog")) {
                it.remove(Opt.start.key)
            }
            if (option == Opt.accent) it[Opt.dynamic.key] = false
        }
    }
    suspend fun reset(options: Collection<Option<*>>) {
        store.edit { data ->
            options.forEach { data.remove(it.key) }
            if (Opt.tabs in options) data.remove(Opt.pins.key)
            if (Opt.mode in options) data.remove(lastKey)
        }
    }
}
