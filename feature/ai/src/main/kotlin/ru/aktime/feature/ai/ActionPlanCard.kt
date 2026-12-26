package ru.aktime.feature.ai

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.aktime.core.ai.*
import ru.aktime.core.designsystem.DayBadge
import ru.aktime.core.designsystem.Panel
import ru.aktime.core.designsystem.rememberPulse

@Composable
internal fun ActionPlanCard(
    plan: PendingPlan,
    undoSnapshot: UndoSnapshot?,
    busy: Boolean,
    onApply: (Set<String>) -> Unit,
    onReject: () -> Unit,
    onUndo: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    val riskContainer = if (dark) Color(0xFF5A1F26) else Color(0xFFFFDAD6)
    val onRiskContainer = if (dark) Color(0xFFFFDAD6) else Color(0xFF7A0010)
    val riskText = if (dark) Color(0xFFFFB4AB) else Color(0xFFB3261E)
    val riskCardTint = if (dark) Color(0xFF2F171B) else Color(0xFFFFF1F0)
    val pulse = rememberPulse()
    var selected by rememberSaveable(plan.id) { mutableStateOf(plan.items.map { it.id }) }
    val hasHighRisk = plan.items.any { it.risk == ActionRisk.HIGH_RISK }

    Panel(
        modifier = Modifier.fillMaxWidth(),
        color = if (!plan.resolved && hasHighRisk) riskCardTint else colors.surfaceContainerHigh
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (plan.resolved) "План действий" else "Подтвердите (${plan.items.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (hasHighRisk) {
                    DayBadge("Высокий риск", riskContainer, onRiskContainer)
                }
            }

            plan.items.forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider()
                val checked = item.id in selected
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .then(
                                if (!plan.resolved && !busy) {
                                    Modifier.toggleable(checked, role = Role.Checkbox) { on ->
                                        selected = if (on) selected + item.id else selected - item.id
                                    }
                                } else Modifier
                            )
                            .heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!plan.resolved) {
                            Checkbox(checked = checked, onCheckedChange = null, enabled = !busy)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall)
                            if (item.summary.isNotBlank()) {
                                Text(item.summary, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                        }
                        if (plan.resolved) {
                            val badgeText = when {
                                undoSnapshot?.undone == true && item.status == ActionStatus.APPLIED -> "Отменено"
                                item.status == ActionStatus.APPLIED -> "Применено"
                                item.status == ActionStatus.SKIPPED -> "Пропущено"
                                item.status == ActionStatus.REJECTED -> "Отклонено"
                                item.status == ActionStatus.FAILED -> "Ошибка"
                                else -> "Ожидает"
                            }
                            DayBadge(
                                badgeText,
                                if (item.status == ActionStatus.FAILED) riskContainer else colors.secondaryContainer,
                                if (item.status == ActionStatus.FAILED) onRiskContainer else colors.onSecondaryContainer
                            )
                        } else if (item.risk == ActionRisk.HIGH_RISK) {
                            DayBadge("Риск", riskContainer, onRiskContainer)
                        }
                    }
                    if (item.before.isNotBlank()) {
                        DiffBox("Было", item.before, isCurrent = false)
                    }
                    if (item.after.isNotBlank()) {
                        DiffBox("Стало", item.after, isCurrent = true)
                    }
                    if (item.riskNote.isNotBlank()) {
                        Text(item.riskNote, style = MaterialTheme.typography.bodySmall, color = riskText)
                    }
                    if (!item.reversible && !plan.resolved) {
                        Text("Необратимое действие — отменить через Undo нельзя.",
                            style = MaterialTheme.typography.bodySmall, color = riskText)
                    }
                }
            }

            if (!plan.resolved) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { pulse(); onApply(selected.toSet()) },
                        enabled = !busy && selected.isNotEmpty(),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("Применить выбранное (${selected.size})") }
                    OutlinedButton(
                        onClick = { pulse(); onReject() },
                        enabled = !busy,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("Отклонить") }
                }
            } else if (undoSnapshot?.canUndo == true) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
                    TextButton(
                        onClick = { pulse(); onUndo() },
                        enabled = !busy,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("Отменить изменения") }
                }
            } else if (undoSnapshot?.undone == true) {
                Text("Изменения отменены.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DiffBox(label: String, value: String, isCurrent: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = if (isCurrent) colors.secondaryContainer.copy(alpha = 0.7f) else colors.surfaceContainer
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodySmall)
        }
    }
}
