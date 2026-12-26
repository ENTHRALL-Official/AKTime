package ru.aktime.feature.ai

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.compose.koinViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import ru.aktime.core.ai.*
import ru.aktime.core.designsystem.GlassAlertDialog
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.files.PackCatalog
import ru.aktime.core.files.PackInfo
import ru.aktime.core.navigation.ModuleFeature
import ru.aktime.core.navigation.ModuleKey

object Feature : ModuleFeature(
    id = "ai",
    title = "ИИ",
    icon = Art.drawable.ic_auto_awesome,
    description = "Агентный помощник по расписанию, модулям и настройкам с подтверждением",
    category = "Помощь",
    topic = "app",
    options = AiOptions.all.filterNot { it == AiOptions.consentAccepted }
) {
    override val koinModule = module {
        single<ProviderStore> { createAndroidProviderStore(androidContext()) }
        single { OpenAiCompatClient() }
        single { AiChatRepository(get()) }
        single { AiToolRegistry.default() }
        single { AiHarness(get(), get()) }
        single<PackOps> {
            val ctx = androidContext()
            object : PackOps {
                override suspend fun listPacks(): List<PackInfo> = PackCatalog.listPacks(ctx)
                override suspend fun removePack(id: String): Boolean = PackCatalog.removePack(ctx, id)
                override suspend fun materialsBytes(): Long = PackCatalog.materialsBytes(ctx)
            }
        }
        viewModel {
            AiViewModel(
                store = get(),
                client = get(),
                chats = get(),
                harness = get(),
                prefs = get(),
                repo = get(),
                book = get(),
                clock = get(),
                guide = get(),
                widgets = get(),
                updates = get(),
                packs = get()
            )
        }
    }

    @Composable override fun Screen(key: ModuleKey) {
        AiScreen(key)
    }

    @Composable override fun ExtraSettings() {
        val vm: AiViewModel = koinViewModel()
        val nav = ru.aktime.core.navigation.LocalNavigator.current
        var confirmClear by rememberSaveable { mutableStateOf(false) }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { nav.push(ModuleKey("ai", ref = "providers")) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) { Text("Провайдеры и API-ключи") }
            TextButton(
                onClick = { confirmClear = true },
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Очистить всю историю чатов ИИ") }
        }
        if (confirmClear) {
            GlassAlertDialog(
                onDismissRequest = { confirmClear = false },
                title = { Text("Очистить все чаты ИИ?") },
                text = { Text("API-ключи и учебные записи останутся нетронутыми.") },
                confirmButton = {
                    TextButton({ confirmClear = false; vm.clearAllChats() }) { Text("Очистить") }
                },
                dismissButton = { TextButton({ confirmClear = false }) { Text("Отмена") } }
            )
        }
    }
}
