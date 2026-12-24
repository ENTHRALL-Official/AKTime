package ru.aktime.feature.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.text.TextPaint
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.toArgb
import ru.aktime.core.designsystem.accents
import ru.aktime.core.preferences.Opt
import ru.aktime.core.preferences.Profile
import java.time.format.DateTimeFormatter
import java.util.Locale

internal const val MIN_WIDGET_SIZE = 224f
internal const val MIN_WIDGET_HEIGHT = 196f
private val dateLabel = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("ru"))
private val restMessages = listOf(
    "Пар нет. Будильник тоже взял выходной.",
    "Пар нет. План на день — выспаться.",
    "Пар нет. Даже расписание отдыхает.",
    "Пар нет. Пара часов сна — по расписанию.",
)

private data class Palette(
    val background: Int, val surface: Int, val text: Int, val muted: Int, val accent: Int, val highlight: Int,
)

private fun palette(context: Context, settings: WidgetSettings, profile: Profile): Palette {
    val dark = when (settings.theme) {
        WidgetTheme.SYSTEM -> context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        WidgetTheme.LIGHT -> false
        WidgetTheme.DARK -> true
    }
    val key = when (settings.accent) {
        WidgetAccent.APP -> profile[Opt.accent]
        WidgetAccent.MINT -> "teal"
        WidgetAccent.BLUE -> "blue"
        WidgetAccent.BERRY -> "pink"
        WidgetAccent.AMBER -> "orange"
    }
    val colors = accents[key] ?: accents.getValue("teal")
    val accent = if (settings.accent == WidgetAccent.APP && profile[Opt.dynamic] && Build.VERSION.SDK_INT >= 31) {
        if (dark) dynamicDarkColorScheme(context).primary.toArgb() else dynamicLightColorScheme(context).primary.toArgb()
    } else if (dark) colors.second.toArgb() else colors.first.toArgb()
    val background = if (dark) 0xFF101013.toInt() else 0xFFF8F8FA.toInt()
    val surface = if (dark) 0xFF26262B.toInt() else 0xFFEDEDF0.toInt()
    fun blend(foreground: Int, weight: Float): Int = Color.rgb(
        (Color.red(surface) * (1 - weight) + Color.red(foreground) * weight).toInt(),
        (Color.green(surface) * (1 - weight) + Color.green(foreground) * weight).toInt(),
        (Color.blue(surface) * (1 - weight) + Color.blue(foreground) * weight).toInt(),
    )
    return Palette((background and 0xFFFFFF) or ((settings.opacity * 255 / 100) shl 24), surface,
        (if (dark) 0xFFF7F7FA else 0xFF19191D).toInt(),
        (if (dark) 0xFFC6C5CA else 0xFF515158).toInt(), accent, blend(accent, 0.20f))
}

private fun RemoteViews.tintBackground(id: Int, color: Int) {
    if (Build.VERSION.SDK_INT >= 31) {
        setColorStateList(id, "setBackgroundTintList", android.content.res.ColorStateList.valueOf(color))
    } else {
        setInt(id, "setBackgroundColor", color)
    }
}

internal fun widgetViews(
    context: Context,
    settings: WidgetSettings,
    day: DayContent,
    width: Float,
    height: Float,
    open: PendingIntent? = null,
    profile: Profile = Profile(),
): RemoteViews {
    val metrics = context.resources.displayMetrics
    fun dp(value: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, metrics)
    fun scaled(sp: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, metrics)
    val display = palette(context, settings, profile)
    val views = RemoteViews(context.packageName, R.layout.schedule_widget)
    views.tintBackground(R.id.widget_root, display.background)
    views.setTextViewText(R.id.widget_title, settings.day.title)
    views.setTextViewText(R.id.widget_date, day.date.format(dateLabel))
    views.setTextColor(R.id.widget_title, display.text)
    views.setTextColor(R.id.widget_date, display.muted)
    val header = minOf(scaled(15f), dp(minOf(19f, height * 0.085f)))
    views.setTextViewTextSize(R.id.widget_title, TypedValue.COMPLEX_UNIT_PX, header)
    views.setTextViewTextSize(R.id.widget_date, TypedValue.COMPLEX_UNIT_PX, header * 0.76f)
    if (open != null) views.setOnClickPendingIntent(R.id.widget_root, open)

    val hasLessons = day.state == DayState.LESSONS && day.lessons.isNotEmpty()
    views.setViewVisibility(R.id.widget_rows, if (hasLessons) View.VISIBLE else View.GONE)
    views.setViewVisibility(R.id.widget_message, if (hasLessons) View.GONE else View.VISIBLE)
    views.removeAllViews(R.id.widget_rows)
    val art = if (day.state == DayState.FREE && height >= 255 && width >= 224) R.drawable.schedule_widget_alarm else 0
    views.setTextViewCompoundDrawables(R.id.widget_message, 0, art, 0, 0)
    if (!hasLessons) {
        val message = when (day.state) {
            DayState.LESSONS, DayState.FREE ->
                restMessages[Math.floorMod(day.date.toEpochDay(), restMessages.size.toLong()).toInt()]
            DayState.MISSING -> "Расписание ещё не загружено"
            DayState.NO_GROUP -> "Выберите группу в AKTime"
        }
        views.setTextViewText(R.id.widget_message, message)
        views.setTextColor(R.id.widget_message, display.text)
        views.setTextViewTextSize(R.id.widget_message, TypedValue.COMPLEX_UNIT_PX, minOf(scaled(14f), dp(22f)))
        return views
    }

    val numbered = (day.lessons.first().number ?: 1) > 1
    // Match the height budget of the weighted rows, with room for font and pixel rounding.
    val rowHeight = (dp(height - 21f) - header * 1.3f) / day.lessons.size
    val gap = minOf(dp(4f), (rowHeight * 0.105f).coerceAtLeast(0f)).toInt()
    val cardHeight = (rowHeight - gap).coerceAtLeast(1f)
    val textSize = minOf(scaled(14f), dp(19f), cardHeight * 0.64f)
    val columnFont = TextPaint().apply { typeface = Typeface.DEFAULT_BOLD }
    fun sideText(label: String, preferred: Float, maxWidth: Float): Float {
        columnFont.textSize = preferred
        return preferred * minOf(1f, maxWidth.coerceAtLeast(1f) / columnFont.measureText(label).coerceAtLeast(1f))
    }

    day.lessons.forEachIndexed { index, lesson ->
        val row = RemoteViews(context.packageName, R.layout.schedule_widget_row)
        row.setViewPadding(R.id.widget_row, 0, 0, 0, if (index == day.lessons.lastIndex) 0 else gap)
        val current = settings.highlight && lesson.current
        row.tintBackground(R.id.widget_card, if (current) display.highlight else display.surface)
        fun cell(id: Int, text: String, size: Float, color: Int) {
            row.setTextViewText(id, text)
            row.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_PX, size)
            row.setTextColor(id, color)
        }

        val twoTimes = settings.endTime && lesson.end.isNotBlank()
        val clockSize = if (twoTimes) minOf(textSize, cardHeight * 0.43f) else textSize
        val clock = sideText(lesson.start, clockSize, dp(width * 0.22f))
        cell(R.id.widget_time, lesson.start, clock, display.text)
        if (twoTimes) {
            row.setViewVisibility(R.id.widget_end, View.VISIBLE)
            cell(R.id.widget_end, lesson.end, sideText(lesson.end, clock * 0.83f, dp(width * 0.22f)), display.muted)
        }
        if (current) {
            row.setContentDescription(R.id.widget_time, "Текущая пара. Начало в ${lesson.start}")
        }
        if (numbered && lesson.number != null) {
            row.setViewVisibility(R.id.widget_number, View.VISIBLE)
            cell(R.id.widget_number, lesson.number.toString(), minOf(textSize, dp(13f)), display.accent)
            row.tintBackground(R.id.widget_number, display.highlight)
        }
        val showTeacher = settings.teacher && lesson.teacher.isNotBlank() && cardHeight >= dp(28f)
        val subjectSize = if (showTeacher) minOf(textSize, cardHeight * 0.43f) else textSize
        cell(R.id.widget_subject, lesson.subject, subjectSize, display.text)
        if (showTeacher) {
            row.setViewVisibility(R.id.widget_extra, View.VISIBLE)
            cell(R.id.widget_extra, lesson.teacher, subjectSize * 0.83f, display.muted)
        }
        cell(R.id.widget_room, lesson.room, sideText(lesson.room, textSize, dp(width * 0.26f)), display.accent)
        views.addView(R.id.widget_rows, row)
    }
    return views
}

internal fun sizedWidget(
    context: Context, manager: AppWidgetManager, id: Int, settings: WidgetSettings, day: DayContent, open: PendingIntent,
    profile: Profile,
): RemoteViews {
    val options = manager.getAppWidgetOptions(id)
    if (Build.VERSION.SDK_INT >= 31) {
        val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            .orEmpty().filter { it.width > 0 && it.height > 0 }.distinct()
        if (sizes.isNotEmpty()) {
            return RemoteViews(sizes.take(16).associateWith { size ->
                widgetViews(context, settings, day, size.width, size.height, open, profile)
            })
        }
    }
    fun dimension(key: String, fallback: Float) = options.getInt(key).takeIf { it > 0 }?.toFloat() ?: fallback
    val portrait = widgetViews(context, settings, day,
        dimension(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, MIN_WIDGET_SIZE),
        dimension(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, MIN_WIDGET_HEIGHT), open, profile)
    val landscape = widgetViews(context, settings, day,
        dimension(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, MIN_WIDGET_SIZE),
        dimension(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, MIN_WIDGET_HEIGHT), open, profile)
    return RemoteViews(landscape, portrait)
}
