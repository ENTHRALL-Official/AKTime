package ru.aktime.core.navigation

import android.content.Context
import androidx.compose.runtime.*
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.NavBackStack
import org.koin.core.module.Module
import ru.aktime.core.preferences.*

interface AkFeature {
    val id: String
    val title: String
    val icon: Int
    val root: NavKey
    val tab: NavKey? get() = root
    val defaultOrder: Int get() = 100
    val isRequired: Boolean get() = false
    val koinModule: Module
    val settings: List<Option<*>>
    val defaultPreferences get() = settings.associate { it.id to it.default }
    val widgets: List<HomeWidgetProvider> get() = emptyList()
    @Composable fun ChoicePreview(choice: Choice, value: String) {}
    @Composable fun ExtraSettings() {}
    fun onAvailability(context: Context, enabled: Boolean) {}
}

interface HomeWidgetProvider {
    val id: String
    val title: String
    @Composable fun Content()
}

class Registry(features: List<AkFeature>) {
    val all = features.sortedBy { it.defaultOrder }
    val available = all.filterNot { it.id == "onboarding" }
    val tabs = available.filter { it.tab != null }
    val widgets = available.flatMap { it.widgets }
    val modules = available.filterIsInstance<ModuleFeature>()
    val mandatory = tabs.filter { it.isRequired }
    init {
        require(all.map { it.id }.distinct().size == all.size)
        require(widgets.map { it.id }.distinct().size == widgets.size)
        val options = all.flatMap { it.settings }
        require(options.distinctBy { it.id }.size == options.size)
    }
    fun enabled(p: Profile) = available.filter { it.isRequired || it.id !in p[Opt.hidden] }
    fun catalog(p: Profile) = enabled(p).filterNot { it.id=="catalog" }
    fun enabledWidgets(p: Profile) = enabled(p).flatMap { it.widgets }
    fun pinned(p: Profile) = p[Opt.pins].split(",").filter(String::isNotEmpty)
    fun showsCatalogTab(p: Profile) = p[Opt.catalogTab] ||
        (!p.hasSaved(Opt.catalogTab) && "catalog" in pinned(p))
    fun visible(p: Profile): List<AkFeature> {
        val ids = pinned(p)
        val catalogTab = showsCatalogTab(p)
        val primary = mandatory.map { it.id }.filter { it!="catalog" || catalogTab }
        val candidates = enabled(p).filter {
            (it.id!="catalog" || catalogTab) && (it.id in ids || it.id in primary)
        }
        val ordered = p.sorted(candidates.sortedBy { ids.indexOf(it.id).let { i -> if (i < 0) Int.MAX_VALUE else i } }, Opt.tabs) { it.id }
        val extra = ordered.filter { it.id !in primary }.take((5 - primary.size).coerceAtLeast(0))
        return ordered.filter { it.id in primary || it in extra }
    }
    fun home(p: Profile) = p.sorted(enabled(p).filter { it !is ModuleFeature || p[it.size] != "off" }
        .flatMap { it.widgets }.filterNot { it.id in p[Opt.widgets] }, Opt.order) { it.id }
    fun start(p: Profile) = visible(p).find { it.id == p[Opt.start] } ?: tabs.first { it.id == "schedule" }
}

// NavBackStack wraps SnapshotStateList and supplies the Navigation 3 serializer.
class Navigator(val stack: NavBackStack<NavKey>) {
    fun push(key: NavKey) {
        if (stack.lastOrNull() != key) stack.add(key)
    }
    fun select(key: NavKey) {
        if (stack.lastOrNull() == key) return
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        if (stack.first() != key) stack.add(key)
    }
    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
}
val LocalRegistry = staticCompositionLocalOf<Registry> { error("Registry missing") }
val LocalNavigator = staticCompositionLocalOf<Navigator> { error("Navigator missing") }
