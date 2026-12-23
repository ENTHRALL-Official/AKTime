package ru.aktime.feature.schedule

import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import com.android.tools.screenshot.PreviewTest
import ru.aktime.core.model.*
import ru.aktime.core.preferences.*
import ru.aktime.core.designsystem.*
import androidx.datastore.preferences.core.*
import java.time.*

@PreviewTest
@Preview(widthDp=400, heightDp=400, locale="ru")
@Preview(widthDp=400, heightDp=500, locale="ru")
@Preview(widthDp=400, heightDp=1000, locale="ru")
@Preview(widthDp=610, heightDp=400, locale="ru")
@Preview(widthDp=610, heightDp=500, locale="ru")
@Preview(widthDp=610, heightDp=1000, locale="ru")
@Preview(widthDp=900, heightDp=400, locale="ru")
@Preview(widthDp=900, heightDp=500, locale="ru")
@Preview(widthDp=900, heightDp=1000, locale="ru")
@Composable fun DayPreview() = PreviewContent(false,false)

@PreviewTest
@Preview(widthDp=360,heightDp=700,locale="ru")
@Composable fun DarkDay() = PreviewContent(true,false)

@PreviewTest
@Preview(widthDp=400,heightDp=720,locale="ru")
@Composable fun CalendarPreview() = PreviewContent(true,true)

private val date = LocalDate.of(2026,12,16)
@Composable private fun PreviewContent(dark: Boolean, month: Boolean) {
    val p = Profile(preferencesOf(stringPreferencesKey("look.theme") to if (dark) "dark" else "light",
        booleanPreferencesKey("look.amoled") to month))
    val names = listOf("Программирование","Иностранный язык","Компьютерные сети","Учебная практика. Эксплуатация информационно-телекоммуникационных систем и сетей")
    val lessons = names.mapIndexed { i, name -> Lesson("$date",i+1,name,name,if(i==1) 1 else null,"Соколова И. В.","0${301+i}") } +
        Lesson("$date",2,"Иностранный язык (2)","Иностранный язык",2,"Петров А. И.","404а")
    val week = Week("1",date.monday().toString(),16,true,"",null,null,lessons)
    AkTheme(p) {
        Surface(color = MaterialTheme.colorScheme.background) {
            ScheduleScreen(ScreenDate(date,if (month) YearMonth.from(date) else null),listOf(week),date.atTime(11,0),
                Load(loading=false),{_,_,_->},{},{},{})
        }
    }
}

@PreviewTest
@Preview(widthDp = 400, heightDp = 895, locale = "ru")
@Composable fun CardStyles() {
    val prefs = preferencesOf(stringPreferencesKey(Opt.theme.id) to "dark", booleanPreferencesKey(Opt.amoled.id) to true,
        stringPreferencesKey(Opt.accent.id) to "orange", stringPreferencesKey(Opt.surface.id) to "outline")
    val lesson = Lesson("$date", 2, "Биология", "Биология", teacher = "Москвичева Ю. А.", room = "226")
    val slot = Slot(date, 2, BellScheduleResolver.resolve(date.dayOfWeek,2), listOf(Course(lesson.subject, listOf(lesson))))
    AkTheme(Profile(prefs)) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 6.dp)) {
                Opt.layout.items.filterNot { it.first == "combined" }.forEachIndexed { i, (key, label) ->
                    Text("${i + 1}   $label", Modifier.padding(start = 4.dp, top = 8.dp, bottom = 5.dp),
                        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 15.sp, lineHeight = 19.sp)
                    val custom = prefs.toMutablePreferences().apply { this[stringPreferencesKey(Opt.layout.id)] = key }
                    AkTheme(Profile(custom)) {
                        Box(Modifier.weight(1f)) { AdaptiveScheduleLayout(listOf(slot), date.atTime(11,0), false) {} }
                    }
                }
            }
        }
    }
}
