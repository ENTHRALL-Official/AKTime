package ru.aktime.core.navigation

import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable
import org.koin.dsl.module
import ru.aktime.core.preferences.*

@Serializable data class NewTaskKey(val subject:String, val due:String?=null, val title:String=""):NavKey
@Serializable data object ModuleManagerKey : NavKey
@Serializable data object CatalogKey : NavKey
@Serializable data class ConfigureKey(val id: String) : NavKey
@Serializable data class ModuleKey(val id: String, val ref: String = "", val text: String = "") : NavKey
@Serializable data class ScheduleDayKey(val date: String) : NavKey
@Serializable data class GuideKey(val topicId: String = "", val questionId: String = "", val documentId: String = "") : NavKey

abstract class ModuleFeature(
    override val id: String,
    override val title: String,
    override val icon: Int,
    val description: String,
    val category: String,
    val topic: String,
    options: List<Option<*>> = emptyList()
) : AkFeature {
    override val root = ModuleKey(id)
    override val tab: NavKey? get() = null
    override val koinModule = module {}
    val size = Choice("$id.size","Виджет","off","off" to "Скрыт","small" to "Кратко","large" to "Подробно")
    val background = Flag("$id.background","Фоновая проверка",false)
    val notices = Flag("$id.alert","Уведомления",false)
    val sensitive = Flag("$id.private","Скрывать подробности",false)
    override val settings = options + listOf(size, sensitive, background, notices)
    override val widgets = listOf(object : HomeWidgetProvider {
        override val id = "${this@ModuleFeature.id}.digest"
        override val title = this@ModuleFeature.title
        @Composable override fun Content() { ModuleSummary(this@ModuleFeature) }
    })
    @Composable abstract fun Screen(key: ModuleKey)
}

val busyModules=setOf("commute","shifts","planner")
@Composable fun HiddenBusyWarning(p:ru.aktime.core.preferences.Profile,dismiss:()->Unit,apply:()->Unit) {
    androidx.compose.material3.AlertDialog(onDismissRequest=dismiss,
        title={ androidx.compose.material3.Text("Скрыть модуль?") },
        text={ androidx.compose.material3.Text(if(p[ru.aktime.core.preferences.Opt.keepBusy])
            "Записи сохранятся и продолжат учитываться при расчёте времени. Это можно изменить в разделе «Вкладки и модули»."
            else "Записи сохранятся, но перестанут учитываться при расчёте времени.") },
        confirmButton={ androidx.compose.material3.TextButton(onClick=apply) { androidx.compose.material3.Text("Скрыть") } },
        dismissButton={ androidx.compose.material3.TextButton(onClick=dismiss) { androidx.compose.material3.Text("Отмена") } })
}
