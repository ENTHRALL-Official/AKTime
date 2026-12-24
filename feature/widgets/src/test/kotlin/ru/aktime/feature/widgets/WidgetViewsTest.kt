package ru.aktime.feature.widgets

import android.view.View
import android.content.res.Configuration
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 34, 36], qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetViewsTest {
    private val date = LocalDate.parse("2026-12-21")
    private val content = DayContent(date, DayState.LESSONS, (1..8).map {
        WidgetLesson("08:30", "Длинное название предмета $it", "012 / 204", "Преподаватель", "10:05", it == 1)
    })

    @Test fun remoteViewsKeepAllRowsInCompactLayoutAndReplaceThemOnRefresh() {
        val context = RuntimeEnvironment.getApplication()
        val settings = WidgetSettings(teacher = true, endTime = true)
        val views = widgetViews(context, settings, content, 224f, 224f)
        val parent = FrameLayout(context)
        val displayed = views.apply(context, parent)
        val rows = displayed.findViewById<LinearLayout>(R.id.widget_rows)
        assertEquals(8, rows.childCount)
        val last = rows.getChildAt(7)
        assertEquals("08:30", last.findViewById<TextView>(R.id.widget_time).text)
        assertEquals("10:05", last.findViewById<TextView>(R.id.widget_end).text)
        assertEquals("Длинное название предмета 8", last.findViewById<TextView>(R.id.widget_subject).text)
        assertEquals("012 / 204", last.findViewById<TextView>(R.id.widget_room).text)
        assertEquals(View.GONE, last.findViewById<View>(R.id.widget_extra).visibility)
        displayed.measure(View.MeasureSpec.makeMeasureSpec(224, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(224, View.MeasureSpec.EXACTLY))
        displayed.layout(0, 0, 224, 224)
        assertTrue(last.height > 0)
        assertEquals(224 - displayed.paddingBottom, rows.bottom)
        assertEquals(rows.height, (0 until 8).sumOf { rows.getChildAt(it).height })
        assertEquals(1, last.findViewById<TextView>(R.id.widget_room).lineCount)

        views.reapply(context, displayed)
        assertEquals(8, rows.childCount)

        widgetViews(context, settings, content, 340f, 370f).reapply(context, displayed)
        assertEquals(8, rows.childCount)
        assertEquals("Преподаватель",
            rows.getChildAt(7).findViewById<TextView>(R.id.widget_extra).text)
        assertEquals(View.VISIBLE, rows.getChildAt(7).findViewById<View>(R.id.widget_extra).visibility)

        widgetViews(context, settings, DayContent(date, DayState.FREE), 320f, 316f).reapply(context, displayed)
        assertEquals(0, rows.childCount)
        val message = displayed.findViewById<TextView>(R.id.widget_message)
        assertNotNull(message.compoundDrawables[1])
        widgetViews(context, settings, DayContent(date, DayState.MISSING), 320f, 316f).reapply(context, displayed)
        assertNull(message.compoundDrawables[1])
        assertEquals("Расписание ещё не загружено", message.text)
    }

    @Test fun separateWidgetSettingsRoundTrip() {
        val today = WidgetSettings()
        val tomorrow = WidgetSettings(WidgetDay.TOMORROW, WidgetTheme.DARK, WidgetAccent.BERRY,
            opacity = 75, highlight = false, teacher = true, endTime = true)
        assertEquals(today, WidgetSettings.decode(today.encode()))
        assertEquals(today, WidgetSettings.decode(today.encode(), WidgetDay.TOMORROW))
        assertEquals(tomorrow, WidgetSettings.decode(tomorrow.encode()))
        assertEquals(today, WidgetSettings.decode("invalid"))
    }

    @Test fun eightRowsFillFourByTwoBoundsAcrossFontScalesAndCustomizations() {
        val app = RuntimeEnvironment.getApplication()
        val day = content.copy(lessons = content.lessons.mapIndexed { index, lesson ->
            lesson.copy(subject = "${lesson.subject}. Основы информационной безопасности", number = index + 1)
        })
        for (scale in listOf(0.85f, 1f, 1.5f, 2f, 3f)) {
            val context = app.createConfigurationContext(Configuration(app.resources.configuration).apply { fontScale = scale })
            for (theme in WidgetTheme.entries) {
                val settings = WidgetSettings(theme = theme, accent = WidgetAccent.AMBER, opacity = 65,
                    highlight = theme != WidgetTheme.LIGHT, teacher = true)
                val displayed = widgetViews(context, settings, day, 286f, 220f).apply(context, FrameLayout(context))
                displayed.measure(View.MeasureSpec.makeMeasureSpec(286, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(220, View.MeasureSpec.EXACTLY))
                displayed.layout(0, 0, 286, 220)
                val rows = displayed.findViewById<LinearLayout>(R.id.widget_rows)
                assertEquals(8, rows.childCount)
                assertEquals(220 - displayed.paddingBottom, rows.bottom)
                assertEquals(rows.height, (0 until 8).sumOf { rows.getChildAt(it).height })
                day.lessons.forEachIndexed { index, lesson ->
                    val row = rows.getChildAt(index)
                    val start = row.findViewById<TextView>(R.id.widget_time)
                    val end = row.findViewById<TextView>(R.id.widget_end)
                    val title = row.findViewById<TextView>(R.id.widget_subject)
                    val room = row.findViewById<TextView>(R.id.widget_room)
                    assertEquals(lesson.start, start.text)
                    assertEquals(lesson.end, end.text)
                    assertEquals(lesson.subject, title.text)
                    assertEquals(lesson.room, room.text)
                    assertTrue(end.bottom <= row.height - row.paddingBottom)
                    assertEquals(1, title.layout.lineCount)
                    assertEquals(0, room.layout.getEllipsisCount(0))
                    assertEquals(View.GONE, row.findViewById<View>(R.id.widget_number).visibility)
                }
            }
        }
    }

    @Test fun numberingUsesTheFirstScheduledSlotAndEndTimeCanBeHidden() {
        val context = RuntimeEnvironment.getApplication()
        val day = content.copy(lessons = content.lessons.take(3).mapIndexed { index, lesson ->
            lesson.copy(number = index + 2)
        })
        val settings = WidgetSettings(endTime = false)
        val displayed = widgetViews(context, settings, day, 286f, 220f).apply(context, FrameLayout(context))
        val rows = displayed.findViewById<LinearLayout>(R.id.widget_rows)
        assertEquals(listOf("2", "3", "4"), (0 until 3).map {
            rows.getChildAt(it).findViewById<TextView>(R.id.widget_number).text.toString()
        })
        assertEquals(View.GONE, rows.getChildAt(0).findViewById<View>(R.id.widget_end).visibility)
    }
}
