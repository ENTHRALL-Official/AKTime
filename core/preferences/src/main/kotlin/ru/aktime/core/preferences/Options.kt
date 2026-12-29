package ru.aktime.core.preferences

import androidx.datastore.preferences.core.*

sealed class Option<T : Any>(val id: String, val title: String, val default: T, internal val key: Preferences.Key<T>)
class Flag(id: String, title: String, default: Boolean = true) :
    Option<Boolean>(id, title, default, booleanPreferencesKey(id))
class Choice(id: String, title: String, default: String, vararg val items: Pair<String, String>) :
    Option<String>(id, title, default, stringPreferencesKey(id))
class NumberOption(id: String, title: String, default: Int, val values: List<Int>) :
    Option<Int>(id, title, default, intPreferencesKey(id))
class Order(id: String, title: String) : Option<String>(id, title, "", stringPreferencesKey(id))
class Hidden(id: String, title: String) : Option<Set<String>>(id, title, emptySet(), stringSetPreferencesKey(id))

object Opt {
    val theme = Choice("look.theme","Тема","system","system" to "Системная","light" to "Светлая","dark" to "Тёмная")
    val preset = Choice("look.preset", "Стиль оформления", "glass",
        "classic" to "Классический", "glass" to "Жидкое стекло", "minimal" to "Минимализм", "pastel" to "Пастель")
    val dynamic = Flag("look.dynamic","Цвета обоев",false)
    val accent = Choice("look.accent","Акцент","teal","teal" to "Бирюзовый","blue" to "Синий","green" to "Зелёный","purple" to "Фиолетовый","pink" to "Розовый","orange" to "Оранжевый")
    val corner = Choice("look.corner","Скругление","normal","small" to "Небольшое","normal" to "Обычное","large" to "Большое")
    val space = Choice("look.space","Плотность","normal","compact" to "Компактная","normal" to "Обычная","wide" to "Свободная")
    val font = Choice("look.font","Размер текста","normal","small" to "Компактный","normal" to "Обычный","large" to "Увеличенный")
    val contrast = Flag("look.contrast","Повышенный контраст",false)
    val surface = Choice("look.surface","Карточки","fill","fill" to "Заливка","outline" to "Обводка","shadow" to "Мягкая тень")
    val amoled = Flag("look.amoled","Чёрный фон AMOLED",false)
    val motion = Choice("look.motion","Анимации","full","full" to "Полные","reduced" to "Минимальные","off" to "Отключены")
    val haptic = Flag("look.haptic","Виброотклик")
    val look = listOf(preset, theme, dynamic, accent, corner, space, font, contrast, surface, amoled, motion, haptic)

    val start = Choice("nav.start","Стартовый экран","schedule")
    val tabs = Order("nav.order","Порядок вкладок")
    val hidden = Hidden("nav.hidden","Подключённые модули")
    val labels = Choice("nav.labels","Подписи вкладок","all","all" to "Всегда","selected" to "Только активная","none" to "Только иконки")
    val tap = Flag("nav.tap","Вибрация при смене вкладок")
    val catalogTab = Flag("nav.catalog","Вкладка «Модули»",false)
    val pins = Order("nav.pins","Закреплённые")
    val quietStart = NumberOption("alerts.start","Тишина с",22,(0..23).toList())
    val quietEnd = NumberOption("alerts.end","Тишина до",8,(0..23).toList())
    val keepBusy = Flag("nav.keepBusy","Учитывать занятость скрытых модулей")
    val navigation = listOf(start, tabs, hidden, catalogTab, labels, tap, keepBusy)
    val privacy = Flag("today.privacy","Скрывать личные данные",false)

    val widgets = Hidden("today.hidden","Виджеты")
    val order = Order("today.order","Порядок виджетов")
    val parity = Flag("today.parity","Чётность недели")
    val weekNo = Flag("today.number","Номер недели")
    val timer = Choice("today.timer","Таймер","left","left" to "Осталось времени","end" to "Время окончания")
    val progress = Flag("today.progress","Прогресс занятия")
    val future = Flag("today.future","Ближайшая пара после занятий")
    val today = listOf(widgets, order, parity, weekNo, timer, progress, future, privacy)

    val mode = Choice("schedule.mode","Открывать","today","today" to "Сегодня","tomorrow" to "Завтра","month" to "Месяц","last" to "Последний режим")
    val layout = Choice("schedule.layout","Макет пары","combined",
        "combined" to "Вместе",
        "focus" to "Фокус", "time" to "Время", "room" to "Аудитория", "ticket" to "Билет", "number" to "Номер")
    val past = Flag("schedule.past","Скрывать прошедшие пары",false)
    val active = Choice("schedule.active","Текущая пара","fill","fill" to "Заливка","outline" to "Обводка","line" to "Боковая линия")
    val bar = Flag("schedule.bar","Прогресс пары")
    val room = Choice("schedule.room","Аудитория","pill","pill" to "Таблетка","outline" to "Контур","text" to "Текст")
    val teacher = Choice("schedule.teacher","Преподаватель","full","full" to "С инициалами","short" to "Только фамилия")
    val weekend = Flag("schedule.weekend","Выделять выходные")
    val strip = Flag("schedule.strip","Строка недели")
    val intensity = Flag("schedule.intensity","Цвет по числу пар",false)
    val cardHeight = Choice("schedule.cardHeight", "Высота карточек", "stretch",
        "stretch" to "Растягивать на весь экран", "content" to "По содержимому")
    val gradeMarkers = Flag("schedule.gradeMarkers", "Оценки в календаре", true)
    val schedule = listOf(mode, layout, cardHeight, past, active, bar, room, teacher, weekend, strip, intensity, gradeMarkers)

    val sort = Choice("tasks.sort","Сортировка","due","due" to "По сроку","subject" to "По предмету","created" to "Сначала новые")
    val groupBy = Choice("tasks.group","Группировка","day","day" to "По дням","subject" to "По предметам","none" to "Без группировки")
    val completed = Flag("tasks.completed","Показывать выполненные",false)
    val count = NumberOption("tasks.count","Заданий в виджете",3,listOf(1,3,5))
    val due = Choice("tasks.due","Срок по умолчанию","tomorrow","today" to "Сегодня","tomorrow" to "Завтра","week" to "Через неделю","none" to "Без срока")
    val tasks = listOf(sort, groupBy, completed, count, due)
}
