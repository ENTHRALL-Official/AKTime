package ru.aktime.core.files.testing

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation3.runtime.rememberNavBackStack
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Rule
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import ru.aktime.core.designsystem.AkTheme
import ru.aktime.core.model.*
import ru.aktime.core.navigation.*
import ru.aktime.core.preferences.Profile

/** Только для тестов фич. Один составной экран, настоящий Navigator, изолированное хранилище. */
abstract class FlowFixture : Workbook, ScheduleRepository {
    @get:Rule val ui = createComposeRule()
    lateinit var navigator: Navigator
    override val notes = MutableStateFlow(emptyList<Note>())
    override val tasks = MutableStateFlow(emptyList<Assignment>())
    override val groups = MutableStateFlow(emptyList<CatalogItem>())
    val weeks = MutableStateFlow(emptyList<Week>())
    private val imports = mutableMapOf<String, Long>()

    override suspend fun put(note: Note) {
        notes.value = listOf(note) + notes.value.filterNot { it.id == note.id && it.module == note.module }
    }
    override suspend fun remove(module:String,id:String) {
        notes.value = notes.value.filterNot { it.id == id && it.module == module }
    }
    override suspend fun importTask(source:String,task:Assignment):Long {
        imports[source]?.let { return it }
        val id = tasks.value.size + 1L
        save(task.copy(id=id))
        imports[source] = id
        return id
    }
    override suspend fun save(task:Assignment) {
        tasks.value = listOf(task) + tasks.value.filterNot { it.id==task.id }
    }
    override suspend fun remove(task:Assignment) { tasks.value = tasks.value - task }
    override fun weeks(group:String,start:LocalDate,end:LocalDate) = weeks
    override suspend fun refresh(group:String,mondays:List<LocalDate>,force:Boolean) = false
    override suspend fun refreshCatalog() = false

    fun launchScreen(feature: ModuleFeature, key:ModuleKey=feature.root) {
        startKoin { modules(module {
            single<Workbook> { this@FlowFixture }
            single<ScheduleRepository> { this@FlowFixture }
        }) }
        ui.setContent {
            navigator=Navigator(rememberNavBackStack(feature.root))
            AkTheme(Profile()) { CompositionLocalProvider(LocalNavigator provides navigator) { feature.Screen(key) } }
        }
        ui.waitForIdle()
    }

    fun await(label:String) {
        ui.waitUntil(10000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
    }
    fun press(label:String) {
        await(label)
        ui.onNodeWithText(label).performScrollTo().performClick()
    }
    fun input(label:String,value:String) {
        ui.onNodeWithText(label).performScrollTo().performTextReplacement(value)
    }
    fun capture(id:String) {
        ui.waitForIdle()
        val bitmap=ui.onRoot().captureToImage().asAndroidBitmap()
        require(bitmap.width>0 && bitmap.height>0)
        File("build/visual-checks").apply { mkdirs() }
        File("build/visual-checks/$id.png").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
    }
    @After fun stop() = stopKoin()
}
