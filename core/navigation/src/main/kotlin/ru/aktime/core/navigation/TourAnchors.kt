package ru.aktime.core.navigation

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned

class TourTarget(val id: String, val reportBounds: (Rect?) -> Unit)

val LocalTourTarget = staticCompositionLocalOf<TourTarget?> { null }
val LocalOpenTour = staticCompositionLocalOf<(() -> Unit)?> { null }

fun Modifier.tourAnchor(id: String): Modifier = composed {
    val target = LocalTourTarget.current
    if (target?.id != id) return@composed Modifier
    DisposableEffect(target) { onDispose { target.reportBounds(null) } }
    Modifier.onGloballyPositioned { target.reportBounds(it.boundsInRoot().takeUnless(Rect::isEmpty)) }
}
