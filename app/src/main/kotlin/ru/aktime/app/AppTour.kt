package ru.aktime.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import ru.aktime.core.designsystem.LocalRhythm
import ru.aktime.core.navigation.CatalogKey
import ru.aktime.core.navigation.GuideKey
import ru.aktime.core.navigation.ModuleKey
import ru.aktime.core.navigation.Registry

internal const val SimpleTour = "simple"
internal const val DetailedTour = "detailed"

internal data class TourStep(
    val screen: NavKey,
    val anchor: String,
    val title: String,
    val hint: String,
    val missingAnchorHint: String? = null
)

private val moduleHints = mapOf(
    "changes" to "Сравните расписание до и после замены. Здесь видны переносы, отмены и новые аудитории.",
    "planner" to "Посмотрите свободные окна между парами. Можно закрепить дело в подходящее время.",
    "widgets" to "Добавьте пары на рабочий стол телефона. Для каждого виджета можно выбрать день и оформление.",
    "catchup" to "Выберите период пропуска, чтобы увидеть пары, материалы и работы к сдаче.",
    "debts" to "Записывайте, что нужно сдать, и отмечайте, какие работы уже приняли.",
    "exams" to "Записывайте даты экзаменов и зачётов и распределяйте вопросы для подготовки.",
    "review" to "Повторяйте материал по карточкам и отмечайте, какие ответы дали с трудом.",
    "practice" to "Ведите дневник практики, проверяйте часы, подписи и документы.",
    "materials" to "Храните материалы отдельно по парам или предметам, чтобы быстрее их находить.",
    "reader" to "Откройте документ для чтения. Для озвучки проверьте, установлен ли русский голос Android.",
    "thesis" to "Следите за ближайшим этапом проекта, версиями и замечаниями.",
    "career" to "Соберите примеры своих работ и добавьте их в резюме.",
    "commute" to "Уточните корпус и аудиторию. Здесь можно учесть время в пути.",
    "shifts" to "Сверьте рабочие смены с парами и посмотрите, где они пересекаются.",
    "support" to "Посмотрите, какие стипендии и меры поддержки доступны и куда за ними обращаться.",
    "contacts" to "Найдите, к кому обратиться с вопросом. Проверьте контакты и первоисточник.",
    "budget" to "Оцените, сколько можно тратить в день до ближайшей выплаты.",
    "ai" to "Подключите свой API-ключ, задавайте вопросы по расписанию и настройкам и подтверждайте предложенные изменения."
)

internal fun tourSteps(mode: String, registry: Registry, enabled: Set<String>): List<TourStep> {
    val schedule = registry.tabs.first { it.id == "schedule" }.root
    val settings = registry.tabs.first { it.id == "settings" }.root
    val setup = TourStep(settings, "settings/tour", "Гайд",
        "Здесь можно заново выбрать простой или подробный гайд. Группа, подгруппа и ваши записи сохранятся.")
    val basics = listOf(
        TourStep(schedule, "tab/schedule", "Пары", "Открывайте эту вкладку, чтобы посмотреть расписание своей группы."),
        TourStep(schedule, "schedule/dates", "Сегодня, завтра или месяц",
            "Выберите «Завтра», чтобы посмотреть следующий день, или «Месяц», чтобы перейти к календарю."),
        TourStep(schedule, "schedule/pair", "Карточка пары",
            "Нажмите на пару, чтобы узнать время, кабинет и преподавателя.",
            "Когда загрузится расписание с занятиями, нажмите на пару, чтобы узнать время, кабинет и преподавателя.")
    )
    if (mode == SimpleTour) return basics + setup
    val today = registry.tabs.first { it.id == "today" }.root
    val tasks = registry.tabs.first { it.id == "tasks" }.root
    return basics + listOf(
        TourStep(today, "today/summary", "Сегодня", "Здесь видны ближайшее занятие, перемена и время до конца учебного дня."),
        TourStep(tasks, "tab/tasks", "Задания",
            "На время подробного гайда в меню доступны «Задания» и «Модули». Здесь можно вести список работ."),
        TourStep(tasks, "tasks/add", "Добавить задание",
            "Нажмите «+», чтобы добавить работу и указать срок. Готовую работу можно отметить выполненной."),
        TourStep(CatalogKey, "tab/catalog", "Модули", "Здесь собраны дополнительные инструменты AKTime."),
        TourStep(CatalogKey, "catalog/search", "Поиск по модулям",
            "Введите название модуля или вопрос о колледже.")
    ) + registry.modules.map { module ->
        val isEnabled = module.id in enabled
        TourStep(
            if (isEnabled) ModuleKey(module.id) else CatalogKey,
            if (isEnabled) "module/${module.id}" else "catalog/row/${module.id}",
            module.title,
            if (isEnabled) moduleHints[module.id] ?: module.description
            else "Модуль отключён. ${moduleHints[module.id] ?: module.description}"
        )
    } + listOf(
        TourStep(GuideKey(), "guide/search", "Справочник АКТ",
            "Введите вопрос о колледже. В ответах есть ссылки на источники."),
        setup
    )
}

@Composable
internal fun TourChooser(hasPreviousOffer: Boolean, close: () -> Unit, start: (String) -> Unit, reset: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Гайд по AKTime") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Выберите, с чего начать.")
                OutlinedButton({ start(SimpleTour) }, Modifier.fillMaxWidth()) { Text("Простой") }
                Text("Пары и основные настройки.")
                OutlinedButton({ start(DetailedTour) }, Modifier.fillMaxWidth()) { Text("Подробный") }
                Text("Основные экраны и все модули.")
                if (hasPreviousOffer) TextButton(reset) { Text("Сбросить гайд") }
            }
        },
        confirmButton = { TextButton(close) { Text("Пропустить") } }
    )
}

@Composable
internal fun TourOverlay(
    step: TourStep, index: Int, total: Int, bounds: Rect?, skip: () -> Unit, next: () -> Unit
) {
    val duration = LocalRhythm.current.ms
    val border = MaterialTheme.colorScheme.primary
    val outline by animateFloatAsState(if (bounds == null) 0f else 1f, tween(duration), label = "Подсветка")
    val hasBottomSpace = with(LocalDensity.current) { (bounds?.center?.y ?: 0f).toDp() }
    val insets = WindowInsets.safeDrawing
    BoxWithConstraints(Modifier.fillMaxSize().semantics { paneTitle = "Гайд" }) {
        Canvas(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
            val path = Path().apply { fillType = PathFillType.EvenOdd }
            path.addRect(Rect(0f, 0f, size.width, size.height))
            val radius = 14.dp.toPx()
            val hole = bounds?.inflate(4.dp.toPx())
            if (hole != null) path.addRoundRect(RoundRect(hole, CornerRadius(radius)))
            drawPath(path, Color.Black.copy(alpha = .72f))
            if (hole != null) drawRoundRect(
                border.copy(alpha = outline), hole.topLeft, hole.size,
                CornerRadius(radius), style = Stroke(2.dp.toPx())
            )
        }
        val tooltipAlignment = if (bounds != null && hasBottomSpace > maxHeight / 2) {
            Alignment.TopCenter
        } else Alignment.BottomCenter
        Surface(
            Modifier.align(tooltipAlignment).windowInsetsPadding(insets).padding(12.dp)
                .widthIn(max = 460.dp).fillMaxWidth().heightIn(max = maxHeight * .6f)
                .semantics { liveRegion = LiveRegionMode.Polite },
            shape = MaterialTheme.shapes.large, tonalElevation = 6.dp
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AnimatedContent(step, transitionSpec = {
                    fadeIn(tween(duration)) togetherWith fadeOut(tween(duration))
                }, label = "Подсказка") { current ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(current.title, style = MaterialTheme.typography.titleLarge)
                        Text(if (bounds == null) current.missingAnchorHint ?: current.hint else current.hint)
                    }
                }
                Text("Шаг ${index + 1} из $total", style = MaterialTheme.typography.labelMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(skip) { Text("Пропустить") }
                    Button(next) { Text(if (index == total - 1) "Готово" else "Далее") }
                }
            }
        }
    }
}
