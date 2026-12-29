package ru.aktime.feature.schedule

import androidx.compose.ui.test.*
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.aktime.core.model.*
import ru.aktime.core.preferences.*
import ru.aktime.core.designsystem.*
import ru.aktime.core.navigation.ModuleKey
import java.time.*

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h915dp")
class ComposeTest {
    @get:Rule val rule = createComposeRule()
    private val day = LocalDate.of(2026,12,16)
    private val week = Week("1",day.monday().toString(),16,true,"",null,null,
        listOf(Lesson("$day",1,"Сети (1)","Сети",1,"А. В.","0109"),
            Lesson("$day",1,"Сети (2)","Сети",2,"Б. И.","404а")))

    @Test fun combinedByDefaultAndAllStylesKeepCoreInformation() {
        Assert.assertEquals("combined", Profile()[Opt.layout])
        val key = mutableStateOf("combined")
        rule.setContent { AkTheme(Profile()) {
            Box(Modifier.size(288.dp,158.dp)) { StyleSample(key.value) }
        } }
        rule.onNodeWithText("02").assertIsDisplayed()
        rule.onNodeWithContentDescription("10:25 – 12:00").assertIsDisplayed()
        for ((id, _) in Opt.layout.items) {
            rule.runOnIdle { key.value = id }
            rule.onNodeWithText("Биология").assertIsDisplayed()
            rule.onNodeWithText("Москвичева Ю. А.").assertIsDisplayed()
            rule.onNodeWithContentDescription("Аудитория 226", useUnmergedTree = true).assertIsDisplayed()
        }
    }
    @Test fun scheduleToolsStayUsableInGlassAndClassic() {
        val preset = mutableStateOf("glass")
        var opened = ""
        rule.setContent {
            val profile = Profile(androidx.datastore.preferences.core.preferencesOf(
                androidx.datastore.preferences.core.stringPreferencesKey(Opt.preset.id) to preset.value))
            AkTheme(profile) {
                Box(Modifier.width(300.dp)) {
                    ScheduleTools({ opened = "journal" }, { opened = "teachers" })
                }
            }
        }
        rule.onNodeWithText("Журнал оценок").assertIsDisplayed().performClick()
        rule.runOnIdle { Assert.assertEquals("journal", opened); preset.value = "classic" }
        rule.onNodeWithText("Преподаватели").assertIsDisplayed().performClick()
        rule.runOnIdle { Assert.assertEquals("teachers", opened) }
    }

    @Test fun glassJournalShowsGradeAndChangesPeriod() {
        val note = Note("grades", "example", "Математика", mapOf("grade" to "5", "received" to day.toString()))
        rule.setContent {
            AkTheme(Profile()) { GradeJournal(listOf(note), day, "Месяц") {} }
        }
        rule.onNodeWithText("Математика").assertIsDisplayed()
        rule.onNodeWithText("Среднее 5,00").assertIsDisplayed()
        rule.onNodeWithText("День").performClick()
        rule.onNodeWithText("Математика").assertIsDisplayed()
        rule.onNodeWithContentDescription("Следующий период").performClick()
        rule.onNodeWithText("За этот период оценок нет").assertIsDisplayed()
    }

    @Test fun contentHeightDoesNotDependOnTheNumberOfPairs() {
        val count = mutableIntStateOf(2)
        val key = androidx.datastore.preferences.core.stringPreferencesKey(Opt.cardHeight.id)
        val profile = Profile(androidx.datastore.preferences.core.preferencesOf(key to "content"))
        rule.setContent {
            AkTheme(profile) {
                val slots = (1..count.intValue).map { number ->
                    val subject = "Сети $number"
                    Slot(day, number, BellScheduleResolver.resolve(day.dayOfWeek, number),
                        listOf(Course(subject, listOf(Lesson(day.toString(), number, subject, subject)))))
                }
                Box(Modifier.size(330.dp, 540.dp)) {
                    AdaptiveScheduleLayout(slots, day.atTime(7, 0), false) {}
                }
            }
        }
        val card = rule.onNode(hasClickAction() and hasText("Сети 1"))
        card.assertIsDisplayed()
        val firstHeight = card.fetchSemanticsNode().boundsInRoot.height
        rule.runOnIdle { count.intValue = 4 }
        card.assertIsDisplayed()
        Assert.assertEquals(firstHeight, card.fetchSemanticsNode().boundsInRoot.height, 0.1f)
    }

    @Test fun fitsOneThroughSeven() {
        val count = mutableIntStateOf(1)
        rule.setContent {
            AkTheme(Profile()) {
                val slots = (1..count.intValue).map { n ->
                    val title = "Сети $n"
                    Slot(day,n,BellScheduleResolver.resolve(day.dayOfWeek,n),
                        listOf(Course(title,listOf(Lesson("$day",n,title,title,teacher="Иванов А. В.",room="307")))))
                }
                Box(Modifier.size(336.dp, 492.dp)) {
                    AdaptiveScheduleLayout(slots, day.atTime(9,0), false) {}
                }
            }
        }
        for (i in 1..7) {
            rule.runOnIdle { count.intValue = i }
            rule.onNodeWithText("Сети 1").assertIsDisplayed()
            val last = rule.onNodeWithText("Сети $i")
            last.assertIsDisplayed()
            Assert.assertTrue(last.fetchSemanticsNode().boundsInRoot.bottom <= 492f * rule.density.density)
        }
    }

    @Test fun todayFitsAllLessonsAboveFloatingNavigation() = fitsAllLessonsAboveFloatingNavigation(day)
    @Test fun tomorrowFitsAllLessonsAboveFloatingNavigation() = fitsAllLessonsAboveFloatingNavigation(day.minusDays(1))

    private fun fitsAllLessonsAboveFloatingNavigation(today: LocalDate) {
        val lessons = (1..6).map { number ->
            val subject = "Пара $number"
            Lesson("$day", number, subject, subject, teacher = "Иванов А. В.", room = "307")
        }
        rule.setContent {
            AkTheme(Profile()) {
                CompositionLocalProvider(LocalScheduleBottomOverlay provides 88.dp) {
                    Box(Modifier.size(380.dp, 820.dp)) {
                        ScheduleScreen(ScreenDate(day), listOf(week.copy(lessons = lessons)), today.atTime(7, 0),
                            Load(loading = false), { _, _, _ -> }, {}, {}, {})
                    }
                }
            }
        }
        for (number in 1..6) rule.onNodeWithText("Пара $number").assertIsDisplayed()
        val list = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
        Assert.assertEquals(0f, list.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].maxValue(), 0f)
        Assert.assertTrue(rule.onNodeWithText("Пара 6").getUnclippedBoundsInRoot().bottom <= 732.dp)
    }

    private val title = "Учебная практика. Эксплуатация информационно-телекоммуникационных систем и сетей АКТ"

    @Test fun longNameFitsWithTwoGroups() {
        Assert.assertEquals(84, title.length)
        val lessons = week.lessons + (2..4).map {
            val name = if (it == 4) title else "Компьютерные сети"
            Lesson("$day",it,name,name,teacher="Петров П. $it",room="405")
        }
        rule.setContent { AkTheme(Profile()) {
            Box(Modifier.size(360.dp,700.dp)) {
                ScheduleScreen(ScreenDate(day),listOf(week.copy(lessons=lessons)),day.atTime(9,0),Load(loading=false),{_,_,_->},{},{},{})
            }
        } }
        rule.onNodeWithText(title).assertIsDisplayed()
        rule.onNodeWithText("Петров П. 4",useUnmergedTree=true).assertIsDisplayed()
    }
    @Test fun largeSystemFontKeepsFullTitleAboveBothTeachers() {
        val lessons = week.lessons.map { it.copy(subject = title) }
        val slots = week.copy(lessons = lessons).slots(day, 0, false)
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.8f)) {
                AkTheme(Profile()) {
                    Box(Modifier.size(320.dp, 640.dp)) {
                        AdaptiveScheduleLayout(slots, day.atTime(9, 0), false) {}
                    }
                }
            }
        }
        val text = rule.onNodeWithText(title, useUnmergedTree = true).assertIsDisplayed()
        val layout = mutableListOf<TextLayoutResult>()
        text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
        Assert.assertFalse(layout.single().hasVisualOverflow)
        val teacher = rule.onNodeWithText("А. В.", useUnmergedTree = true).assertIsDisplayed()
        Assert.assertTrue(text.fetchSemanticsNode().boundsInRoot.bottom <= teacher.fetchSemanticsNode().boundsInRoot.top)
        rule.onNodeWithText("Б. И.", useUnmergedTree = true).assertIsDisplayed()
    }
    @Test fun endOfFirstPairReleasesSpaceDuringBreak() {
        val now = mutableStateOf(day.atTime(10, 4))
        val next = Lesson("$day", 2, "Математика", "Математика")
        val slots = week.copy(lessons = week.lessons + next).slots(day, 0, false)
        rule.setContent {
            AkTheme(Profile()) {
                Box(Modifier.size(360.dp, 600.dp)) {
                    AdaptiveScheduleLayout(slots, now.value, true) {}
                }
            }
        }
        rule.onNodeWithText("Сети").assert(hasStateDescription("Сейчас идёт"))
        val second = rule.onNodeWithText("Математика")
        val before = second.fetchSemanticsNode().boundsInRoot.height
        rule.runOnIdle { now.value = day.atTime(10, 5) }
        rule.waitForIdle()
        rule.onNodeWithText("Сети").assertDoesNotExist()
        Assert.assertTrue(second.fetchSemanticsNode().boundsInRoot.height > before)
    }
    @Test fun activeAndGrouped() {
        rule.setContent {
            AkTheme(Profile()) {
                ScheduleScreen(ScreenDate(day), listOf(week), day.atTime(9,0), Load(loading=false),{_,_,_->},{},{},{})
            }
        }
        rule.onNodeWithText("Сети").assertIsDisplayed()
        rule.onNodeWithContentDescription("Подгруппа").assertDoesNotExist()
        rule.onNodeWithContentDescription("Аудитория 0109",useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithContentDescription("Аудитория 404а",useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Сети").performClick()
        rule.onNodeWithText("Подгруппа 1",substring=true).assertIsDisplayed()
    }
    @Test fun calendarDatesAlignWhenOneDayHasBothMarkers() {
        val profile = Profile(androidx.datastore.preferences.core.preferencesOf(
            androidx.datastore.preferences.core.stringPreferencesKey("student.group") to week.group))
        val grade = Note(gradesModule, "grade", "Сети", mapOf("grade" to "5", "received" to day.toString()))
        val absent = AttendancePair(week.group, day, 1, "Сети", null).note("absent", "10:05")
        rule.setContent {
            AkTheme(profile) {
                CompositionLocalProvider(LocalStudyNotes provides listOf(grade, absent)) {
                    CalendarGrid(YearMonth.from(day), day, day, listOf(week)) {}
                }
            }
        }
        rule.onNodeWithText("×1", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("★1", useUnmergedTree = true).assertIsDisplayed()
        val marked = rule.onNodeWithText("16", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val adjacent = rule.onNodeWithText("17", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        Assert.assertEquals(marked.top, adjacent.top, .5f)
    }

    @Test fun calendarCellOpensDay() {
        var selected: LocalDate? = null
        rule.setContent { AkTheme(Profile()) {
            CalendarGrid(YearMonth.from(day),day,day,listOf(week)) { selected = it }
        } }
        rule.onNodeWithContentDescription("16 декабря, ср, пар: 1").performClick()
        Assert.assertEquals(day,selected)
    }
    @Test fun monthFitsSundayOnSmallScreenWithoutHorizontalScroll() {
        val sunday = LocalDate.of(2026, 2, 1)
        var selected: LocalDate? = null
        rule.setContent {
            AkTheme(Profile()) {
                Box(Modifier.size(320.dp, 440.dp)) {
                    CalendarGrid(YearMonth.from(sunday), sunday, sunday, emptyList()) { selected = it }
                }
            }
        }
        val header = rule.onNodeWithText("Вс").assertIsDisplayed()
        val cell = rule.onNodeWithContentDescription(sunday.label() + ", нет данных").assertIsDisplayed()
        Assert.assertTrue(header.getUnclippedBoundsInRoot().right <= 320.dp)
        Assert.assertTrue(cell.getUnclippedBoundsInRoot().right <= 320.dp)
        cell.performClick()
        Assert.assertEquals(sunday, selected)
    }
    @Test fun emptyOffline() {
        rule.setContent { AkTheme(Profile()) {
            ScheduleScreen(ScreenDate(day),emptyList(),day.atTime(9,0),Load(loading=false,failed=true),{_,_,_->},{},{},{})
        } }
        rule.onNodeWithText("Повторить").assertIsDisplayed()
    }
    @Test fun lessonResourcesOpenExactMaterialsAndPendingWork() {
        val ref=LessonRef(day,1,"Сети")
        val fields=mapOf("subject" to ref.subject,"date" to day.toString(),"slot" to "1")
        val records=listOf(Note("materials","m","Схема пары",fields),
            Note("materials","other","Другая пара",fields+("slot" to "2")),
            Note("debts","waiting","На проверке",mapOf("subject" to "Сети","state" to "Жду проверки","task" to "7")))
        val assignments=listOf(Assignment(7,"Сданная работа","Сети"),Assignment(8,"Предстоящая работа","Сети",due=day.toString()))
        var target:ModuleKey?=null
        rule.setContent { AkTheme(Profile()) { Column { LessonResources(ref,records,assignments,day) { target=it } } } }
        rule.onNodeWithText("Другая пара").assertDoesNotExist()
        rule.onNodeWithText("Сданная работа",substring=true).assertDoesNotExist()
        rule.onNodeWithText("Предстоящая работа · Сегодня").assertIsDisplayed()
        rule.onNodeWithText("Схема пары").performClick()
        Assert.assertEquals(ModuleKey("materials","m"),target)
        rule.onNodeWithText("Все материалы пары · 1").performClick()
        Assert.assertEquals(ModuleKey("materials",ref.reference),target)
        rule.onNodeWithText("Что нужно сдать · 1").performClick()
        Assert.assertEquals(ModuleKey("debts",ref.reference),target)
    }
}
