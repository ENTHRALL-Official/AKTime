package ru.aktime.feature.ai

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import ru.aktime.core.ai.*
import ru.aktime.core.designsystem.*
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.navigation.*
import java.time.LocalDate

@Composable
internal fun AiScreen(
    key: ModuleKey,
    vm: AiViewModel = koinViewModel()
) {
    val profile = LocalProfile.current
    val registry = LocalRegistry.current
    val nav = LocalNavigator.current
    val profiles by vm.profiles.collectAsState()
    val activeProfileId by vm.activeProfileId.collectAsState()
    val threads by vm.threads.collectAsState()
    val thread by vm.activeThread.collectAsState()
    val runState by vm.runState.collectAsState()
    val notice by vm.notice.collectAsState()

    var showProviders by rememberSaveable(key.ref) { mutableStateOf(key.ref == "providers") }
    var showThreads by rememberSaveable { mutableStateOf(false) }
    var showProfileMenu by remember { mutableStateOf(false) }
    var showConsent by rememberSaveable { mutableStateOf(false) }
    var pendingSend by rememberSaveable { mutableStateOf("") }
    var input by rememberSaveable { mutableStateOf("") }
    var contextChip by rememberSaveable(key.ref, key.text) { mutableStateOf(buildContextLabel(key)) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val activeProfile = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.firstOrNull()
    val displayItems = remember(thread.messages) { groupChatTurns(thread.messages) }

    LaunchedEffect(displayItems.size, runState) {
        if (displayItems.isNotEmpty()) {
            listState.animateScrollToItem((displayItems.size - 1).coerceAtLeast(0))
        }
    }

    fun triggerSend(message: String) {
        val cleaned = message.trim()
        if (cleaned.isEmpty()) return
        if (activeProfile == null) {
            showProviders = true
            return
        }
        if (!profile[AiOptions.consentAccepted]) {
            pendingSend = cleaned
            showConsent = true
            return
        }
        vm.send(cleaned, registry, contextChip)
        input = ""
        contextChip = ""
    }

    if (showProviders) {
        ProvidersScreen(vm) { showProviders = false }
        return
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Header controls
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(
                onClick = { showThreads = true },
                modifier = Modifier.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text("Чаты (${threads.size})", maxLines = 1, softWrap = false)
            }
            Box(Modifier.weight(1f)) {
                OutlinedButton(
                    onClick = { if (profiles.isEmpty()) showProviders = true else showProfileMenu = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        activeProfile?.let { "${it.name} · ${it.model}" } ?: "Добавить ключ",
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                GlassDropdownMenu(showProfileMenu, { showProfileMenu = false }) {
                    profiles.forEach { p ->
                        DropdownMenuItem(
                            text = { Text((if (p.id == activeProfile?.id) "✓ " else "") + "${p.name} · ${p.model}") },
                            onClick = {
                                showProfileMenu = false
                                scope.launch { vm.selectProfile(p.id) }
                            }
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Управление провайдерами…") },
                        onClick = { showProfileMenu = false; showProviders = true }
                    )
                }
            }
            Action(Art.drawable.ic_add, "Новый чат") { vm.startNewChat() }
        }

        if (notice.isNotBlank()) {
            Panel(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.secondaryContainer) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(notice, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = vm::clearNotice) { Text("Ок") }
                }
            }
        }

        // Chat feed
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (displayItems.isEmpty() && runState !is AiRunState.Running) {
                item("empty") {
                    EmptyChatCard(
                        hasProvider = activeProfile != null,
                        onOpenProviders = { showProviders = true },
                        onQuickPrompt = ::triggerSend
                    )
                }
            }
            items(displayItems, key = { it.id }, contentType = { it.kind }) { item ->
                when (item) {
                    is DisplayItem.User -> UserBubble(item.message)
                    is DisplayItem.AssistantTurn -> AssistantTurnBlock(
                        turn = item,
                        busy = runState is AiRunState.Running,
                        onApply = { msgId, selected -> vm.applyPlan(msgId, selected, registry) },
                        onReject = { msgId -> vm.rejectPlan(msgId, registry) },
                        onUndo = { msgId -> vm.undoPlan(msgId, registry) },
                        onNavigate = { s -> navigateSuggestion(s, nav, registry) }
                    )
                }
            }
            val running = runState as? AiRunState.Running
            if (running != null) {
                item("streaming") {
                    StreamingBubble(running)
                }
            }
        }

        // Incoming context chip
        if (contextChip.isNotBlank()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                InputChip(
                    selected = true,
                    onClick = { contextChip = "" },
                    modifier = Modifier.weight(1f, fill = false),
                    shape = RoundedCornerShape(16.dp),
                    label = {
                        Text(
                            "Контекст: $contextChip",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    trailingIcon = { Glyph(Art.drawable.ic_close, label = "Убрать контекст") }
                )
            }
        }

        // Composer
        val isRunning = runState is AiRunState.Running
        val awaiting = runState is AiRunState.AwaitingConfirmation
        val colors = MaterialTheme.colorScheme
        Row(
            Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                enabled = !isRunning && !awaiting,
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.surfaceContainerLow.copy(alpha = 0.72f),
                    unfocusedContainerColor = colors.surfaceContainerLow.copy(alpha = 0.56f),
                    disabledContainerColor = colors.surfaceContainerLow.copy(alpha = 0.4f),
                    unfocusedBorderColor = colors.outlineVariant.copy(alpha = 0.6f)
                ),
                placeholder = {
                    Text(
                        if (awaiting) "Подтвердите план выше" else "Спросите ИИ…",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                maxLines = 4
            )
            if (isRunning) {
                Button(onClick = vm::stop, modifier = Modifier.heightIn(min = 52.dp)) { Text("Стоп") }
            } else {
                FilledIconButton(
                    onClick = { triggerSend(input) },
                    enabled = !awaiting && input.isNotBlank(),
                    modifier = Modifier.size(52.dp)
                ) {
                    Glyph(Art.drawable.ic_arrow_upward, label = "Отправить", tint = LocalContentColor.current)
                }
            }
        }
    }

    if (showThreads) {
        GlassAlertDialog(
            onDismissRequest = { showThreads = false },
            title = { Text("Диалоги ИИ") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ showThreads = false; vm.startNewChat() }, Modifier.fillMaxWidth()) { Text("Новый чат") }
                    if (threads.isEmpty()) Text("Сохранённых диалогов пока нет.")
                    threads.forEach { t ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = {
                                    showThreads = false
                                    contextChip = ""
                                    vm.openThread(t)
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    t.title,
                                    modifier = Modifier.fillMaxWidth(),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Start
                                )
                            }
                            Action(Art.drawable.ic_delete, "Удалить чат") { vm.deleteThread(t.id) }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ showThreads = false }) { Text("Закрыть") } }
        )
    }

    if (showConsent) {
        GlassAlertDialog(
            onDismissRequest = { showConsent = false; pendingSend = "" },
            title = { Text("Отправка данных провайдеру ИИ") },
            text = {
                Text(
                    "Запросы отправляются напрямую по HTTPS на ${activeProfile?.baseUrl.orEmpty()} с вашим API-ключом. " +
                        "Чтение расписания, заданий и настроек происходит автоматически. " +
                        "Чувствительные разделы (суммы бюджета, тексты материалов, портфолио, личные записи) скрыты, пока вы сами не включите их в параметрах модуля «ИИ». " +
                        "Любые изменения требуют подтверждения."
                )
            },
            confirmButton = {
                Button({
                    val msg = pendingSend
                    pendingSend = ""
                    showConsent = false
                    vm.acceptConsent()
                    vm.send(msg, registry, contextChip)
                    input = ""
                    contextChip = ""
                }) { Text("Согласен") }
            },
            dismissButton = {
                TextButton({ showConsent = false; pendingSend = "" }) { Text("Отмена") }
            }
        )
    }
}

@Composable
private fun EmptyChatCard(
    hasProvider: Boolean,
    onOpenProviders: () -> Unit,
    onQuickPrompt: (String) -> Unit
) {
    val suggestions = listOf(
        "Какая у меня ближайшая пара и где?",
        "Какие модули у меня включены?",
        "Где включить стиль «Минимализм»?",
        "Найди свободные окна на этой неделе"
    )
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DayHero(
            Art.drawable.ic_auto_awesome,
            "Агентный помощник",
            if (hasProvider) "Чем помочь?" else "Подключите провайдер",
            if (hasProvider) "ИИ умеет читать данные AKTime и предлагать изменения с вашим подтверждением."
            else "Поддерживаются AITunnel, DeepSeek, Google Gemini, OpenRouter (openrouter/free), Groq и любой HTTPS API."
        ) {
            if (!hasProvider) Button(onClick = onOpenProviders) { Text("Настроить API-ключ") }
        }
        if (hasProvider) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                suggestions.forEach { prompt ->
                    SuggestionChip(onClick = { onQuickPrompt(prompt) }, label = { Text(prompt) })
                }
            }
        }
    }
}

private sealed interface DisplayItem {
    val id: String
    val kind: String
    data class User(val message: ChatMessage) : DisplayItem {
        override val id: String = message.id
        override val kind: String = "user"
    }
    data class AssistantTurn(
        override val id: String,
        val reasonings: List<String>,
        val toolSteps: List<ToolStepSummary>,
        val bubbles: List<ChatMessage>
    ) : DisplayItem {
        override val kind: String = "assistant"
    }
}

private fun groupChatTurns(messages: List<ChatMessage>): List<DisplayItem> {
    val result = mutableListOf<DisplayItem>()
    val pendingReasonings = mutableListOf<String>()
    val pendingSteps = mutableListOf<ToolStepSummary>()
    val pendingBubbles = mutableListOf<ChatMessage>()
    var turnId = ""

    fun flush() {
        if (turnId.isNotEmpty() && (pendingReasonings.isNotEmpty() || pendingSteps.isNotEmpty() || pendingBubbles.isNotEmpty())) {
            result += DisplayItem.AssistantTurn(
                id = turnId,
                reasonings = pendingReasonings.toList(),
                toolSteps = pendingSteps.toList(),
                bubbles = pendingBubbles.toList()
            )
        }
        pendingReasonings.clear()
        pendingSteps.clear()
        pendingBubbles.clear()
        turnId = ""
    }

    messages.forEach { msg ->
        when (msg.role) {
            "user" -> {
                flush()
                result += DisplayItem.User(msg)
            }
            "assistant" -> {
                if (turnId.isEmpty()) turnId = msg.id
                val r = msg.reasoning.trim()
                if (r.isNotEmpty()) pendingReasonings += r
                if (msg.toolSteps.isNotEmpty()) pendingSteps += msg.toolSteps
                if (msg.content.isNotBlank() || msg.pendingPlan != null || msg.navSuggestions.isNotEmpty()) {
                    pendingBubbles += msg
                }
            }
        }
    }
    flush()
    return result
}

@Composable
private fun UserBubble(message: ChatMessage) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = colors.primaryContainer,
            modifier = Modifier.widthIn(max = 560.dp)
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (message.contextLabel.isNotBlank()) {
                    Text(message.contextLabel, style = MaterialTheme.typography.labelSmall, color = colors.onPrimaryContainer)
                }
                Text(message.content.trim(), color = colors.onPrimaryContainer)
            }
        }
    }
}

@Composable
private fun AssistantTurnBlock(
    turn: DisplayItem.AssistantTurn,
    busy: Boolean,
    onApply: (String, Set<String>) -> Unit,
    onReject: (String) -> Unit,
    onUndo: (String) -> Unit,
    onNavigate: (NavSuggestion) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (turn.reasonings.isNotEmpty()) {
            val title = if (turn.reasonings.size == 1) "Рассуждение модели" else "Рассуждение модели (${turn.reasonings.size})"
            val body = if (turn.reasonings.size == 1) {
                turn.reasonings.first()
            } else {
                turn.reasonings.mapIndexed { i, text -> "Шаг ${i + 1}:\n$text" }.joinToString("\n\n")
            }
            CollapsibleBlock(title, body)
        }
        if (turn.toolSteps.isNotEmpty()) ToolStepsBlock(turn.toolSteps)
        val allNavSuggestions = turn.bubbles
            .flatMap { it.navSuggestions }
            .distinctBy { listOf(it.targetType, it.targetId, it.ref, it.text, it.due, it.label) }
        turn.bubbles.forEach { message ->
            val trimmed = message.content.trim()
            if (trimmed.isNotEmpty()) {
                Panel(Modifier.fillMaxWidth(), color = colors.surfaceContainerLow) {
                    SelectionContainer {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            SimpleMarkdown(trimmed)
                        }
                    }
                }
            }
            message.pendingPlan?.let { plan ->
                ActionPlanCard(
                    plan = plan,
                    undoSnapshot = message.undoSnapshot,
                    busy = busy,
                    onApply = { selected -> onApply(message.id, selected) },
                    onReject = { onReject(message.id) },
                    onUndo = { onUndo(message.id) }
                )
            }
        }
        if (allNavSuggestions.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                allNavSuggestions.forEach { s ->
                    OutlinedButton(onClick = { onNavigate(s) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(s.label)
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamingBubble(state: AiRunState.Running) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.partialReasoning.isNotBlank()) CollapsibleBlock("Рассуждение модели…", state.partialReasoning.trim())
        if (state.liveSteps.isNotEmpty()) ToolStepsBlock(state.liveSteps)
        val trimmed = state.partialText.trim()
        if (trimmed.isNotEmpty()) {
            Panel(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SimpleMarkdown(trimmed)
                }
            }
        }
    }
}

@Composable
private fun CollapsibleBlock(title: String, body: String) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Panel(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(
                Modifier.fillMaxWidth().clickable { expanded = !expanded }.heightIn(min = 40.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                Glyph(if (expanded) Art.drawable.ic_arrow_upward else Art.drawable.ic_arrow_downward)
            }
            if (expanded) {
                SelectionContainer {
                    Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun ToolStepsBlock(steps: List<ToolStepSummary>) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var rawOpenId by rememberSaveable { mutableStateOf("") }
    Panel(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                Modifier.fillMaxWidth().clickable { expanded = !expanded }.heightIn(min = 40.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Шаги агента (${steps.size})", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                Glyph(if (expanded) Art.drawable.ic_arrow_upward else Art.drawable.ic_arrow_downward)
            }
            if (expanded) {
                steps.forEach { step ->
                    Column(
                        Modifier.fillMaxWidth().clickable {
                            rawOpenId = if (rawOpenId == step.callId) "" else step.callId
                        }.padding(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            DayBadge(step.status)
                            Text("${step.toolName} · ${step.summary}", style = MaterialTheme.typography.bodySmall)
                        }
                        if (rawOpenId == step.callId && (step.rawArgsPreview.isNotBlank() || step.rawResultPreview.isNotBlank())) {
                            SelectionContainer {
                                Text(
                                    "args: ${step.rawArgsPreview}\nresult: ${step.rawResultPreview}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    modifier = Modifier.horizontalScroll(rememberScrollState())
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SimpleMarkdown(text: String) {
    val lines = remember(text) { text.trim().lines() }
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f)
    var inCode = false
    lines.forEach { line ->
        if (line.trimStart().startsWith("```")) {
            inCode = !inCode
        } else if (inCode) {
            Text(line, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
        } else if (line.startsWith("### ") || line.startsWith("## ") || line.startsWith("# ")) {
            val cleaned = line.trimStart('#', ' ')
            Text(parseInlineMarkdown(cleaned, codeBg), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        } else {
            Text(parseInlineMarkdown(line, codeBg), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private fun parseInlineMarkdown(line: String, codeBg: androidx.compose.ui.graphics.Color) = buildAnnotatedString {
    var i = 0
    while (i < line.length) {
        if (line[i] == '`') {
            val end = line.indexOf('`', i + 1)
            if (end > i + 1) {
                val start = length
                append(line.substring(i + 1, end))
                addStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg), start, length)
                i = end + 1
                continue
            }
        }
        if (line.startsWith("**", i)) {
            val end = line.indexOf("**", i + 2)
            if (end > i + 2) {
                val start = length
                append(line.substring(i + 2, end))
                addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), start, length)
                i = end + 2
                continue
            }
        }
        append(line[i])
        i++
    }
}

private fun buildContextLabel(key: ModuleKey): String = when {
    key.ref == "providers" || (key.ref.isBlank() && key.text.isBlank()) -> ""
    key.ref.startsWith("guide/") -> "Справочник: ${key.text.ifBlank { key.ref.removePrefix("guide/") }}"
    key.ref.startsWith("material/") -> "Материал: ${key.text.ifBlank { key.ref.removePrefix("material/") }}"
    key.ref == "settings" -> "Настройки AKTime"
    key.text.isNotBlank() -> key.text
    else -> "Пара: ${key.ref}"
}

private fun navigateSuggestion(s: NavSuggestion, nav: Navigator, registry: Registry) {
    when (s.targetType) {
        "schedule_day" -> nav.push(ScheduleDayKey(runCatching { LocalDate.parse(s.ref) }.getOrNull()?.toString() ?: LocalDate.now().toString()))
        "today" -> registry.tabs.firstOrNull { it.id == "today" }?.root?.let(nav::select)
        "tasks" -> registry.tabs.firstOrNull { it.id == "tasks" }?.root?.let(nav::select)
        "guide" -> nav.push(GuideKey(topicId = s.targetId, questionId = s.ref))
        "settings" -> registry.tabs.firstOrNull { it.id == "settings" }?.root?.let(nav::select)
        "catalog" -> nav.push(CatalogKey)
        "module_manager" -> nav.push(ModuleManagerKey)
        "configure_module" -> if (s.targetId.isNotBlank()) nav.push(ConfigureKey(s.targetId))
        "module" -> if (s.targetId.isNotBlank()) nav.push(ModuleKey(s.targetId, s.ref, s.text))
        "new_task" -> {
            val parsedDue = s.due.takeIf { it.isNotBlank() }?.let { raw ->
                runCatching { LocalDate.parse(raw).toString() }.getOrNull()
            }
            nav.push(NewTaskKey(s.ref, due = parsedDue, title = s.text))
        }
    }
}
