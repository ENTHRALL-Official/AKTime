package ru.aktime.feature.guide

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.catch
import org.koin.compose.koinInject
import ru.aktime.core.designsystem.*
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.guide.*
import ru.aktime.core.model.*
import ru.aktime.core.navigation.*
import ru.aktime.core.preferences.*
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.NavKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.*
import android.net.Uri

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class Fixture:GuideRepository,Workbook {
    override val rooms=MutableStateFlow<List<GuideRoom>>(emptyList())
    override val answers=MutableStateFlow<List<GuideAnswer>>(emptyList())
    override val notes=MutableStateFlow<List<Note>>(emptyList())
    override suspend fun visit(id:String) {}
    override suspend fun favorite(id:String) { answers.value=answers.value.map { if(it.id==id)it.copy(favorite=!it.favorite) else it } }
    override suspend fun save(id:String) { answers.value=answers.value.map { if(it.id==id)it.copy(saved=!it.saved) else it } }
    override suspend fun refresh(documentId:String)=false
    override suspend fun download(documentId:String):Uri=error("offline")
    override suspend fun local(documentId:String):Uri?=null
    override suspend fun put(note:Note) {}
    override suspend fun remove(module:String,id:String) {}
    val created=mutableSetOf<String>()
    override suspend fun importTask(source:String,task:Assignment):Long { created+=source;return 1 }
}

private fun read(context:android.content.Context):List<GuideAnswer> {
    val json=context.assets.open("akt-guide.json").bufferedReader().use { it.readText() }
    return Json.decodeFromJsonElement(Json.parseToJsonElement(json).jsonObject.getValue("answers"))
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ru-w320dp-h690dp")
class GuideComposeTest {
    @get:Rule val rule=createComposeRule()
    @Test fun offlinePath() {
        val fixture=Fixture()
        val cards=read(ApplicationProvider.getApplicationContext())
        fixture.answers.value=cards
        val target=cards.first { it.id=="dorm-docs" }
        rule.setContent {
            val navigator=Navigator(rememberNavBackStack(GuideKey()))
            val key=navigator.stack.last() as GuideKey
            CompositionLocalProvider(LocalNavigator provides navigator,LocalRegistry provides Registry(listOf(Feature))) {
                AkTheme(Profile()) { GuideRoute(key,fixture,fixture) }
            }
        }
        rule.waitUntil(10000) {rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()}
        rule.onNode(hasSetTextAction()).performTextInput("общага")
        rule.waitUntil(10000) {rule.onAllNodesWithText(target.title).fetchSemanticsNodes().isNotEmpty()}
        rule.onNodeWithText(target.title).performClick()
        rule.onNodeWithText("Открыть оригинал").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("В избранное").performScrollTo().performClick()
        rule.onNodeWithText("Сохранить офлайн").performScrollTo().performClick()
        rule.waitUntil(10000) {fixture.answers.value.first { it.id==target.id }.let { it.saved && it.favorite }}
        rule.onNodeWithContentDescription("Назад").performClick()
        rule.onNodeWithText("Избранное").performClick()
        rule.onNodeWithText(target.title).assertExists()
    }
    @Test fun deletedQuestionGivesParentTopic() {
        val fixture=Fixture()
        fixture.answers.value=read(ApplicationProvider.getApplicationContext())
        val key=GuideKey("practice","removed")
        rule.setContent {
            val navigator=Navigator(rememberNavBackStack(GuideKey(),key))
            CompositionLocalProvider(LocalNavigator provides navigator,LocalRegistry provides Registry(listOf(Feature))) {
                AkTheme(Profile()) { GuideRoute(key,fixture,fixture) }
            }
        }
        rule.waitUntil(10000) {rule.onAllNodesWithText("Этот материал заменён.",substring=true).fetchSemanticsNodes().isNotEmpty()}
        rule.onNodeWithText(fixture.answers.value.first { it.topicId=="practice" }.title).assertExists()
    }
}
