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
import androidx.compose.foundation.lazy.*
import org.koin.dsl.module
import org.koin.dsl.navigation3.navigation

object Feature : AkFeature {
    override val id="guide"
    override val title="Справочник АКТ"
    override val icon=Art.drawable.ic_menu_book
    override val root=GuideKey()
    override val tab=null
    override val defaultOrder=95
    override val isRequired=true
    override val settings=emptyList<Option<*>>()
    override val koinModule=module {
        single<GuideRepository> { GuideStore.open(get<android.content.Context>()) }
        navigation<GuideKey> { key -> GuideRoute(key) }
    }
}

@Composable
internal fun GuideRoute(key:GuideKey, repo:GuideRepository=koinInject(),book:Workbook=koinInject()) {
    var retries by remember { mutableIntStateOf(0) }
    val stream=remember(repo,retries) { repo.answers.catch { emit(emptyList()) } }
    val catalog by stream.collectAsStateWithLifecycle(null)
    GuideContent(key,repo,book,catalog) { retries++ }
}

@Composable fun GuideContent(key:GuideKey,repo:GuideRepository,book:Workbook,list:List<GuideAnswer>?,retry:()->Unit) {
    val nav=LocalNavigator.current
    val question=list?.firstOrNull { a -> if(key.questionId.isNotEmpty()) a.id==key.questionId else a.documentId==key.documentId }
    val topic=key.topicId.takeIf { it in guideTopics }.orEmpty()
    val title=guideTopics[question?.topicId ?: topic] ?: Feature.title
    Column(Modifier.widthIn(max=860.dp).fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min=60.dp).padding(horizontal=12.dp),
            verticalAlignment=Alignment.CenterVertically) {
            if(nav.stack.size>1) Action(Art.drawable.ic_arrow_back,"Назад",onClick=nav::back)
            Text(title,Modifier.weight(1f).padding(8.dp).semantics { heading() },
                style=MaterialTheme.typography.titleLarge)
            if(key!=GuideKey()) Action(Art.drawable.ic_search,"Поиск по справочнику") { nav.push(GuideKey()) }
        }
        when {
            list==null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            list.isEmpty() -> Empty("Не удалось открыть справочник",Art.drawable.ic_menu_book,
                action="Повторить",onClick=retry)
            question!=null -> Answer(question,list,repo,book)
            else -> Questions(list,topic,key.questionId.isNotBlank() || key.documentId.isNotBlank() || topic!=key.topicId)
        }
    }
}

private val quick=listOf("schedule-changes","practice-submit","exams-retake","support-social","dorm-docs")
private val tabs=listOf("Вопросы","Избранное","Недавние","Офлайн")

@Composable
private fun Questions(list:List<GuideAnswer>,topic:String,missing:Boolean) {
    val nav=LocalNavigator.current
    var query by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val base=list.filter { topic.isEmpty() || it.topicId==topic }
    val first=remember(list,topic) {
        if(topic.isEmpty()) quick.mapNotNull { id -> base.find { it.id==id } } else base
    }
    val results by produceState<List<GuideAnswer>?>(first,base,query,tab) {
        value=withContext(Dispatchers.Default) {
            val entries=when(tab) {
                1 -> base.filter { it.favorite }
                2 -> base.filter { it.recent>0 }.sortedByDescending { it.recent }
                3 -> base.filter { it.saved || it.savedOriginal }
                else -> if(query.isBlank() && topic.isEmpty()) quick.mapNotNull { id -> base.find { it.id==id } } else base
            }
            if(query.isBlank()) entries else GuideSearch(entries).find(query)
        }
    }
    val state=rememberLazyListState()
    var previous by rememberSaveable { mutableStateOf(query+tab) }
    LaunchedEffect(query,tab) {
        if(previous!=query+tab) { state.scrollToItem(0); previous=query+tab }
    }
    val pulse=rememberPulse()
    LazyColumn(Modifier.fillMaxSize(),state=state,contentPadding=PaddingValues(start=16.dp,end=16.dp,bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        item("search","search") {
            OutlinedTextField(query,{query=it.take(180)},Modifier.fillMaxWidth().tourAnchor("guide/search"),label={ Text("Что хочешь узнать?") },
                singleLine=true,leadingIcon={ Glyph(Art.drawable.ic_search) },trailingIcon={
                    if(query.isNotEmpty()) Action(Art.drawable.ic_close,"Очистить поиск") {query=""}
                })
        }
        item("filters","filters") {
            FlowRow(Modifier.fillMaxWidth(),maxItemsInEachRow=2,
                horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                tabs.forEachIndexed { i,s ->
                    FilterChip(tab==i,{pulse();tab=i},{Text(s)},Modifier.weight(1f).heightIn(min=48.dp))
                }
            }
        }
        if(missing) item("missing","notice") { Text("Этот материал заменён. Выберите вопрос из раздела.") }
        val values=results
        val browse=query.isBlank() && tab==0 && topic.isEmpty()
        if(browse) item("fast","heading") { Section("Быстрые вопросы") }
        if(tab==3) item("offline","info") {
            Text("Все короткие ответы доступны без сети. Здесь собраны отмеченные ответы и загруженные оригиналы.")
        }
        when {
            values==null -> item("loading","loading") { LinearProgressIndicator() }
            values.isEmpty() -> item("empty","empty") {
                Panel(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(if(tab==0) "Совпадений нет. Попробуйте «общага» или «долг»." else "Здесь пока нет ответов")
                        TextButton({query="";tab=0}) { Text("Показать вопросы") }
                        TextButton({nav.push(GuideKey("forms"))}) { Text("Куда обратиться") }
                    }
                }
            }
            else -> items(values,key={it.id},contentType={"question"}) { a ->
                QuestionRow(a.title,buildList {
                    if(topic.isEmpty()) guideTopics[a.topicId]?.let(::add)
                    if(a.favorite) add("В избранном")
                    if(a.saved) add("Сохранено")
                    if(a.savedOriginal) add(if(a.archived)"Старая копия" else "Оригинал офлайн")
                    if(a.stale) add("Нужно уточнить")
                }.joinToString(" · ")) { pulse();nav.push(GuideKey(a.topicId,a.id)) }
            }
        }
        if(browse) {
            item("all","heading") { Section("Темы") }
            items(guideTopics.keys.toList(),key={"topic/"+it},contentType={"topic"}) { id ->
                QuestionRow(guideTopics.getValue(id),"") {pulse();nav.push(GuideKey(id))}
            }
        }
    }
}

@Composable internal fun QuestionRow(label:String,detail:String,action:()->Unit) {
    Panel(Modifier.fillMaxWidth().clickable(onClick=action)) {
        Row(Modifier.fillMaxWidth().heightIn(min=56.dp).padding(16.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label,style=MaterialTheme.typography.titleMedium)
                if(detail.isNotBlank()) Text(detail,Modifier.padding(top=4.dp),
                    style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Glyph(Art.drawable.ic_chevron_right)
        }
    }
}
@Composable internal fun Section(text:String) {
    Text(text,Modifier.padding(top=8.dp).semantics { heading() },style=MaterialTheme.typography.titleLarge)
}
