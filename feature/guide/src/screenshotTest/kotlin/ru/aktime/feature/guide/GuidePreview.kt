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

import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest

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

@Composable private fun Screen(route:GuideKey) {
    val context=LocalContext.current
    val data=remember { read(context) }
    val fixture=remember { Fixture() }
    val navigator=Navigator(rememberNavBackStack(GuideKey(),route))
    CompositionLocalProvider(LocalNavigator provides navigator,LocalRegistry provides Registry(listOf(Feature))) {
        AkTheme(Profile()) {
            Surface(color=MaterialTheme.colorScheme.background) {
                GuideContent(route,fixture,fixture,data) {}
            }
        }
    }
}

@PreviewTest
@Preview(widthDp=390,heightDp=780,locale="ru")
@Composable fun GuideHome()=Screen(GuideKey())

@PreviewTest
@Preview(widthDp=340,heightDp=780,locale="ru",fontScale=1.35f)
@Composable fun LongReply()=Screen(GuideKey("practice","practice-submit"))
