package ru.aktime.feature.schedule

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.android.tools.screenshot.PreviewTest
import ru.aktime.core.designsystem.*
import ru.aktime.core.model.Lesson
import ru.aktime.core.model.Note
import ru.aktime.core.preferences.Opt
import ru.aktime.core.preferences.Profile
import java.time.LocalDate

@PreviewTest
@Preview(widthDp = 360, heightDp = 500, locale = "ru")
@Composable fun StudyGlassLight() = StudyStyle("glass", "light")

@PreviewTest
@Preview(widthDp = 360, heightDp = 500, locale = "ru")
@Composable fun StudyGlassDark() = StudyStyle("glass", "dark")

@PreviewTest
@Preview(widthDp = 360, heightDp = 500, locale = "ru")
@Composable fun StudyClassicDark() = StudyStyle("classic", "dark")

@PreviewTest
@Preview(widthDp = 360, heightDp = 560, fontScale = 1.3f, locale = "ru")
@Composable fun StudyMinimalLight() = StudyStyle("minimal", "light")

@PreviewTest
@Preview(widthDp = 360, heightDp = 500, locale = "ru")
@Composable fun StudyPastelLight() = StudyStyle("pastel", "light")

@Composable
private fun StudyStyle(preset: String, theme: String) {
    val date = LocalDate.of(2026, 12, 16)
    val profile = Profile(preferencesOf(stringPreferencesKey(Opt.preset.id) to preset,
        stringPreferencesKey(Opt.theme.id) to theme))
    AkTheme(profile) {
        LiquidGlassHost {
            Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Segments(listOf("Сегодня", "Завтра", "Месяц"), 0) {}
                ScheduleTools({}, {})
                Text("Журнал оценок", style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground)
                Panel(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Компьютерные сети", style = MaterialTheme.typography.titleMedium)
                        StudyBadge("Среднее 5,00", strong = true)
                        GradeRow(Note("grades", "preview", "Компьютерные сети", mapOf("grade" to "5",
                            "received" to date.toString(), "worked" to date.minusDays(2).toString(),
                            "kind" to "Практическая"))) {}
                    }
                }
                TeacherLessonCard(Lesson(date.toString(), 2, "Биология", "Биология", room = "226"), "ИСПП-31", false)
                StudyBadge("Пропущено", attention = true)
            }
        }
    }
}
