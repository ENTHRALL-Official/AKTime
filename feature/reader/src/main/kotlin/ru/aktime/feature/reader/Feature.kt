package ru.aktime.feature.reader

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
import kotlinx.coroutines.flow.*
import org.koin.compose.koinInject
import ru.aktime.core.common.MoscowClock
import ru.aktime.core.designsystem.*
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.files.*
import ru.aktime.core.model.*
import ru.aktime.core.preferences.*
import ru.aktime.core.navigation.*
import java.time.*
import java.util.UUID

import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

private val sizeOption = NumberOption("reader.scale","Размер текста",22,listOf(18,22,28,34))
private val spacing = NumberOption("reader.spacing","Межстрочный интервал, %",150,listOf(120,150,180,200))
private val contrast = Flag("reader.contrast","Чёрный текст на белом",false)
private val speed = NumberOption("reader.rate","Скорость чтения, %",100,listOf(60,80,100,120,150))
private val wireless = Flag("reader.wifi","Документы АКТ только по Wi-Fi",false)

internal fun paragraphs(value:String):List<String> = value.lines().map(String::trim)
    .filter(String::isNotBlank).flatMap { line -> line.chunked(2400) }

private fun token(text:String)=java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
    .joinToString("") { (it.toInt() and 255).toString(16).padStart(2,'0') }

object Feature : ModuleFeature("reader","Чтение и озвучка",Art.drawable.ic_visibility,
    "Чтение вслух и крупный текст из документов","Учёба","app",
    listOf(sizeOption,spacing,contrast,speed,wireless)) {
    @Composable override fun Screen(key: ModuleKey) {
        val book=koinInject<Workbook>()
        val all by book.notes.collectAsStateWithLifecycle(emptyList())
        val history=all.filter { it.module=="reader" }
        val ctx=LocalContext.current
        val scope=rememberCoroutineScope()
        val p=LocalProfile.current
        var open by rememberSaveable { mutableStateOf("") }
        var text by rememberSaveable { mutableStateOf(key.text.take(30000)) }
        var id by rememberSaveable { mutableStateOf("") }
        var name by rememberSaveable { mutableStateOf("") }
        var error by rememberSaveable { mutableStateOf("") }
        var loading by remember { mutableStateOf(false) }
        val current=history.find { it.id==open }
        fun start(body:String) {
            val keyId=token(id.ifBlank { body })
            val prev=history.firstOrNull { it.id==keyId }
            scope.launch {
                try {
                    book.put(Note("reader",keyId,name.ifBlank { body.lineSequence().firstOrNull()?.take(90).orEmpty() },
                        mapOf("file" to id,"text" to body,"line" to prev?.get("line").orEmpty(),
                            "voice" to prev?.get("voice").orEmpty())))
                    open=keyId
                } catch (_: Exception) { error="Не удалось сохранить текст. Выберите часть документа." }
            }
        }
        fun load() {
            loading=true
            error=""
            scope.launch {
                try {
                    val f=when {
                        key.ref.startsWith("https://") -> downloadGuide(ctx,key.ref,p[wireless])
                        key.ref.startsWith("content://") -> storeFile(ctx,android.net.Uri.parse(key.ref))
                        else -> StoredFile(localFile(ctx,key.ref).name,"Копия документа","",0L,"")
                    }
                    id=f.id;name=f.name
                } catch(e: Exception) { error=failure(e) }
                finally {loading=false}
            }
        }
        LaunchedEffect(key.ref) {
            if(open=="" && id=="" && key.ref.isNotBlank() && !key.ref.startsWith("https://")) load()
        }
        if(current!=null) {
            Reading(current,book) { open="";text="";id="";name="" }
        } else Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            if(history.isNotEmpty() && key.ref.isBlank() && key.text.isBlank()) {
                Text("Продолжить",style=MaterialTheme.typography.titleLarge)
                FileAction(history.first().title) { open=history.first().id }
            }
            if(key.ref.startsWith("https://") && id.isEmpty()) FileAction("Загрузить документ АКТ",!loading) { load() }
            PickFile("Выбрать фото или документ") { id=it.id;name=it.name;text="";error="" }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error.isNotBlank()) Text(error)
            if(id.isNotBlank()) {
                OpenFile(id,"Проверить оригинал")
                Text("Проверьте числа, формулы и порядок строк по оригиналу. Распознавание может ошибаться.")
                ExtractText(id,"Распознать на устройстве") { start(it) }
            }
            Field("Текст для чтения",text,true) { text=it }
            FileAction("Открыть текст",text.isNotBlank()) { start(text) }
            val older=if(key.ref.isBlank() && key.text.isBlank()) history.drop(1) else history
            if(older.isNotEmpty()) Text("История чтения",style=MaterialTheme.typography.titleLarge)
            older.forEach { note -> FileAction(note.title) { open=note.id } }
        }
    }
}

@Composable private fun Reading(note:Note,book:Workbook,close:()->Unit) {
    val nav=LocalNavigator.current
    val ctx=LocalContext.current
    val p=LocalProfile.current
    val scope=rememberCoroutineScope()
    val list=rememberLazyListState()
    val parts=remember(note["text"]) { paragraphs(note["text"]) }
    if(parts.isEmpty()) { FileAction("К материалам",action=close);return }
    var line by rememberSaveable(note.id) { mutableIntStateOf((note["line"].toIntOrNull() ?: 0).coerceIn(parts.indices)) }
    var scale by rememberSaveable { mutableIntStateOf(p[sizeOption]) }
    var leading by rememberSaveable { mutableIntStateOf(p[spacing]) }
    var high by rememberSaveable { mutableStateOf(p[contrast]) }
    var rate by rememberSaveable { mutableIntStateOf(p[speed]) }
    var voice by rememberSaveable(note.id) { mutableStateOf(note["voice"]) }
    var focus by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var engine by remember { mutableStateOf<TextToSpeech?>(null) }
    var voices by remember { mutableStateOf<List<String>>(emptyList()) }
    var playing by remember { mutableStateOf(false) }
    var issue by remember { mutableStateOf("") }
    val activeNote by rememberUpdatedState(note)
    fun mark(next:Int) {
        line=next
        scope.launch {
            try { book.put(activeNote.change("line" to next.toString(),"voice" to voice)) }
            catch (_:Exception) { issue="Не удалось сохранить позицию. Повторно выберите абзац." }
        }
    }
    fun stop() { playing=false;engine?.stop() }
    androidx.activity.compose.BackHandler { stop();close() }
    DisposableEffect(note.id) {
        var disposed=false
        var speaker:TextToSpeech?=null
        speaker=TextToSpeech(ctx.applicationContext) { status ->
            scope.launch {
                if(disposed) return@launch
                val t=speaker
                if(status!=TextToSpeech.SUCCESS || t==null) {
                    issue="Синтез речи недоступен. Можно читать с экрана."
                    return@launch
                }
                voices=t.voices.orEmpty().filter { it.locale.language=="ru" && !it.isNetworkConnectionRequired }
                    .map { it.name }.sorted()
                if(voices.isEmpty()) issue="Нет русского офлайн-голоса. Установите его в настройках синтеза речи Android."
                if (voice !in voices) voice=voices.firstOrNull().orEmpty()
                t.setOnUtteranceProgressListener(object:UtteranceProgressListener() {
                    override fun onStart(utteranceId:String?) {}
                    override fun onDone(utteranceId:String?) {
                        scope.launch {
                            if(!disposed && playing && utteranceId==line.toString()) {
                                if(line<parts.lastIndex) mark(line+1) else playing=false
                            }
                        }
                    }
                    @Deprecated("TTS callback")
                    override fun onError(utteranceId:String?) {
                        scope.launch { playing=false;issue="Не удалось озвучить. Выберите другой голос." }
                    }
                })
                engine=t
            }
        }
        onDispose { disposed=true;speaker.stop();speaker.shutdown() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { stop() }
    LaunchedEffect(playing,line,voice,rate) {
        list.scrollToItem(line)
        if(!playing) return@LaunchedEffect
        val t=engine ?: return@LaunchedEffect
        val selected=t.voices.orEmpty().firstOrNull { it.name==voice && !it.isNetworkConnectionRequired }
        if(selected==null || t.setVoice(selected)!=TextToSpeech.SUCCESS ||
            t.setSpeechRate(rate/100f)!=TextToSpeech.SUCCESS ||
            t.speak(parts[line],TextToSpeech.QUEUE_FLUSH,null,line.toString())==TextToSpeech.ERROR) {
            playing=false
            issue="Голос недоступен. Выберите установленный русский голос."
        }
    }
    val c=MaterialTheme.colorScheme
    val bg=if(high) Color.White else c.background
    val fg=if(high) Color.Black else c.onBackground
    Column(Modifier.fillMaxSize().padding(horizontal=12.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Action(Art.drawable.ic_arrow_back,"К списку чтения") {stop();close()}
            TextButton(onClick={focus=!focus},modifier=Modifier.weight(1f)) { Text(if(focus) "Панель" else "${line+1} / ${parts.size}") }
            Button(onClick={
                when {
                    playing -> stop()
                    voices.isNotEmpty() -> { issue="";playing=true }
                    else -> settings=true
                }
            },enabled=voices.isNotEmpty() || issue.isNotBlank()) {
                Text(if(playing)"Пауза" else if(voices.isEmpty() && issue.isNotBlank()) "Настроить голос" else "Слушать")
            }
            if(!focus) Action(Art.drawable.ic_tune,"Параметры чтения") {stop();settings=true}
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().background(bg),state=list) {
            items(parts.size,key={it},contentType={"paragraph"}) { i ->
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clickable {stop();mark(i)}
                    .semantics { selected=i==line;stateDescription="Абзац ${i+1}" }
                    .background(if(i==line) c.primary.copy(alpha=.18f) else Color.Transparent)
                    .padding(12.dp)) {
                    if(i==line) Text("› ",fontSize=scale.sp,color=fg)
                    Text(parts[i],color=fg,fontSize=scale.sp,lineHeight=(scale*leading/100).sp)
                }
            }
        }
        if(!focus) Row(verticalAlignment=Alignment.CenterVertically) {
            Action(Art.drawable.ic_chevron_left,"Предыдущий абзац",line>0) {stop();mark(line-1)}
            if("materials" !in p[Opt.hidden]) TextButton(onClick={stop();nav.push(ModuleKey("materials",text=parts[line]))},
                modifier=Modifier.weight(1f)) {Text("В материалы")}
            else Spacer(Modifier.weight(1f))
            Action(Art.drawable.ic_chevron_right,"Следующий абзац",line<parts.lastIndex) {stop();mark(line+1)}
        }
        if(!focus && note["file"].isNotBlank()) OpenFile(note["file"],"Сверить с оригиналом")
        if(issue.isNotBlank()) TextButton(onClick={settings=true}) { Text("Проблема при чтении · подробнее") }
    }
    if(settings) AlertDialog(onDismissRequest={settings=false},title={Text("Параметры чтения")},
        confirmButton={TextButton(onClick={settings=false}) {Text("Готово")}},
        text={Column(Modifier.verticalScroll(rememberScrollState())) {
            if(issue.isNotBlank()) Text(issue)
            Text("Размер · $scale")
            Slider(scale.toFloat(),{scale=it.toInt()},valueRange=16f..42f)
            Text("Интервал · $leading %")
            Slider(leading.toFloat(),{leading=it.toInt()},valueRange=110f..225f)
            FileAction(if(high)"Использовать тему" else "Усилить контраст") {high=!high}
            Text("Скорость · $rate %")
            Slider(rate.toFloat(),{rate=it.toInt()},valueRange=50f..175f)
            if(voices.isNotEmpty()) {
                Text("Русский · без сети")
                voices.forEachIndexed { i,option ->
                    FileAction((if(option==voice) "✓ " else "")+"Голос ${i+1}") { voice=option;mark(line) }
                }
                FileAction("Послушать пример") {
                    val speaker=engine
                    val v=speaker?.voices?.firstOrNull { it.name==voice && !it.isNetworkConnectionRequired }
                    if(speaker==null || v==null || speaker.setVoice(v)!=TextToSpeech.SUCCESS ||
                        speaker.setSpeechRate(rate/100f)!=TextToSpeech.SUCCESS ||
                        speaker.speak("Сегодня читаем материалы к следующей паре.",TextToSpeech.QUEUE_FLUSH,null,"preview")==TextToSpeech.ERROR)
                        issue="Не удалось воспроизвести пример"
                }
            }
            FileAction(if(focus) "Вернуть панели" else "Скрыть панели") { focus=!focus;settings=false }
            SelectionContainer { Text(parts[line]) }
        }})
}
