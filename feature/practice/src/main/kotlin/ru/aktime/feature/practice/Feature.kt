package ru.aktime.feature.practice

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

private val pictures = Flag("practice.pictures","Включать фотографии в экспорт",false)
private val weekdays = Flag("practice.weekdays","Проверять только будние дни",true)
private val types = listOf("Учебная","Производственная","Преддипломная")
private val checklist = listOf("Дневник","Отчёт","Аттестационный лист","Характеристика","Сверено с программой")

internal fun missing(start: LocalDate, end: LocalDate, data: List<Note>, business: Boolean): List<LocalDate> {
    val recorded = data.map { it["date"] }.toSet()
    return generateSequence(start) { it.plusDays(1) }.takeWhile { it <= end }
        .filter { (!business || it.dayOfWeek.value <= 5) && it.toString() !in recorded }.toList()
}

internal fun paper(practice: Note, rows: List<Note>, photos: Boolean) = Paper("Дневник практики · черновик",
    listOf(practice["type"],practice.title, "${practice["start"]} — ${practice["end"]}",
        practice["mentor"].takeIf(String::isNotBlank)?.let { "Руководитель · $it" }.orEmpty(), practice["notes"],
        "Личный учёт. Сверьте записи с бланком колледжа. Отметки не заменяют подписи.").filter(String::isNotBlank),
    rows.sortedBy { it["date"] }.map { row ->
        val minutes = row["minutes"].toIntOrNull() ?: 0
        Entry(row["date"],row.title,"${minutes/60} ч ${minutes%60} мин",
            if (row["signed"]=="true") "По отметке студента" else "Нужна",row["remark"],if (photos) row["photo"] else "")
    })

internal fun practiceDate(value: String?): LocalDate? =
    value?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.takeIf { it.year in 1..9999 }

internal fun practicePeriod(start: String, end: String): ClosedRange<LocalDate>? {
    val first = practiceDate(start) ?: return null
    val last = practiceDate(end) ?: return null
    return (first..last).takeIf { last in first..first.plusYears(2) }
}

object Feature : ModuleFeature("practice","Практика",Art.drawable.ic_event_available,
    "Дневник, часы, подписи и подготовка отчёта","Учёба","practice",listOf(pictures,weekdays)) {
    @Composable override fun Screen(key: ModuleKey) {
        val book = koinInject<Workbook>()
        val all by book.notes.collectAsStateWithLifecycle(emptyList())
        val list = all.filter { it.module=="practice" }
        val scope = rememberCoroutineScope()
        val nav = LocalNavigator.current
        val p = LocalProfile.current
        val today = MoscowClock.now().toLocalDate()
        var edit by rememberSaveable { mutableStateOf("") }
        var selected by rememberSaveable { mutableStateOf(key.ref) }
        val practice = list.firstOrNull { it.id==selected } ?: list.firstOrNull { today.toString() in it["start"]..it["end"] } ?: list.firstOrNull()
        var error by rememberSaveable { mutableStateOf("") }
        var report by rememberSaveable { mutableStateOf(false) }
        var rowId by rememberSaveable { mutableStateOf("") }
        androidx.activity.compose.BackHandler(enabled=edit.isNotBlank() || report) {
            if (edit.isNotBlank()) edit="" else report=false
        }
        fun save(note: Note) {
            scope.launch {
                try {
                    book.put(note)
                    if(note.module=="practice") selected=note.id
                    edit=""
                    error=""
                } catch (e: Exception) { error="Не удалось сохранить. Повторите." }
            }
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if (error.isNotBlank()) Text(error)
            if (edit=="create" || edit=="profile") {
                ProfileForm(if (edit=="create") null else practice,today,{edit=""},::save)
            } else if (edit=="entry" && practice!=null && practicePeriod(practice["start"],practice["end"])!=null) {
                DiaryForm(practice,all.firstOrNull { it.module=="diary" && it.id==rowId },today,{edit=""},::save)
            } else {
                if(practice==null) FileAction("Добавить практику") { edit="create";report=false }
                if (list.size>1) list.forEach { item ->
                    FileAction(item.title + " · " + item["start"], selected!=item.id) { selected=item.id;report=false }
                }
                if(practice==null) {
                    Text("Укажите период и организацию. Затем добавьте фактические работы по дням.")
                    FileAction("Что нужно сдать?") { nav.push(GuideKey("practice","practice-submit")) }
                }
                else key(practice.id) {
                    val rows=all.filter { it.module=="diary" && it["practice"]==practice.id }.sortedBy { it["date"] }
                    val total=rows.sumOf { it["minutes"].toIntOrNull() ?: 0 }
                    Text(practice.title,style=MaterialTheme.typography.headlineSmall)
                    val period=remember(practice) { practicePeriod(practice["start"],practice["end"]) }
                    if(period==null) {
                        Text("Проверьте даты практики. Дневник сохранён.")
                        FileAction("Изменить практику") { edit="profile";report=false }
                        FileAction("Что нужно сдать?") { nav.push(GuideKey("practice","practice-submit")) }
                    } else {
                        var tab by rememberSaveable { mutableStateOf("Дневник") }
                        Button(onClick={rowId="";edit="entry";report=false;tab="Дневник"},
                            modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)) { Text(if(today in period) "Записать сегодня" else "Записать день") }
                        Text(listOf(practice["type"],"${period.start} — ${period.endInclusive}").filter(String::isNotBlank).joinToString(" · "))
                        if(practice["mentor"].isNotBlank()) Text(practice["mentor"])
                        if(practice["contact"].isNotBlank()) Text(practice["contact"])
                        if(practice["notes"].isNotBlank()) Text(practice["notes"])
                        Text("${total/60} ч ${total%60} мин · без подписи ${rows.count { it["signed"]!="true" }}",
                            color=MaterialTheme.colorScheme.primary)
                        val gaps=remember(practice,rows,today,p[weekdays]) {
                            missing(period.start,minOf(today,period.endInclusive),rows,p[weekdays])
                        }
                        if(gaps.isNotEmpty()) Text("Без записи · ${gaps.size} дн. · ${gaps.take(12).joinToString()}"+
                            if (gaps.size>12) " и ещё ${gaps.size-12}" else "")
                        FileAction("Изменить практику") { edit="profile";report=false }
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                            listOf("Дневник","Комплект","Отчёт").forEach { name ->
                                FilterChip(tab==name,{tab=name;report=false},{Text(name)})
                            }
                        }
                        if(tab=="Комплект") {
                        FileAction("Что нужно сдать?") { nav.push(GuideKey("practice","practice-submit")) }
                        FileAction("График практики") {
                            nav.push(GuideKey("practice",if(practice["type"]=="Учебная") "practice-training" else "practice-industry"))
                        }
                        Text("Мой комплект",style=MaterialTheme.typography.titleLarge)
                        (checklist + practice["stages"].lines().filter { it.isNotBlank() }).distinct().forEach { label ->
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Checkbox(practice["ready:$label"]=="true",{ checked ->
                                    save(practice.change("ready:$label" to checked.toString()))
                                },Modifier.semantics { contentDescription=label })
                                Text(label)
                            }
                        }
                        }
                        if(tab=="Дневник") rows.asReversed().forEach { item ->
                            Panel(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(item["date"]+" · "+item["minutes"]+" мин",style=MaterialTheme.typography.titleMedium)
                                    Text(item.title)
                                    if(item["remark"].isNotBlank()) Text(item["remark"])
                                    Text(if (item["signed"]=="true") "Подпись отмечена" else "Проверить подпись")
                                    if (item["photo"].isNotEmpty()) OpenFile(item["photo"],"Фото")
                                    FileAction("Исправить запись") { rowId=item.id;edit="entry";report=false }
                                }
                            }
                        }
                        if(tab=="Отчёт") FileAction("Что нужно сдать?") { nav.push(GuideKey("practice","practice-submit")) }
                        if(tab=="Отчёт" && rows.isEmpty()) Text("Сначала добавьте запись в дневник")
                        if (tab=="Отчёт" && rows.isNotEmpty()) {
                            var cover by rememberSaveable { mutableStateOf(false) }
                            FileAction("Заполнить титульный лист АКТ") { cover=!cover }
                            if (cover) CoverForm(practice,p.name)
                            if("career" !in p[Opt.hidden]) FileAction("Выбрать проект для портфолио") { nav.push(ModuleKey("career")) }
                            FileAction(if(report) "Свернуть черновик" else "Проверить перед экспортом") { report=!report }
                            if(report) {
                                val draft=paper(practice,rows,p[pictures])
                                Text(draft.title,style=MaterialTheme.typography.titleLarge)
                                draft.lines.forEach { Text(it) }
                                draft.rows.forEach { row -> Text(row.cells().joinToString(" · ")) }
                                Text("Фотографий в файле · ${draft.rows.count { it.photo.isNotBlank() }}")
                                ExportPaper("Дневник практики",draft,true)
                                ExportPaper("Дневник практики",draft)
                            }
                        }
                    }
                }
                if(practice!=null) FileAction("Добавить практику") { edit="create";report=false }
                FileAction("Где взять договор?") { nav.push(GuideKey("practice","practice-contract")) }
                FileAction("Графики АКТ") { nav.push(GuideKey("schedule")) }
                FileAction("Титульный лист отчёта") { nav.push(GuideKey("projects","projects-report")) }
            }
        }
    }
}

@Composable private fun CoverForm(practice:Note,group:String) {
    val guide=koinInject<ru.aktime.core.guide.GuideRepository>()
    val answers by guide.answers.collectAsStateWithLifecycle(emptyList())
    val form=answers.find { it.id=="projects-report" }
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    val nav=LocalNavigator.current
    var org by rememberSaveable { mutableStateOf(practice.title) }
    var specialty by rememberSaveable { mutableStateOf("") }
    var cohort by rememberSaveable { mutableStateOf(group) }
    var module by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val launch=androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document")) { uri ->
        if (uri!=null && form!=null) scope.launch {
            busy=true
            try {
                val original=guide.local(form.documentId) ?: guide.download(form.documentId)
                exportCover(ctx,original,uri,CoverFields(org,specialty,cohort,module))
                status="Сохранено. Проверьте размещение текста в редакторе."
            } catch(e:Exception) { status=failure(e) } finally { busy=false }
        }
    }
    Text("Технический отчёт · черновик. Подписи и даты останутся пустыми. Бланк загрузится из справочника.")
    Field("Организация в отчёте",org) { org=it }
    Field("Специальность",specialty) { specialty=it }
    Field("Группа",cohort) { cohort=it }
    Field("ПМ · две цифры",module) { module=it.filter { ch -> ch in '0'..'9' }.take(2) }
    if(form!=null && !form.needsReview(MoscowClock.now().toLocalDate())) {
        FileAction(if(busy)"Подготовка…" else "Сохранить титульный лист DOCX",
            !busy && org.isNotBlank() && specialty.isNotBlank() && cohort.isNotBlank() && module.length==2) {
            runCatching { launch.launch("Технический отчёт ПМ.$module.docx") }.onFailure { status=failure(it) }
        }
    } else Text("Проверьте действующую редакцию в справочнике.")
    FileAction("Проверить бланк") { nav.push(GuideKey("projects","projects-report")) }
    if(status.isNotBlank()) Text(status)
}

@Composable private fun ProfileForm(note:Note?,today:LocalDate,cancel:()->Unit,save:(Note)->Unit) {
    var org by rememberSaveable { mutableStateOf(note?.title.orEmpty()) }
    var type by rememberSaveable { mutableStateOf(note?.get("type")?.takeIf { it in types } ?: types.first()) }
    var start by rememberSaveable { mutableStateOf(note?.get("start") ?: today.toString()) }
    var end by rememberSaveable { mutableStateOf(note?.get("end") ?: today.toString()) }
    var mentor by rememberSaveable { mutableStateOf(note?.get("mentor").orEmpty()) }
    var contact by rememberSaveable { mutableStateOf(note?.get("contact").orEmpty()) }
    var notes by rememberSaveable { mutableStateOf(note?.get("notes").orEmpty()) }
    var stages by rememberSaveable { mutableStateOf(note?.get("stages").orEmpty()) }
    var pick by rememberSaveable { mutableStateOf("") }
    val nav=LocalNavigator.current
    types.forEach { item ->
        Row(verticalAlignment=Alignment.CenterVertically) {
            RadioButton(item==type,{type=item},Modifier.semantics { contentDescription=item })
            Text(item)
        }
    }
    Field("Организация",org) { org=it }
    FileAction("Начало · "+(practiceDate(start)?.toString() ?: "Выбрать")) { pick="start" }
    FileAction("Конец · "+(practiceDate(end)?.toString() ?: "Выбрать")) { pick="end" }
    val valid = remember(start,end) { practicePeriod(start,end)!=null }
    if(!valid) Text("Укажите период от одного дня до двух лет")
    Field("Руководитель",mentor) { mentor=it }
    Field("Контакт для себя",contact) { contact=it }
    Field("Этапы, по одному в строке",stages,true) { stages=it }
    Field("Замечания",notes,true) { notes=it }
    FileAction("Что нужно сдать?") { nav.push(GuideKey("practice","practice-submit")) }
    FileAction("Сохранить практику",org.isNotBlank() && valid) {
        val base=note ?: Note("practice",UUID.randomUUID().toString(),org)
        save(base.copy(title=org.trim()).change("type" to type,"mentor" to mentor,"contact" to contact,"notes" to notes,
            "stages" to stages,"start" to start,"end" to end))
    }
    FileAction("Отмена",action=cancel)
    if(pick.isNotEmpty()) DateDialog(practiceDate(if(pick=="start") start else end) ?: today,{pick=""}) {
        if(pick=="start") start=it.toString() else end=it.toString()
        pick=""
    }
}

@Composable private fun DiaryForm(practice:Note,note:Note?,today:LocalDate,cancel:()->Unit,save:(Note)->Unit) {
    var date by rememberSaveable { mutableStateOf(note?.get("date") ?: today.toString().coerceIn(practice["start"],practice["end"])) }
    var work by rememberSaveable { mutableStateOf(note?.title.orEmpty()) }
    var duration by rememberSaveable { mutableStateOf(note?.get("minutes").orEmpty()) }
    var remark by rememberSaveable { mutableStateOf(note?.get("remark").orEmpty()) }
    var signed by rememberSaveable { mutableStateOf(note?.get("signed")=="true") }
    var photo by rememberSaveable { mutableStateOf(note?.get("photo").orEmpty()) }
    var pick by rememberSaveable { mutableStateOf(false) }
    FileAction("День · $date") { pick=true }
    val valid = practiceDate(date)!=null && date in practice["start"]..practice["end"] && date <= today.toString()
    if (!valid) Text("Выберите прошедший или текущий день внутри периода")
    Field("Выполненная работа",work,true) { work=it }
    Field("Минуты работы",duration) { duration=it.filter(Char::isDigit).take(4) }
    if (duration.isNotBlank() && duration.toIntOrNull() !in 1..1440) Text("Укажите от 1 до 1440 минут")
    Field("Замечания руководителя",remark,true) { remark=it }
    Row(verticalAlignment=Alignment.CenterVertically) {
        Checkbox(signed,{signed=it},Modifier.semantics { contentDescription="Подпись получена" })
        Text("Подпись получена")
    }
    PickFile("Добавить фото",images=true) { photo=it.id }
    if (photo.isNotEmpty()) { OpenFile(photo,"Проверить фото"); FileAction("Убрать фото") { photo="" } }
    FileAction("Сохранить запись",valid && work.isNotBlank() && duration.toIntOrNull() in 1..1440) {
        save(Note("diary",note?.id ?: UUID.randomUUID().toString(),work.trim(),mapOf("practice" to practice.id,
            "date" to date,"minutes" to duration,"photo" to photo,"remark" to remark,"signed" to signed.toString())))
    }
    FileAction("Отмена",action=cancel)
    if (pick) DateDialog(practiceDate(date) ?: today,{pick=false}) { date=it.toString();pick=false }
}
