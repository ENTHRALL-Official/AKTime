package ru.aktime.feature.onboarding

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.WindowInsetsRulers
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import ru.aktime.core.preferences.*
import ru.aktime.core.model.*
import java.time.*
import androidx.activity.compose.BackHandler
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.lazy.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import androidx.navigation3.runtime.NavKey
import org.koin.androidx.compose.koinViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import org.koin.dsl.navigation3.navigation
import ru.aktime.core.designsystem.*
import ru.aktime.core.designsystem.R as Art
import ru.aktime.core.navigation.*

@Serializable data object Onboarding : NavKey

object Feature : AkFeature {
    override val id = "onboarding"
    override val title = "Моя группа"
    override val icon = Art.drawable.ic_school
    override val root = Onboarding
    override val tab = null
    override val isRequired = true
    override val settings = emptyList<Option<*>>()
    override val koinModule = module {
        viewModel { OnboardingVm(get(), get()) }
        navigation<Onboarding> { Screen() }
    }
}

class OnboardingVm(repo: ScheduleRepository, private val prefs: Personalization) : ViewModel() {
    val groups = repo.groups
    fun choose(id: String, name: String, subgroup: Int) {
        viewModelScope.launch { prefs.choose(id, name, subgroup) }
    }
}

@Composable
private fun Screen(vm: OnboardingVm = koinViewModel()) {
    val groups by vm.groups.collectAsStateWithLifecycle(emptyList())
    val profile = LocalProfile.current
    Column(Modifier.widthIn(max = 600.dp).fillMaxSize().padding(16.dp).fitInside(WindowInsetsRulers.Ime.current),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Glyph(Art.drawable.ic_school, tint = MaterialTheme.colorScheme.primary)
            Heading("Моя группа")
        }
        androidx.compose.material3.Text("Выбор работает без сети. Пары появятся при подключении к интернету.",style=androidx.compose.material3.MaterialTheme.typography.bodyMedium)
        GroupPicker(groups, profile, vm::choose)
    }
}
