package ru.aktime.core.designsystem

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import android.os.Build
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.launch
import ru.aktime.core.preferences.Opt

@Composable
fun GlassDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val glass = LocalProfile.current[Opt.preset] == "glass"
    val radius = 18.dp
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = if (glass) Modifier.overlayGlass(radius, MenuDefaults.containerColor) else Modifier,
        containerColor = if (glass) Color.Transparent else MenuDefaults.containerColor,
        shape = if (glass) RoundedCornerShape(radius) else MenuDefaults.shape,
        content = content
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassBottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(),
    content: @Composable ColumnScope.() -> Unit
) {
    val glass = LocalProfile.current[Opt.preset] == "glass"
    val colors = MaterialTheme.colorScheme
    val radius = 28.dp
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = if (glass) Color.Transparent else BottomSheetDefaults.ContainerColor,
        contentColor = if (glass) colors.onSurface else contentColorFor(BottomSheetDefaults.ContainerColor),
        shape = if (glass) RoundedCornerShape(topStart = radius, topEnd = radius) else BottomSheetDefaults.ExpandedShape,
        dragHandle = if (glass) null else ({ BottomSheetDefaults.DragHandle() })
    ) {
        // Draw inside the moving sheet. The sheet modifier is outside its swipe offset.
        if (glass) {
            val underneath = LocalGlassOverlayBackdrop.current
            val sheet = if (underneath != null && Build.VERSION.SDK_INT >= 31) rememberGlassLayer(underneath) else null
            val body = Modifier.fillMaxWidth()
                .then(if (sheet == null) Modifier else Modifier.captureForGlass(sheet)).overlayGlass(radius, colors.surface)
            val scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalGlassOverlayBackdrop provides (sheet ?: underneath)) {
                Column(body) {
                    Box(Modifier.align(Alignment.CenterHorizontally).semantics(mergeDescendants = true) {
                        dismiss("Закрыть панель") {
                            scope.launch { sheetState.hide(); if (!sheetState.isVisible) onDismissRequest() }
                            true
                        }
                        if (sheetState.currentValue == SheetValue.PartiallyExpanded && sheetState.hasExpandedState) {
                            expand("Развернуть панель") { scope.launch { sheetState.expand() }; true }
                        } else if (sheetState.hasPartiallyExpandedState) {
                            collapse("Свернуть панель") { scope.launch { sheetState.partialExpand() }; true }
                        }
                    }) {
                        BottomSheetDefaults.DragHandle()
                    }
                    content()
                }
            }
        } else content()
    }
}

@Composable
fun GlassAlertDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null
) {
    val glass = LocalProfile.current[Opt.preset] == "glass"
    val radius = 28.dp
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = title,
        text = text,
        confirmButton = confirmButton,
        dismissButton = dismissButton,
        modifier = if (glass) Modifier.overlayGlass(radius, AlertDialogDefaults.containerColor) else Modifier,
        containerColor = if (glass) Color.Transparent else AlertDialogDefaults.containerColor,
        shape = if (glass) RoundedCornerShape(radius) else AlertDialogDefaults.shape
    )
}
