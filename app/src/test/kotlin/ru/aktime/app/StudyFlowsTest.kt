package ru.aktime.app

import android.graphics.Bitmap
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
    private fun open(id:String) {
        val feature=app.registry.modules.single { it.id==id }
        val fixed=java.time.LocalDateTime.of(2026,12,17,20,0)
        org.koin.core.context.GlobalContext.get().declare<CollegeClock>(object:CollegeClock {
            override fun now()=fixed
            override val minutes=flowOf(fixed)
        },allowOverride=true)
        val now=fixed.toLocalDate()
        if(id=="changes") runBlocking {
            repo.put(Note(id,"test","Отмена · Математика",mapOf("kind" to "Отмена","before" to now.toString(),"date" to now.toString())))
        }
        ui.setContent {
            nav=Navigator(rememberNavBackStack(feature.root))
            CompositionLocalProvider(LocalNavigator provides nav, LocalRegistry provides app.registry) {
                AkTheme(Profile()) { Surface { feature.Screen(feature.root) } }
            }
        }
        ui.waitUntil(15000) { ui.onAllNodes(hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        ui.waitForIdle()
        if(id in listOf("support","contacts","commute","career")) {
            val marker=when(id) {
                "support"->"В избранном"
                "contacts"->"Избранное"
                "career"->"Где искать вакансии после выпуска?"
                else->"По какому адресу идут занятия?"
            }
            ui.waitUntil(12000) { ui.onAllNodesWithText(marker).fetchSemanticsNodes().isNotEmpty() }
        }
        ui.waitForIdle()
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
    @Test fun changes() { open("changes");press("Выход");assertEquals("commute",(nav.stack.last() as ModuleKey).id) }
    @Test fun catchup() {
        open("catchup");press("План восстановления");input("Пар в день","3")
        ui.onNodeWithText("3").assertExists()
    }
    @Test fun planner() {
        open("planner");input("Что сделать","Встреча");press("Встреча или перенос вручную")
        press("Закрепить");recorded("planner","fixed","true")
    }
    @Test fun debts() {
        open("debts");input("Работа","Зачёт");press("Добавить");recorded("debts","state","Выполнить")
        press("Записать этап")
    }
    @Test fun exams() {
        open("exams");input("Предмет","SQL");input("По одному вопросу в строке","Запрос")
        press("Сохранить");recorded("exams");press("Случайный билет");press("Знаю");recorded("exams","level/Запрос","Знаю")
    }
    @Test fun commute() {
        open("commute");input("Откуда","Дом");input("Дорога, мин","35");press("Сохранить маршрут");recorded("commute","minutes","35")
    }
    @Test fun shifts() { open("shifts");press("Добавить смены");recorded("shifts","start","16:30") }
    @Test fun thesis() {
        open("thesis");input("Тема","Сети");press("Создать");recorded("thesis")
        press("Тема утверждена");recorded("thesis","Тема утверждена","1")
    }
    @Test fun review() {
        open("review");input("Вопрос","Стандарт");input("Ответ","SQL");press("Добавить");recorded("review")
        press("Сверить ответ");press("Знаю · 4 дн.");recorded("review","step","4")
    }
    @Test fun support() { open("support");press("В избранном");recorded("support","star","1") }
    @Test fun contacts() { open("contacts");input("Справка, общага, пропуск, практика…","общага");press("Избранное");recorded("contacts","star","1") }
    @Test fun budget() {
        runBlocking { repo.put(Note("budgetPeriod","period","Срок",mapOf("2026-12-17" to "1"))) }
        open("budget");input("Рубли","3000,25");press("Добавить");recorded("budget","amount","300025")
    }
    @Test fun career() {
        open("career");input("Название для показа","База данных");input("Навыки через запятую","SQL")
        press("В портфолио");recorded("career");press("Разрешено показать в резюме");recorded("career","public","1")
    }
}
