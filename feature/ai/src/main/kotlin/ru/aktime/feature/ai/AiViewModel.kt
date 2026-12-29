package ru.aktime.feature.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import ru.aktime.core.ai.*
import ru.aktime.core.guide.GuideRepository
import ru.aktime.core.model.CollegeClock
import ru.aktime.core.model.ScheduleRepository
import ru.aktime.core.model.Workbook
import ru.aktime.core.navigation.Registry
import ru.aktime.core.navigation.UpdateStatusSource
import ru.aktime.core.navigation.WidgetController
import ru.aktime.core.preferences.Personalization
import ru.aktime.core.preferences.Profile

sealed interface AiRunState {
    data object Idle : AiRunState
    data class Running(val partialText: String, val partialReasoning: String, val liveSteps: List<ToolStepSummary>) : AiRunState
    data class AwaitingConfirmation(val planMessageId: String, val plan: PendingPlan) : AiRunState
}

class AiViewModel(
    private val store: ProviderStore,
    private val client: OpenAiCompatClient,
    private val chats: AiChatRepository,
    private val harness: AiHarness,
    private val prefs: Personalization,
    private val repo: ScheduleRepository,
    private val book: Workbook,
    private val clock: CollegeClock,
    private val guide: GuideRepository,
    private val widgets: WidgetController,
    private val updates: UpdateStatusSource,
    private val packs: PackOps
) : ViewModel() {

    val profiles: StateFlow<List<MaskedProviderProfile>> =
        store.profiles.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeProfileId: StateFlow<String?> =
        store.activeProfileId.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val threads: StateFlow<List<ChatThread>> =
        chats.threads.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _activeThread = MutableStateFlow(chats.newThread())
    val activeThread: StateFlow<ChatThread> = _activeThread.asStateFlow()

    private val _runState = MutableStateFlow<AiRunState>(AiRunState.Idle)
    val runState: StateFlow<AiRunState> = _runState.asStateFlow()

    private val _notice = MutableStateFlow("")
    val notice: StateFlow<String> = _notice.asStateFlow()

    private var activeJob: Job? = null

    fun clearNotice() { _notice.value = "" }

    fun startNewChat() {
        stop()
        _notice.value = ""
        _activeThread.value = chats.newThread()
        _runState.value = AiRunState.Idle
    }

    fun openThread(thread: ChatThread) {
        stop()
        _notice.value = ""
        _activeThread.value = thread
        val unresolved = thread.messages.lastOrNull { it.pendingPlan?.resolved == false }
        _runState.value = if (unresolved != null && unresolved.pendingPlan != null) {
            AiRunState.AwaitingConfirmation(unresolved.id, unresolved.pendingPlan!!)
        } else AiRunState.Idle
    }

    fun deleteThread(id: String) {
        viewModelScope.launch {
            chats.delete(id)
            if (_activeThread.value.id == id) startNewChat()
        }
    }

    fun clearAllChats() {
        viewModelScope.launch {
            chats.clearAll()
            startNewChat()
            _notice.value = "История чатов очищена"
        }
    }

    suspend fun loadProfileForEdit(id: String): ProviderProfile? = store.getById(id)
    suspend fun saveProfile(profile: ProviderProfile) = store.upsert(profile)
    suspend fun deleteProfile(id: String) = store.delete(id)
    suspend fun selectProfile(id: String) = store.setActive(id)
    suspend fun fetchModels(profile: ProviderProfile): Result<List<String>> = client.listModels(profile)
    suspend fun probe(profile: ProviderProfile): ProbeResult = client.probeConnection(profile)

    fun acceptConsent() {
        viewModelScope.launch { prefs.set(AiOptions.consentAccepted, true) }
    }

    fun stop() {
        activeJob?.cancel()
        activeJob = null
        val cur = _runState.value
        if (cur is AiRunState.Running) {
            if (cur.partialText.isNotBlank() || cur.liveSteps.isNotEmpty()) {
                val partial = _activeThread.value.copy(
                    messages = _activeThread.value.messages + ChatMessage(
                        id = java.util.UUID.randomUUID().toString(),
                        role = "assistant",
                        content = cur.partialText.ifBlank { "(Остановлено пользователем)" },
                        reasoning = cur.partialReasoning,
                        toolSteps = cur.liveSteps
                    )
                )
                _activeThread.value = partial
                viewModelScope.launch { chats.save(partial) }
            }
            _runState.value = AiRunState.Idle
        }
    }

    private fun toolContext(profile: Profile, registry: Registry): ToolContext = ToolContext(
        profile = profile,
        now = clock.now(),
        registry = registry,
        repo = repo,
        book = book,
        prefs = prefs,
        guide = guide,
        widgets = widgets,
        updates = updates,
        packs = packs
    )

    fun send(text: String, registry: Registry, contextLabel: String = "") {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || _runState.value is AiRunState.Running) return
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            val provider = store.getActive()
            if (provider == null) {
                _notice.value = "Сначала добавьте провайдер и API-ключ."
                return@launch
            }
            val profile = prefs.flow.first()
            val ctx = toolContext(profile, registry)
            val liveSteps = mutableListOf<ToolStepSummary>()
            _runState.value = AiRunState.Running("", "", emptyList())
            try {
                harness.runTurn(_activeThread.value, trimmed, provider, ctx, contextLabel).collect { event ->
                    handleEvent(event, liveSteps)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _notice.value = sanitizeSecrets(e.message ?: "Ошибка выполнения запроса", provider.apiKey)
                _runState.value = AiRunState.Idle
            }
        }
    }

    fun applyPlan(planMessageId: String, selectedIds: Set<String>, registry: Registry) {
        if (_runState.value is AiRunState.Running) return
        val thread = _activeThread.value
        val plan = thread.messages.firstOrNull { it.id == planMessageId }?.pendingPlan ?: return
        if (plan.resolved) return
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            val profile = prefs.flow.first()
            val ctx = toolContext(profile, registry)
            val result = ActionExecutor.applyBatch(plan, selectedIds, ctx)
            val provider = store.getActive()
            if (provider == null) {
                val updated = thread.copy(
                    messages = thread.messages.map { m ->
                        if (m.id == planMessageId) m.copy(pendingPlan = result.updatedPlan, undoSnapshot = result.undoSnapshot) else m
                    }
                )
                _activeThread.value = updated
                chats.save(updated)
                _runState.value = AiRunState.Idle
                _notice.value = "Изменения применены"
                return@launch
            }
            val liveSteps = mutableListOf<ToolStepSummary>()
            _runState.value = AiRunState.Running("", "", emptyList())
            try {
                harness.resumeAfterPlan(thread, planMessageId, result, provider, ctx).collect { event ->
                    handleEvent(event, liveSteps)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _notice.value = sanitizeSecrets(e.message ?: "Ошибка продолжения диалога", provider.apiKey)
                _runState.value = AiRunState.Idle
            }
        }
    }

    fun rejectPlan(planMessageId: String, registry: Registry) {
        if (_runState.value is AiRunState.Running) return
        val thread = _activeThread.value
        val plan = thread.messages.firstOrNull { it.id == planMessageId }?.pendingPlan ?: return
        if (plan.resolved) return
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            val result = ActionExecutor.rejectBatch(plan)
            val updated = thread.copy(
                messages = thread.messages.map { m ->
                    if (m.id == planMessageId) m.copy(pendingPlan = result.updatedPlan) else m
                }
            )
            _activeThread.value = updated
            chats.save(updated)
            val provider = store.getActive()
            if (provider == null) {
                _runState.value = AiRunState.Idle
                return@launch
            }
            val profile = prefs.flow.first()
            val ctx = toolContext(profile, registry)
            val liveSteps = mutableListOf<ToolStepSummary>()
            _runState.value = AiRunState.Running("", "", emptyList())
            try {
                harness.resumeAfterPlan(thread, planMessageId, result, provider, ctx).collect { event ->
                    handleEvent(event, liveSteps)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _notice.value = sanitizeSecrets(e.message ?: "Ошибка продолжения диалога", provider.apiKey)
                _runState.value = AiRunState.Idle
            }
        }
    }

    fun undoPlan(messageId: String, registry: Registry) {
        viewModelScope.launch {
            val thread = _activeThread.value
            val msg = thread.messages.firstOrNull { it.id == messageId } ?: return@launch
            val snap = msg.undoSnapshot ?: return@launch
            val profile = prefs.flow.first()
            val res = ActionExecutor.undoBatch(snap, toolContext(profile, registry))
            val updated = thread.copy(
                messages = thread.messages.map { m -> if (m.id == messageId) m.copy(undoSnapshot = res.snapshot) else m }
            )
            _activeThread.value = updated
            chats.save(updated)
            _notice.value = res.message
        }
    }

    private suspend fun handleEvent(event: HarnessEvent, liveSteps: MutableList<ToolStepSummary>) {
        when (event) {
            is HarnessEvent.StreamingText -> {
                _runState.value = AiRunState.Running(event.fullText, event.fullReasoning, liveSteps.toList())
            }
            is HarnessEvent.StepUpdated -> {
                liveSteps += event.step
                val cur = _runState.value as? AiRunState.Running
                _runState.value = AiRunState.Running(
                    cur?.partialText.orEmpty(), cur?.partialReasoning.orEmpty(), liveSteps.toList()
                )
            }
            is HarnessEvent.ThreadUpdated -> {
                _activeThread.value = event.thread
                chats.save(event.thread)
            }
            is HarnessEvent.AwaitingConfirmation -> {
                _activeThread.value = event.thread
                chats.save(event.thread)
                val msgId = event.thread.messages.lastOrNull { it.pendingPlan?.id == event.plan.id }?.id.orEmpty()
                _runState.value = AiRunState.AwaitingConfirmation(msgId, event.plan)
            }
            is HarnessEvent.Completed -> {
                _activeThread.value = event.thread
                chats.save(event.thread)
                _runState.value = AiRunState.Idle
            }
            is HarnessEvent.LimitReached -> {
                _activeThread.value = event.thread
                chats.save(event.thread)
                _notice.value = "Достигнут лимит шагов агента (${event.maxSteps}). Можно продолжить уточняющим сообщением."
                _runState.value = AiRunState.Idle
            }
            is HarnessEvent.Error -> {
                _activeThread.value = event.thread
                chats.save(event.thread)
                _notice.value = event.message
                _runState.value = AiRunState.Idle
            }
        }
    }
}
