package ru.aktime.app

import android.graphics.Bitmap
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.compose.runtime.*
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import ru.aktime.core.designsystem.AkTheme
import ru.aktime.core.model.*
import ru.aktime.core.navigation.*
import ru.aktime.core.preferences.Profile
import ru.aktime.core.preferences.Opt
import ru.aktime.core.common.MoscowClock
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ru-w360dp-h800dp-mdpi",application=AkApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class StudyFlowsTest {
    @get:Rule val ui = createComposeRule()
    private val app get()=ApplicationProvider.getApplicationContext<AkApplication>()
    private val repo get()=app.repository
    private lateinit var nav: Navigator
    private fun open(id:String, knownSchedule:Boolean=true, checkImage:Boolean=true, lessons:List<Lesson> = emptyList(),
                     ref:String="",text:String="") {
        val feature=app.registry.modules.single { it.id==id }
        val target=ModuleKey(id,ref,text)
        val fixed=java.time.LocalDateTime.of(2026,12,17,20,0)
        org.koin.core.context.GlobalContext.get().declare<CollegeClock>(object:CollegeClock {
            override fun now()=fixed
            override val minutes=flowOf(fixed)
        },allowOverride=true)
        val now=fixed.toLocalDate()
        if(id=="planner" || lessons.isNotEmpty()) {
            org.koin.core.context.GlobalContext.get().declare<ScheduleRepository>(object:ScheduleRepository by repo {
                override fun weeks(group:String,start:java.time.LocalDate,end:java.time.LocalDate) =
                    flowOf(if(knownSchedule) listOf(Week(group,now.monday().toString(),1,false,"",null,null,lessons)) else emptyList())
            },allowOverride=true)
        }
        if(id=="changes") runBlocking {
            repo.put(Note(id,"test","Аудитория · Математика",mapOf("kind" to "Аудитория","subject" to "Математика",
                "before" to "№ 2 · 103","after" to "№ 2 · 405","date" to now.toString(),"newDate" to now.toString()),
                updated=fixed.atZone(java.time.ZoneId.of("Europe/Moscow")).toInstant().toEpochMilli()))
        }
        val classic = Profile(preferencesOf(stringPreferencesKey(Opt.preset.id) to "classic"))
        if (id == "budget") runBlocking { app.preferences.set(Opt.preset, "classic") }
        ui.setContent {
            nav=Navigator(rememberNavBackStack(target))
            CompositionLocalProvider(LocalNavigator provides nav, LocalRegistry provides app.registry) {
                val profile = if (id == "budget") app.preferences.flow.collectAsState(classic).value else classic
                AkTheme(profile) { Surface { feature.Screen(target) } }
            }
        }
        ui.waitUntil(15000) { ui.onAllNodes(hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        ui.waitForIdle()
        if(id in listOf("support","contacts","commute")) {
            val marker=when(id) {
                "support","contacts"->"В избранное"
                else->"Адреса и входы"
            }
            ui.waitUntil(12000) { ui.onAllNodesWithText(marker).fetchSemanticsNodes().isNotEmpty() }
        }
        ui.waitForIdle()
        if(!checkImage) return
        val bitmap=ui.onRoot().captureToImage().asAndroidBitmap()
        assertTrue(bitmap.width>100 && bitmap.height>100)
        val path=File("build/visual-checks/$id.png")
        path.parentFile!!.mkdirs()
        path.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
        val reference=android.graphics.BitmapFactory.decodeFile("src/test/resources/reference/$id.png")
        assertEquals(reference.width,bitmap.width)
        assertEquals(reference.height,bitmap.height)
        val samples=IntArray(bitmap.width*bitmap.height)
        val actual=IntArray(samples.size)
        reference.getPixels(samples,0,bitmap.width,0,0,bitmap.width,bitmap.height)
        bitmap.getPixels(actual,0,bitmap.width,0,0,bitmap.width,bitmap.height)
        val changed=actual.indices.count { actual[it]!=samples[it] }
        assertTrue("Visual regression in $id · $changed pixels", changed < samples.size/200)
    }
    @After fun stop() { stopKoin() }
    private fun press(label:String) {
        ui.waitUntil(12000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        ui.onAllNodesWithText(label).onFirst().performScrollTo().performClick()
    }
    private fun input(label:String,value:String) {
        ui.onAllNodesWithText(label).onFirst().performScrollTo().performTextReplacement(value)
    }
    private fun recorded(module:String,field:String="",expected:String="") {
        ui.waitUntil(12000) {
            runBlocking { repo.notes.first() }.any { it.module==module && (field.isEmpty() || it[field]==expected) }
        }
    }
    @Test fun changes() {
        open("changes")
        press("Дорога");assertEquals(ModuleKey("commute","2026-12-17"),nav.stack.last())
        press("План недели");assertEquals(ModuleKey("planner","2026-12-17"),nav.stack.last())
        press("Расписание");assertEquals(ScheduleDayKey("2026-12-17"),nav.stack.last())
    }
    @Test fun catchup() {
        runBlocking {
            repo.put(Note("materials","network","Схема VLAN",mapOf("subject" to "Сети","date" to "2026-12-17","slot" to "2")))
            repo.put(Note("debts","exercise","Собрать схему в симуляторе",mapOf("subject" to "Сети","state" to "Исправить","date" to "2026-12-18")))
        }
        open("catchup",lessons=listOf(Lesson("2026-12-17",2,"","Сети")));press("План восстановления");input("Пар в день","3")
        ui.onNodeWithText("3").assertExists()
    }
    @Test fun catchupExcludesCancelledLesson() {
        open("catchup",checkImage=false,lessons=listOf(Lesson("2026-12-17",2,"","Математика")))
        ui.onNodeWithText("Сегодня догнать").assertExists()
        press("Статус пары")
        press("Отменено")
        recorded("catchup","held","false")
        ui.waitUntil(12000) { ui.onAllNodesWithText("Сегодня догнать").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithText("Сегодня догнать").assertDoesNotExist()
        ui.onNodeWithText("Пара отменена").assertExists()
    }
    @Test fun planner() {
        open("planner");press("20:01–22:00 · Добавить дело");input("Дело","Встреча")
        press("Закрепить");recorded("planner","start","20:01")
    }
    @Test fun plannerRequiresTimetable() {
        open("planner",knownSchedule=false,checkImage=false)
        press("Добавить встречу");input("Дело","Встреча")
        ui.onNodeWithText("Для проверки нужно полное расписание на выбранные даты").assertExists()
        ui.onNodeWithText("Закрепить").assertIsNotEnabled()
    }
    @Test fun debts() {
        runBlocking {
            repo.put(Note("debts","example","Отчёт по лабораторной",mapOf("subject" to "Сети","state" to "Исправить","date" to "2026-12-16")))
            repo.put(Note("debts","review","Практическая работа",mapOf("subject" to "Сети","state" to "Жду проверки")))
        }
        open("debts");press("Добавить работу");input("Работа","Зачёт");press("Добавить");recorded("debts","state","Выполнить")
        press("Записать этап")
    }
    @Test fun debtsFromLessonSeparateSubmissionFromReview() {
        runBlocking {
            repo.put(Note("debts","open","Лабораторная",mapOf("subject" to "Сети","state" to "Исправить","date" to "2026-12-16")))
            repo.put(Note("debts","wait","Зачёт",mapOf("subject" to "Сети","state" to "Жду проверки")))
            repo.put(Note("debts","other","Доклад",mapOf("subject" to "Физика","state" to "Выполнить")))
        }
        open("debts",checkImage=false,ref=LessonRef(java.time.LocalDate.parse("2026-12-17"),2,"Сети").reference)
        ui.onNodeWithText("Лабораторная").assertExists()
        ui.onNodeWithText("Просрочено · Вчера").assertExists()
        ui.onNodeWithText("Доклад").assertDoesNotExist()
        ui.onNodeWithText("Зачёт").assertDoesNotExist()
        press("На проверке")
        ui.onNodeWithText("Зачёт").assertExists()
        ui.onNodeWithText("Лабораторная").assertDoesNotExist()
    }
    @Test fun exams() {
        open("exams");press("Добавить событие");input("Предмет","SQL");input("По одному вопросу в строке","Запрос")
        press("Сохранить");recorded("exams");press("Случайный билет");press("Знаю");recorded("exams","level/Запрос","Знаю")
    }
    @Test fun commute() {
        open("commute");press("Добавить маршрут");input("Откуда","Дом");input("Дорога, мин","35")
        press("Сохранить маршрут");recorded("commute","minutes","35")
        press("План недели");assertEquals(ModuleKey("planner","2026-12-17"),nav.stack.last())
    }
    @Test fun roomLinkOpensSearchOnTheSelectedDay() {
        open("commute",checkImage=false,ref="2026-12-19",text="404а")
        ui.onNode(hasSetTextAction() and hasText("404а")).assertExists()
        ui.onNodeWithText("Кабинеты и входы").assertExists()
        press("Дорога");press("Расписание дня");assertEquals(ScheduleDayKey("2026-12-19"),nav.stack.last())
    }
    @Test fun shifts() {
        runBlocking { repo.put(Note("planner","meeting","Встреча",mapOf("date" to "2026-12-17","start" to "17:00","end" to "18:00"))) }
        open("shifts");press("Добавить смену");press("Добавить смены");recorded("shifts","start","16:30")
        val conflict="Пересечение с делом в «Плане недели». Учтены дорога и отдых."
        ui.waitUntil(12000) { ui.onAllNodesWithText(conflict).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText(conflict).assertExists()
        press("План недели"); assertEquals(ModuleKey("planner","2026-12-17"),nav.stack.last())
    }
    @Test fun thesis() {
        runBlocking { repo.put(Note("thesis","lab","Мониторинг учебной сети",
            mapOf("kind" to "Дипломный проект","goal" to "Уведомлять о недоступности узлов","Тема утверждена" to "1"))) }
        open("thesis");press("Новая тема");input("Тема","Сети");input("Цель проекта","Спроектировать сегментацию")
        press("Создать");recorded("thesis","goal","Спроектировать сегментацию")
        val project=runBlocking { repo.notes.first().single { it.module=="thesis" && it.title=="Сети" } }
        press("Добавить в портфолио");assertEquals(PortfolioSource("thesis",project.id).key,nav.stack.last())
        press("Тема утверждена")
        ui.waitUntil(12000) { runBlocking { repo.notes.first().any { it.id==project.id && it["Тема утверждена"]=="1" } } }
    }
    @Test fun review() {
        open("review");press("Добавить вопрос");input("Вопрос","Стандарт");input("Ответ","SQL");press("Сохранить");recorded("review")
        press("Сверить ответ");press("Знаю · 4 дн.");recorded("review","step","4")
    }
    @Test fun support() {
        open("support")
        press("В избранное");recorded("support","star","1")
        press("Мой список")
        ui.onAllNodesWithText("Документы и шаги").assertCountEquals(1)
        press("Документы и шаги")
        press("Открыть контакт")
        val saved = runBlocking { repo.notes.first().single { it.module == "support" } }
        assertEquals(ModuleKey("contacts",saved.id),nav.stack.last())
        press("Статус и срок подачи");press("Сохранить заявку")
        recorded("support","state","Собираю документы")
    }
    @Test fun contacts() {
        open("contacts")
        input("Поиск контакта","общага")
        press("В избранное");recorded("contacts","star","1")
        ui.onNodeWithContentDescription("Очистить поиск").performScrollTo().performClick()
        press("Мои контакты")
        ui.onAllNodesWithText("Документы и порядок").assertCountEquals(1)
        press("Документы и порядок")
        val saved = runBlocking { repo.notes.first().single { it.module == "contacts" } }
        assertEquals(GuideKey(questionId=saved.id),nav.stack.last())
    }
    @Test fun budget() {
        open("budget")
        press("Записать операцию");input("Сумма в рублях","3000,25")
        press("Сохранить операцию");recorded("budget","amount","300025")
        ui.onNodeWithText("+3000,25 ₽").assertExists()
        press("Расчёт")
        ui.onNodeWithText("Загрузите расписание или выберите календарные дни.").assertExists()
        press("Календарные")
        ui.waitUntil(12000) {
            ui.onAllNodesWithText("200,01 ₽ в день").fetchSemanticsNodes().isNotEmpty()
        }
    }
    @Test fun career() {
        runBlocking { repo.put(Note("career","example","Макет мониторинга",
            mapOf("role" to "Подготовил панель доступности","result" to "Проверил пять узлов","skills" to "Docker"))) }
        open("career");press("Добавить работу");press("Добавить вручную")
        input("Название для показа","База данных");input("Навыки через запятую","SQL")
        press("Сохранить в портфолио");recorded("career","skills","SQL")
        ui.onAllNodesWithText("Разрешено показать в резюме").onFirst().performScrollTo().performClick()
        recorded("career","public","1")
        press("Резюме");ui.onNodeWithText("База данных").assertExists()
        ui.onNodeWithText("Макет мониторинга").assertDoesNotExist()
    }
    @Test fun careerImportsOneDiaryEntryAsPrivateDraft() {
        val source=PortfolioSource("diary","entry")
        runBlocking {
            repo.put(Note("practice","practice","Мастерская",mapOf("contact" to "Личный контакт","type" to "Учебная")))
            repo.put(Note("diary","entry","Сборка стенда",mapOf("practice" to "practice","remark" to "Личное замечание","photo" to "photo.jpg")))
            repo.put(Note("diary","another","Другая работа",mapOf("practice" to "practice")))
        }
        open("career",checkImage=false,ref=source.reference)
        ui.onNode(hasSetTextAction() and hasText("Сборка стенда")).assertExists()
        press("Сохранить в портфолио")
        recorded("career","portfolioSource",source.reference)
        val saved=runBlocking { repo.notes.first().single { it.module=="career" } }
        assertEquals("Сборка стенда",saved.title)
        assertTrue(saved["public"]!="1")
        assertFalse(saved.fields.values.any { it in setOf("Личный контакт","Личное замечание","photo.jpg","Другая работа") })
        press("Резюме");ui.onNodeWithText("Сборка стенда").assertDoesNotExist()
    }
    @Test fun careerReopensExistingProjectDraft() {
        val source=PortfolioSource("thesis","project")
        runBlocking {
            repo.put(Note("thesis","project","Проект",mapOf("goal" to "Описание цели","text" to "Полный текст проекта")))
            repo.put(Note("career","edited","Свое название",mapOf("portfolioSource" to source.reference,"public" to "0")))
        }
        open("career",checkImage=false,ref=source.reference)
        ui.onNode(hasSetTextAction() and hasText("Свое название")).assertExists()
        input("Что получилось?","Работает")
        press("Сохранить в портфолио")
        recorded("career","result","Работает")
        val saved=runBlocking { repo.notes.first().single { it.module=="career" } }
        assertEquals("edited",saved.id)
        assertFalse(saved.fields.values.contains("Полный текст проекта"))
    }
    @Test fun careerPrefillsAProjectAndKeepsItsFilesOutOfTheExample() {
        val source=PortfolioSource("thesis","project")
        runBlocking {
            repo.put(Note("thesis","project","Проект сети",mapOf("goal" to "Проверить отказоустойчивость",
                "text" to "Полный текст проекта","slides" to "slides.pdf")))
        }
        open("career",checkImage=false,ref=source.reference)
        ui.onNode(hasSetTextAction() and hasText("Проект сети")).assertExists()
        ui.onNode(hasSetTextAction() and hasText("Проверить отказоустойчивость")).assertExists()
        press("Сохранить в портфолио")
        recorded("career","portfolioSource",source.reference)
        val saved=runBlocking { repo.notes.first().single { it.module=="career" } }
        assertEquals("Проверить отказоустойчивость",saved["problem"])
        assertFalse(saved.fields.values.any { it in setOf("Полный текст проекта","slides.pdf") })
    }
}
