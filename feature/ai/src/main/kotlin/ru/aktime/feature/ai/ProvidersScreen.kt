package ru.aktime.feature.ai

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlinx.coroutines.launch
import ru.aktime.core.ai.*
import ru.aktime.core.designsystem.*

@Composable
internal fun ProvidersScreen(
    vm: AiViewModel,
    onClose: () -> Unit
) {
    val profiles by vm.profiles.collectAsState()
    val activeId by vm.activeProfileId.collectAsState()
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    if (editingId != null) {
        val currentId = editingId!!
        var loaded by remember(currentId) { mutableStateOf<ProviderProfile?>(null) }
        var ready by remember(currentId) { mutableStateOf(currentId == "+") }
        LaunchedEffect(currentId) {
            if (currentId != "+") {
                loaded = vm.loadProfileForEdit(currentId)
                ready = true
            }
        }
        if (ready) {
            ProviderEditor(
                initial = loaded,
                vm = vm,
                onSaved = { editingId = null },
                onCancel = { editingId = null }
            )
        } else {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        return
    }

    BackHandler(enabled = editingId == null && deletingId == null, onBack = onClose)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Heading("Провайдеры и ключи", Modifier.weight(1f))
            TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("К чату")
            }
        }
        Text(
            "Ключи шифруются через Android Keystore и хранятся отдельно — они не попадают в облачные и локальные резервные копии. Разрешён только HTTPS.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(onClick = { editingId = "+" }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text("Добавить провайдер")
        }
        if (profiles.isEmpty()) {
            Panel(Modifier.fillMaxWidth()) {
                Text(
                    "Добавьте ключ AITunnel, DeepSeek, Google Gemini, OpenRouter (openrouter/free), Groq или свой HTTPS API.",
                    Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        profiles.forEach { profile ->
            key(profile.id) {
                val active = profile.id == activeId
                Panel(
                    modifier = Modifier.fillMaxWidth(),
                    color = if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    else MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(profile.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            if (active) DayBadge("Активный")
                        }
                        Text(
                            "${ProviderPreset.byId(profile.preset).title} · ${profile.model}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            "${profile.baseUrl}\nКлюч: ${profile.keyMask}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!active) TextButton({ scope.launch { vm.selectProfile(profile.id) } }) { Text("Сделать активным") }
                            TextButton({ editingId = profile.id }) { Text("Изменить") }
                            TextButton({ deletingId = profile.id }) { Text("Удалить") }
                        }
                    }
                }
            }
        }
    }

    deletingId?.let { id ->
        GlassAlertDialog(
            onDismissRequest = { deletingId = null },
            title = { Text("Удалить профиль?") },
            text = { Text("API-ключ этого профиля будет удалён с устройства.") },
            confirmButton = {
                TextButton({
                    deletingId = null
                    scope.launch { vm.deleteProfile(id) }
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton({ deletingId = null }) { Text("Отмена") } }
        )
    }
}

@Composable
private fun ProviderEditor(
    initial: ProviderProfile?,
    vm: AiViewModel,
    onSaved: () -> Unit,
    onCancel: () -> Unit
) {
    val initialPreset = ProviderPreset.byId(initial?.preset ?: ProviderPreset.AITUNNEL.id)
    var presetId by rememberSaveable { mutableStateOf(initialPreset.id) }
    var name by rememberSaveable { mutableStateOf(initial?.name ?: initialPreset.title) }
    var baseUrl by rememberSaveable { mutableStateOf(initial?.baseUrl ?: initialPreset.baseUrl) }
    var model by rememberSaveable { mutableStateOf(initial?.model ?: initialPreset.defaultModel) }
    var apiKey by rememberSaveable { mutableStateOf(initial?.apiKey.orEmpty()) }
    var useMirror by rememberSaveable { mutableStateOf(initial?.useMirror ?: false) }
    var supportsStreaming by rememberSaveable { mutableStateOf(initial?.supportsStreaming ?: true) }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var showModels by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val preset = ProviderPreset.byId(presetId)

    fun draft(): ProviderProfile = ProviderProfile(
        id = initial?.id ?: UUID.randomUUID().toString(),
        name = name.trim().ifBlank { preset.title },
        preset = presetId,
        baseUrl = baseUrl.trim(),
        model = model.trim(),
        apiKey = apiKey.trim(),
        supportsStreaming = supportsStreaming,
        useMirror = useMirror
    )

    BackHandler(enabled = !busy, onBack = onCancel)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Heading(if (initial == null) "Новый провайдер" else "Редактировать", Modifier.weight(1f))
            TextButton(onClick = onCancel, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("К списку")
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ProviderPreset.entries.forEach { p ->
                FilterChip(
                    selected = presetId == p.id,
                    onClick = {
                        presetId = p.id
                        if (initial == null) name = p.title
                        baseUrl = p.baseUrl
                        model = p.defaultModel
                        useMirror = false
                        status = ""
                        models = emptyList()
                    },
                    label = { Text(p.title) }
                )
            }
        }
        if (preset.hint.isNotBlank()) {
            Text(preset.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Название профиля") }, singleLine = true)
        OutlinedTextField(baseUrl, { baseUrl = it }, Modifier.fillMaxWidth(), label = { Text("Base URL (только HTTPS)") }, singleLine = true)
        if (!preset.mirrorUrl.isNullOrBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(useMirror, { useMirror = it })
                Text("Использовать зеркало ${preset.mirrorUrl}")
            }
        }
        OutlinedTextField(
            apiKey, { apiKey = it }, Modifier.fillMaxWidth(),
            label = { Text("API-ключ") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation()
        )
        OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), label = { Text("ID модели") }, singleLine = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    busy = true; status = "Загрузка моделей…"
                    scope.launch {
                        val res = vm.fetchModels(draft())
                        busy = false
                        res.onSuccess { list ->
                            models = list
                            showModels = list.isNotEmpty()
                            status = if (list.isEmpty()) "Сервер вернул пустой список моделей." else "Загружено моделей: ${list.size}"
                        }.onFailure { err ->
                            status = err.message ?: "Не удалось загрузить модели"
                        }
                    }
                },
                enabled = !busy && baseUrl.isNotBlank()
            ) { Text("Загрузить модели") }
            OutlinedButton(
                onClick = {
                    busy = true; status = "Проверка подключения и tools…"
                    scope.launch {
                        val result = vm.probe(draft())
                        busy = false
                        status = result.message
                    }
                },
                enabled = !busy && baseUrl.isNotBlank() && model.isNotBlank()
            ) { Text("Проверить + tools") }
        }
        if (models.isNotEmpty()) {
            OutlinedButton({ showModels = true }, Modifier.fillMaxWidth()) {
                Text("Выбрать из списка (${models.size})")
            }
            GlassDropdownMenu(showModels, { showModels = false }) {
                models.take(60).forEach { id ->
                    DropdownMenuItem({ Text(id) }, { model = id; showModels = false })
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(supportsStreaming, { supportsStreaming = it })
            Text("Потоковые ответы (SSE с откатом)")
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    scope.launch {
                        runCatching { vm.saveProfile(draft()) }
                            .onSuccess { onSaved() }
                            .onFailure { status = it.message ?: "Проверьте URL, название и модель" }
                    }
                },
                enabled = !busy && baseUrl.isNotBlank() && model.isNotBlank(),
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Сохранить") }
            TextButton(onClick = onCancel, enabled = !busy) { Text("Отмена") }
        }
    }
}
