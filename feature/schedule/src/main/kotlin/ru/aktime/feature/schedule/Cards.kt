package ru.aktime.feature.schedule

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
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.draw.drawBehind
import kotlin.math.roundToInt

// Largest comfortable scale first. Real wrapping, room labels and subgroup rows decide the fit.
private data class Scale(val title: Int, val meta: Int, val room: Int, val padding: Int, val space: Int) {
    val dense get() = title <= 16
    val tiny get() = title == 14
}
private val scales = listOf(
    Scale(38,23,28,22,14), Scale(31,20,24,18,9), Scale(26,17,21,14,6),
    Scale(23,16,19,11,4), Scale(20,15,17,8,3), Scale(18,14,16,6,2),
    Scale(16,13,14,4,1), Scale(14,12,13,3,1)
)

@Composable
fun AdaptiveScheduleLayout(
    slots: List<Slot>, now: LocalDateTime, hide: Boolean,
    fitAboveOverlay: Boolean = false, onClick: (Slot) -> Unit
) {
    val rhythm = LocalRhythm.current
    val overlay = LocalScheduleBottomOverlay.current
    val visible = slots.visible(now, hide)
    if (LocalProfile.current[Opt.cardHeight] == "content") {
        val pulse = rememberPulse()
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = overlay),
            verticalArrangement = Arrangement.spacedBy(rhythm.gap.coerceAtMost(10.dp))
        ) {
            visible.forEachIndexed { index, slot ->
                key(slot.number) {
                    val anchor = if (index == 0) Modifier.tourAnchor("schedule/pair") else Modifier
                    Box(anchor.fillMaxWidth().heightIn(min = 112.dp)) {
                        PairCard(slot, now, scales[2], click = { pulse(); onClick(slot) }, stretch = false)
                    }
                }
            }
        }
        return
    }
    val weights = slots.map { slot ->
        key(slot.number) {
            animateFloatAsState(if (slot in visible) 1f else 0f, if (rhythm.motion == "full")
                spring(dampingRatio = 1f, stiffness = 420f) else snap(), label = "Место")
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val height = with(density) {
            (constraints.maxHeight - if (fitAboveOverlay) overlay.roundToPx() else 0).coerceAtLeast(0)
        }
        val share = with(density) { height.toDp() } / maxOf(visible.size, 1)
        val start = when {
            share >= 300.dp -> 0
            share >= 180.dp -> 1
            share >= 120.dp -> 2
            share >= 98.dp -> 3
            share >= 80.dp -> 4
            else -> 5
        }
        val gap = when {
            share < 96.dp -> 4.dp
            share < 124.dp -> 6.dp
            else -> rhythm.gap.coerceAtMost(10.dp)
        }
        val pulse = rememberPulse()
        // Keep only the winning scale in the hierarchy after the first fitting pass.
        val active = visible.firstOrNull { it.current(now) }?.number
        val profile = LocalProfile.current
        var chosen by remember(visible, active, profile, density, constraints, height) { mutableIntStateOf(start) }
        SubcomposeLayout(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = overlay)) { bounds ->
            val width = bounds.maxWidth
            val gapPx = gap.roundToPx()
            val fractions = weights.map { it.value }
            val total = fractions.sum().coerceAtLeast(1f)
            val available = height - (gapPx * (total - 1)).roundToInt()
            val touch = 48.dp.roundToPx()
            var index = chosen
            var cells: List<Measurable>
            var minimum: List<Int>
            var free: Int
            while (true) {
                val scale = scales[index]
                cells = subcompose(scale) {
                    slots.forEachIndexed { i, slot ->
                        key(slot.number) {
                            val anchor = if (slot == visible.firstOrNull()) Modifier.tourAnchor("schedule/pair") else Modifier
                            Box(anchor.clip(RoundedCornerShape(rhythm.radius))
                                .graphicsLayer { alpha = weights[i].value }) {
                                if (fractions[i] > 0f) {
                                    PairCard(slot, now, scale, click = { pulse(); onClick(slot) })
                                }
                            }
                        }
                    }
                }
                minimum = cells.map { maxOf(touch, it.minIntrinsicHeight(width)) }
                free = available - minimum.indices.sumOf { (minimum[it] * fractions[it]).roundToInt() }
                if (free >= 0 || index == scales.lastIndex) break
                index++
            }
            if (index != chosen && total == visible.size.toFloat()) chosen = index
            val extra = free.coerceAtLeast(0) / total
            val last = fractions.indexOfLast { it > 0f }
            var y = 0
            val positions = cells.mapIndexed { i, cell ->
                val row = minimum[i] + extra.toInt()
                val portion = if (i == last && free >= 0) maxOf(0, height - y)
                    else (row * fractions[i]).roundToInt()
                val top = y
                y += portion + (gapPx * fractions[i]).roundToInt()
                cell.measure(Constraints.fixed(width, portion)) to top
            }
            layout(width, maxOf(height, y - gapPx)) {
                positions.forEach { (cell, top) -> cell.placeRelative(0, top) }
            }
        }
    }
}

@Composable
internal fun StyleSample(layout: String) {
    val date = LocalDate.of(2026, 12, 17)
    val lesson = Lesson(date.toString(), 2, "Биология", "Биология", teacher = "Москвичева Ю. А.", room = "226")
    val slot = Slot(date, 2, BellScheduleResolver.resolve(date.dayOfWeek, 2), listOf(Course(lesson.subject, listOf(lesson))))
    PairCard(slot, date.atTime(11,30), scales[4], layout, null, stretch = false)
}

@Composable
private fun PairCard(slot: Slot, now: LocalDateTime, scale: Scale, layout: String? = null, click: (() -> Unit)?, stretch: Boolean = true) {
    val p = LocalProfile.current
    val c = MaterialTheme.colorScheme
    val rhythm = LocalRhythm.current
    val current = slot.current(now)
    val edited=LocalEdits.current.any { edit -> edit["newSlot"]==slot.number.toString() && slot.courses.any { it.title==edit["subject"] } }
    val transition = updateTransition(current, label = "Текущая пара")
    val bg by transition.animateColor(transitionSpec = { tween(rhythm.ms) }, label = "Фон") {
        if (it && p[Opt.active] == "fill") c.surfaceContainerHigh else c.surface
    }
    val emphasis by transition.animateColor(transitionSpec = { tween(rhythm.ms) }, label = "Номер") {
        if (it) c.primary else c.surfaceContainerHighest
    }
    val multiple = slot.courses.sumOf { it.variants.size } > 1
    val single = slot.courses.first().variants.first()
    val past = slot.finished(now)
    val ink = if (past) c.onSurfaceVariant else c.onSurface
    val line = current && p[Opt.active] == "line"
    val tiny = scale.tiny && !multiple && slot.bell != null && LocalDensity.current.fontScale <= 1.15f
    val variant = if (tiny || LocalDensity.current.fontScale > 1.45f) "focus" else layout ?: p[Opt.layout]
    val number = if (slot.number == 0) "К" else slot.number.toString()
    val time = slot.bell?.label ?: "Время не указано"
    val style = TextStyle(fontFeatureSettings = "tnum", fontSize = scale.meta.sp,
        lineHeight = (scale.meta + 3).sp, fontWeight = FontWeight.SemiBold)
    val separation = scale.space.dp
    val numberBadge = @Composable {
        Box(Modifier.background(emphasis, RoundedCornerShape(50))
            .sizeIn(minWidth = (scale.meta + 10).dp, minHeight = (scale.meta + 10).dp),
            contentAlignment = Alignment.Center) {
            Text(number, style = style, color = if (current) c.onPrimary else ink)
        }
    }
    val timing = @Composable { withBadge: Boolean, withRoom: Boolean ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (scale.dense) 5.dp else 9.dp)) {
            if (withBadge) numberBadge()
            Text(time, Modifier.weight(1f), style = style, color = ink)
            if (current) Box(Modifier.size(7.dp).background(c.primary, RoundedCornerShape(50)))
            if (tiny && single.teacher.isNotBlank()) {
                val name = if (single.teacher.length > 18) single.teacher.substringBefore(' ') else teacher(single,p)
                Text(name, Modifier.weight(1f), style = style, color = c.onSurfaceVariant)
            }
            if (!multiple && withRoom) RoomBadge(single.room, current, scale.room)
        }
    }
    val subjects = @Composable {
        slot.courses.forEach { course ->
            Text(course.title, fontSize = scale.title.sp, lineHeight = (scale.title + 3).sp,
                color = ink, fontWeight = FontWeight.Bold, letterSpacing = (-.35).sp,
                style = TextStyle(hyphens = androidx.compose.ui.text.style.Hyphens.Auto,
                    localeList = androidx.compose.ui.text.intl.LocaleList("ru-RU")))
            if (!tiny) course.variants.forEach { item ->
                VariantLine(item, multiple, current, scale.meta, scale.room)
            }
        }
    }
    val cardSize = if (stretch) Modifier.fillMaxSize() else Modifier.fillMaxWidth().heightIn(min = 112.dp)
    Panel(cardSize.clip(RoundedCornerShape(rhythm.radius)).then(if (click != null) Modifier.clickable(onClick = click) else Modifier)
        .semantics(mergeDescendants = true) { if (current || edited) stateDescription = listOfNotNull("Сейчас идёт".takeIf { current },"Замена".takeIf { edited }).joinToString(" · ") },
        color = bg, border = if (current && !line) BorderStroke(if (p[Opt.active]=="outline") 2.dp else 1.dp,c.primary) else null) {
        Column(cardSize.drawLineIf(line || edited,c.primary)
            .padding(horizontal = if (scale.dense) 10.dp else 16.dp, vertical = scale.padding.dp),
            verticalArrangement = Arrangement.spacedBy(separation, Alignment.CenterVertically)) {
            when {
                variant == "combined" -> {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (scale.dense) 9.dp else 14.dp)) {
                        Text(if (slot.number == 0) number else number.padStart(2, '0'),
                            fontSize = (scale.meta * 2.3f).sp, lineHeight = (scale.meta * 2.45f).sp,
                            fontWeight = FontWeight.Black, letterSpacing = (-1.3).sp,
                            color = if (past) c.onSurfaceVariant else c.primary, style = style)
                        if (slot.bell != null) {
                            val bell = requireNotNull(slot.bell)
                            val rail = if (current) c.primary else c.outline
                            Row(Modifier.weight(1f).clearAndSetSemantics { contentDescription = bell.label },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                Canvas(Modifier.width(6.dp).height((scale.meta + 9).dp)) {
                                    val r = size.width / 2
                                    val top = androidx.compose.ui.geometry.Offset(r,r)
                                    val bottom = androidx.compose.ui.geometry.Offset(r,size.height-r)
                                    drawLine(rail,top,bottom,1.dp.toPx())
                                    drawCircle(rail,r,top)
                                    drawCircle(rail,r,bottom)
                                    drawCircle(bg,r * .55f,bottom)
                                }
                                Column {
                                    Text(bell.start.toString(), style = style, color = ink)
                                    Text(bell.end.toString(), style = style, color = c.onSurfaceVariant)
                                }
                            }
                        } else {
                            Text(time, Modifier.weight(1f), style = style, color = ink)
                        }
                        if (!multiple) RoomBadge(single.room,current,scale.room + 4, expanded = true, square = false)
                    }
                    subjects()
                }
                variant == "time" && slot.bell != null -> {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(requireNotNull(slot.bell).start.toString(), style = style, fontSize = (scale.meta + 2).sp, color = ink)
                            Box(Modifier.padding(vertical = 4.dp).size(2.dp,scale.meta.dp).background(c.primary))
                            Text(requireNotNull(slot.bell).end.toString(), style = style, color = c.onSurfaceVariant)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(separation)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                numberBadge()
                                Spacer(Modifier.weight(1f))
                                if (!multiple) RoomBadge(single.room,current,scale.room)
                            }
                            subjects()
                        }
                    }
                }
                variant == "room" && !multiple && single.room.isNotBlank() -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(separation)) {
                            timing(true,false)
                            subjects()
                        }
                        RoomBadge(single.room,current,scale.room + 6, expanded = true)
                    }
                }
                variant == "ticket" -> {
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(separation)) { subjects() }
                        numberBadge()
                    }
                    Canvas(Modifier.fillMaxWidth().height(1.dp)) {
                        drawLine(c.outlineVariant, androidx.compose.ui.geometry.Offset.Zero,
                            androidx.compose.ui.geometry.Offset(size.width,0f), 1.dp.toPx(),
                            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(),4.dp.toPx())))
                    }
                    timing(false,true)
                }
                variant == "number" -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(number.padStart(if (slot.number == 0) 1 else 2, '0'),
                            fontSize = (scale.title * 1.65f).sp, fontWeight = FontWeight.Black,
                            letterSpacing = (-1.5).sp, color = c.primary)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(separation)) {
                            timing(false,true)
                            subjects()
                        }
                    }
                }
                else -> {
                    timing(true,true)
                    subjects()
                }
            }
            val mark = LocalStudyNotes.current.forSlot(p.group, p.subgroup, slot)
            if (mark != null) {
                val finished = slot.finished(now)
                StudyBadge(if (finished) "Пропущено" else "Пропуск запланирован", attention = finished)
            }
            if (current && p[Opt.bar]) LinearProgressIndicator(
                progress = { requireNotNull(slot.bell).progress(now.toLocalTime()) },
                modifier = Modifier.fillMaxWidth().height(3.dp), trackColor = c.outlineVariant, drawStopIndicator = {})
        }
    }
}

private fun Modifier.drawLineIf(visible: Boolean, color: Color) = if (!visible) this else drawBehind {
    drawRect(color, size = size.copy(width = 5.dp.toPx()))
}

private fun teacher(item: Lesson, p: Profile) =
    if (p[Opt.teacher] == "short") item.teacher.substringBefore(' ') else item.teacher

@Composable
internal fun VariantLine(item: Lesson, multiple: Boolean, active: Boolean, meta: Int = 15, room: Int = 17) {
    if (!multiple && item.teacher.isEmpty()) return
    val p = LocalProfile.current
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (multiple && item.subgroup != null) {
            Text(if (item.subgroup == 1) "①" else "②", color = colors.primary,
                modifier = Modifier.clearAndSetSemantics { contentDescription = "Подгруппа ${item.subgroup}" })
        }
        Text(teacher(item,p), Modifier.weight(1f), color = colors.onSurfaceVariant,
            fontSize = meta.sp, lineHeight = (meta + 3).sp)
        if (multiple) RoomBadge(item.room, active, room)
    }
}

@Composable
internal fun RoomBadge(text: String, active: Boolean, size: Int, expanded: Boolean = false, square: Boolean = true) {
    if (text.isBlank()) return
    val c = MaterialTheme.colorScheme
    val profile = LocalProfile.current
    val style = profile[Opt.room]
    val glass = profile[Opt.preset] == "glass"
    val pill = style == "pill"
    val dense = size <= 14
    val shape = if (expanded) RoundedCornerShape(if (square) 16.dp else 13.dp) else RoundedCornerShape(50)
    Surface(shape = shape, color = when {
        !pill -> Color.Transparent
        active -> if (glass) c.primaryContainer else c.primary
        else -> c.surfaceContainerHigh
    }, border = if (style == "outline") BorderStroke(1.dp, c.primary) else null) {
        Box(Modifier.widthIn(max = if (expanded) 118.dp else 110.dp)
            .heightIn(min = if (expanded) (size * if (square) 2.55f else 1.85f).dp else 0.dp)
            .padding(horizontal = if (dense) 6.dp else 10.dp, vertical = if (dense) 1.dp else 3.dp),
            contentAlignment = Alignment.Center) {
            Text(text, Modifier.clearAndSetSemantics { contentDescription = "Аудитория $text" },
                fontWeight = FontWeight.Bold, fontSize = size.sp, lineHeight = (size + 3).sp,
                style = TextStyle(fontFeatureSettings = "tnum"), color = when {
                    glass && active && pill -> c.onPrimaryContainer
                    glass && pill -> c.onSurface
                    active && pill -> c.onPrimary
                    else -> c.primary
                })
        }
    }
}
