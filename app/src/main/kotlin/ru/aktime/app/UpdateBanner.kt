package ru.aktime.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ru.aktime.core.designsystem.GlassBannerSurface

@Composable
internal fun UpdateBanner(
    status: UpdateStatus,
    dismiss: () -> Unit,
    download: () -> Unit,
    install: (UpdateStatus.Ready) -> Unit,
    modifier: Modifier = Modifier
) {
    GlassBannerSurface(modifier) {
        Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("AKTime ${status.release.version}", style = MaterialTheme.typography.titleMedium)
            when (status) {
                is UpdateStatus.Available -> UpdateMessage(status.error, "Доступно обновление")
                is UpdateStatus.Ready -> UpdateMessage(status.error, "Обновление скачано")
                is UpdateStatus.Downloading -> {
                    Text("Скачиваем обновление · ${status.percent}%", style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(progress = { status.percent / 100f },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                }
            }
            if (status !is UpdateStatus.Downloading) {
                FlowRow(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    TextButton(onClick = dismiss) { Text("Позже") }
                    when (status) {
                        is UpdateStatus.Available -> Button(onClick = download) {
                            Text(if (status.error == null) "Обновить" else "Повторить")
                        }
                        is UpdateStatus.Ready -> Button(onClick = { install(status) }) { Text("Установить") }
                        is UpdateStatus.Downloading -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateMessage(error: String?, description: String) {
    Text(error ?: description, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium,
        color = if (error == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
}
