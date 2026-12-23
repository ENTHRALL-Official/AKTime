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
    "Дневник, документы и работы для портфолио","Учёба","practice",listOf(pictures,weekdays)) {
    @Composable override fun Screen(key: ModuleKey) {
        val book=koinInject<Workbook>()
        val all by book.notes.collectAsStateWithLifecycle(emptyList())
        val profiles=all.filter { it.module=="practice" }
        val scope=rememberCoroutineScope()
        val nav=LocalNavigator.current
        val p=LocalProfile.current
        val today=MoscowClock.now().toLocalDate()
        val scroll=rememberScrollState()
        var edit by rememberSaveable { mutableStateOf("") }
        var selected by rememberSaveable { mutableStateOf(key.ref) }
        var rowId by rememberSaveable { mutableStateOf("") }
        var removing by rememberSaveable { mutableStateOf("") }
        var error by rememberSaveable { mutableStateOf("") }
        var saving by remember { mutableStateOf(false) }
        val practice=profiles.firstOrNull { it.id==selected }
            ?: profiles.firstOrNull { practicePeriod(it["start"],it["end"])?.contains(today)==true }
            ?: profiles.firstOrNull()
        var tab by rememberSaveable(practice?.id) { mutableStateOf("Дневник") }
        var report by rememberSaveable(practice?.id) { mutableStateOf(false) }
        var cover by rememberSaveable(practice?.id) { mutableStateOf(false) }
        val careerEnabled="career" !in p[Opt.hidden]
        LaunchedEffect(edit,tab,practice?.id) { scroll.scrollTo(0) }
        androidx.activity.compose.BackHandler(enabled=(!saving && edit.isNotBlank()) || report) {
            if(edit.isNotBlank()) edit="" else report=false
        }
        fun save(note:Note) {
            if(saving) return
            saving=true
            scope.launch {
                try {
                    book.put(note)
                    if(note.module=="practice") selected=note.id
                    edit=""
                    error=""
                } catch(e:CancellationException) { throw e }
                catch(_:Exception) { error="Не удалось сохранить. Повторите." }
                finally { saving=false }
            }
        }
        fun openEntry(id:String="") { rowId=id;edit="entry";tab="Дневник";report=false }

        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(16.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
            when {
                edit=="create" || edit=="profile" -> {
                    DayHero(icon,"Практика",if(edit=="create") "Новая практика" else "Изменить практику")
                    ProfileForm(if(edit=="create") null else practice,today,{ if(!saving) edit="" },::save)
                }
                edit=="entry" && practice!=null && practicePeriod(practice["start"],practice["end"])!=null -> {
                    DayHero(icon,practice.title,if(rowId.isBlank()) "Новая запись" else "Изменить запись")
                    DiaryForm(practice,all.firstOrNull { it.module=="diary" && it.id==rowId },today,{ if(!saving) edit="" },::save)
                }
                practice==null -> {
                    DayHero(icon,"Практика","Начните с места практики","Укажите организацию и даты. Дневник соберёт работы, часы и подписи.") {
                        Button({edit="create"}) { Text("Добавить практику") }
                    }
                    FileAction("Что нужно сдать?") { nav.push(GuideKey("practice","practice-submit")) }
                }
                else -> {
                    val rows=all.filter { it.module=="diary" && it["practice"]==practice.id }.sortedByDescending { it["date"] }
                    val period=practicePeriod(practice["start"],practice["end"])
                    val unsigned=rows.count { it["signed"]!="true" }
                    val total=rows.sumOf { it["minutes"].toIntOrNull() ?: 0 }
                    val dates=period?.let {
                        val from=it.start.relativeTo(today)
                        if(it.start==it.endInclusive) from else "$from — "+it.endInclusive.relativeTo(today)
                    }.orEmpty()
                    DayHero(icon,"Практика",practice.title,listOf(practice["type"],dates).filter(String::isNotBlank).joinToString(" · ")) {
                        if(period==null) {
                            Text("Проверьте даты практики. Дневник сохранён.")
                            FileAction("Изменить практику") { edit="profile";report=false }
                        } else {
                            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                DayBadge(practiceTime(total))
                                DayBadge("Без подписи · $unsigned")
                            }
                            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                if(today>=period.start) Button({openEntry()}) {
                                    Text(if(today in period) "Записать сегодня" else "Записать день")
                                }
                                if(careerEnabled && rows.isNotEmpty()) TextButton({
                                    nav.push(PortfolioSource("practice",practice.id).key)
                                }) { Text("Практику в портфолио") }
                            }
                        }
                    }
                    if(period!=null) {
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            listOf("Дневник","Комплект","Отчёт").forEach { label ->
                                FilterChip(tab==label,{ tab=label;report=false;cover=false },{ Text(label) })
                            }
                        }
                        when(tab) {
                            "Дневник" -> {
                                val gaps=remember(practice,rows,today,p[weekdays]) {
                                    missing(period.start,minOf(today,period.endInclusive),rows,p[weekdays])
                                }
                                if(rows.isEmpty()) Text("Здесь появятся выполненные работы.")
                                if(gaps.isNotEmpty()) Text("Без записи · "+gaps.size+" дн. · "+
                                    gaps.take(5).joinToString { it.relativeTo(today) }+
                                    if(gaps.size>5) " и ещё "+(gaps.size-5) else "")
                                rows.forEach { item -> key(item.id) {
                                    Panel(Modifier.fillMaxWidth(),color=MaterialTheme.colorScheme.surfaceContainerLow) {
                                        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                            Text(item.title,style=MaterialTheme.typography.titleLarge)
                                            Text(item["date"].displayDate(today)+" · "+practiceTime(item["minutes"].toIntOrNull() ?: 0),
                                                color=MaterialTheme.colorScheme.onSurfaceVariant)
                                            DayBadge(if(item["signed"]=="true") "Подпись отмечена" else "Проверить подпись")
                                            if(item["remark"].isNotBlank()) Text(item["remark"])
                                            if(item["photo"].isNotEmpty()) OpenFile(item["photo"],"Фото")
                                            FlowRow {
                                                if(careerEnabled) TextButton({nav.push(PortfolioSource("diary",item.id).key)}) {
                                                    Text("Работу в портфолио")
                                                }
                                                TextButton({openEntry(item.id)}) { Text("Исправить запись") }
                                                TextButton({removing=item.id}) { Text("Удалить запись") }
                                            }
                                        }
                                    }
                                } }
                            }
                            "Комплект" -> {
                                val labels=(checklist+practice["stages"].lines().filter(String::isNotBlank)).distinct()
                                val completed=labels.count { practice["ready:$it"]=="true" }
                                Panel(Modifier.fillMaxWidth(),color=MaterialTheme.colorScheme.surfaceContainerLow) {
                                    Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                        Text("Готово · $completed из "+labels.size,style=MaterialTheme.typography.titleLarge)
                                        LinearProgressIndicator(progress={ completed.toFloat()/labels.size },modifier=Modifier.fillMaxWidth())
                                        labels.forEach { label ->
                                            Row(verticalAlignment=Alignment.CenterVertically) {
                                                Checkbox(practice["ready:$label"]=="true",{ checked ->
                                                    save(practice.change("ready:$label" to checked.toString()))
                                                },Modifier.semantics { contentDescription=label })
                                                Text(label)
                                            }
                                        }
                                    }
                                }
                                FileAction("Что нужно сдать?") { nav.push(GuideKey("practice","practice-submit")) }
                                FileAction("График практики") {
                                    nav.push(GuideKey("practice",if(practice["type"]=="Учебная") "practice-training" else "practice-industry"))
                                }
                            }
                            else -> {
                                Text("Экспорт дневника",style=MaterialTheme.typography.titleLarge)
                                FileAction("Что нужно сдать?") { nav.push(GuideKey("practice","practice-submit")) }
                                if(rows.isEmpty()) Text("Сначала добавьте работу в дневник.")
                                else {
                                    FileAction(if(report) "Свернуть черновик" else "Проверить перед экспортом") { report=!report }
                                    if(report) {
                                        val preview=paper(practice,rows,p[pictures])
                                        Text(preview.title,style=MaterialTheme.typography.titleMedium)
                                        preview.lines.forEach { Text(it) }
                                        preview.rows.forEach { row -> Text(row.cells().joinToString(" · ")) }
                                        Text("Фотографий в файле · "+preview.rows.count { it.photo.isNotBlank() })
                                        ExportPaper("Дневник практики",preview,true)
                                        ExportPaper("Дневник практики",preview)
                                    }
                                    FileAction("Заполнить титульный лист АКТ") { cover=!cover }
                                    if(cover) CoverForm(practice,p.name)
                                }
                            }
                        }
                    }
                    if(profiles.size>1) {
                        var choose by rememberSaveable { mutableStateOf(false) }
                        FileAction("Другая практика") { choose=!choose }
                        if(choose) profiles.forEach { item ->
                            FileAction(item.title+" · "+item["start"].displayDate(today),item.id!=practice.id) {
                                selected=item.id
                                choose=false
                            }
                        }
                    }
                    FlowRow {
                        if(period!=null) TextButton({edit="profile";report=false}) { Text("Изменить практику") }
                        TextButton({edit="create";report=false}) { Text("Добавить практику") }
                    }
                }
            }
            if(edit.isBlank() && (practice==null || tab=="Комплект")) {
                FileAction("Где взять договор?") { nav.push(GuideKey("practice","practice-contract")) }
                FileAction("Графики АКТ") { nav.push(GuideKey("schedule")) }
                FileAction("Титульный лист отчёта") { nav.push(GuideKey("projects","projects-report")) }
            }
        }
        if(removing.isNotBlank()) AlertDialog(
            onDismissRequest={removing=""},
            title={Text("Удалить запись дневника?")},
            confirmButton={TextButton({
                val id=removing
                removing=""
                scope.launch {
                    try { book.remove("diary",id) }
                    catch(e:CancellationException) { throw e }
                    catch(_:Exception) { error="Не удалось удалить запись. Повторите." }
                }
            }) {Text("Удалить")}},
            dismissButton={TextButton({removing=""}) {Text("Отмена")}}
        )
    }
}

private fun practiceTime(minutes:Int):String = listOfNotNull(
    (minutes/60).takeIf { it>0 }?.let { "$it ч" },
    (minutes%60).takeIf { it>0 || minutes==0 }?.let { "$it мин" }
).joinToString(" ")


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
