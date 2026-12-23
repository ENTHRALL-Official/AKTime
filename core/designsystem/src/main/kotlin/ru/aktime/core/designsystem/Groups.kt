package ru.aktime.core.designsystem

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import ru.aktime.core.preferences.*
import ru.aktime.core.model.*
import java.time.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction

@Composable
fun GroupPicker(groups: List<CatalogItem>, current: Profile, save: (String, String, Int) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var subgroup by rememberSaveable { mutableIntStateOf(current.subgroup) }
    var selected by rememberSaveable { mutableStateOf(current.group) }
    val filtered = remember(groups, query) { groups.search(query) }
    val choice = groups.find { it.id == selected }
    val colors = MaterialTheme.colorScheme
    val gap = LocalRhythm.current.gap
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < 430.dp
        val search: @Composable () -> Unit = {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                shape = RoundedCornerShape(20.dp), placeholder = { Text("Найти группу") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                leadingIcon = { Glyph(R.drawable.ic_search) },
                trailingIcon = { if (query.isNotEmpty()) Action(R.drawable.ic_close, "Очистить") { query = "" } })
        }
        val footer: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if(subgroup==0) "Подгруппа · не знаете свою? Выберите обе" else "Подгруппа", fontWeight = FontWeight.Medium)
                Segments(listOf("Обе","1","2"), subgroup) { subgroup = it }
                Button(onClick = { choice?.let { save(it.id, it.name, subgroup) } }, enabled = choice != null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text(if (choice == null) "Выберите группу" else "Готово · ${choice.name}")
                }
            }
        }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
            if (!compact) search()
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (compact) item("search","search") { search() }
                if (filtered.isEmpty()) item("empty","message") { Text(if (groups.isEmpty()) "Загружаем группы…" else "Группа не найдена") }
                items(filtered, key = { it.id }, contentType = { "group" }) { group ->
                    val active = group.id == selected
                    Surface(onClick = { selected = group.id }, shape = RoundedCornerShape(16.dp),
                        color = if (active) colors.primaryContainer else colors.surface,
                        modifier = Modifier.fillMaxWidth().semantics { this.selected = active }) {
                        Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(group.name, Modifier.weight(1f), fontWeight = FontWeight.Medium)
                            if (active) Glyph(R.drawable.ic_check_circle, tint = colors.primary)
                        }
                    }
                }
                if (compact) item("actions","actions") { footer() }
            }
            if (!compact) footer()
        }
    }
}
