package dev.neki

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.unit.*

internal fun List<Tool>.moving(from: Int,to: Int): List<Tool> {
    if (from == to || from !in indices || to !in indices) return this
    return toMutableList().apply { add(to,removeAt(from)) }
}

internal enum class ToolPreset(val title: String, val tools: List<Tool>) {
    CHAT("Переписка",listOf(Tool.EMOJI,Tool.CLIPS,Tool.MACROS,Tool.FAVORITES,Tool.TRANSLATE,Tool.SIGNS)),
    EDIT("Правка",listOf(Tool.EDIT,Tool.CLIPS,Tool.NUMPAD,Tool.MACROS,Tool.TRANSLATE,Tool.SIGNS)),
    STYLE("Оформление",listOf(Tool.THEMES,Tool.FONTS,Tool.FAVORITES,Tool.EMOJI,Tool.SIGNS,Tool.SETTINGS));

    fun applyTo(order: List<Tool>,count: Int): List<Tool> {
        val pinned = tools.take(count)
        return pinned + order.filterNot { it in pinned }
    }
}

internal fun List<Tool>.encoded() = joinToString(",") { it.name }

// Keep BOARD in the serialized order so older versions can import it.
internal fun visibleTools(order: String?) = toolSequence(order).filterNot { it == Tool.BOARD }
internal fun List<Tool>.toolbarValue() = (this + Tool.BOARD).distinct().encoded()

@Composable
internal fun ToolGrid(area: Dp,oneHand: Boolean,floating: Boolean,scroll: ScrollState,order: String?,count: Int,save: (String) -> Unit,select: (Tool) -> Unit) {
    val tools = remember(order) { visibleTools(order) }
    val colors = LocalKeyColors.current
    var from by remember(order) { mutableIntStateOf(-1) }
    var to by remember(order) { mutableIntStateOf(-1) }
    var translation by remember(order) { mutableStateOf(Offset.Zero) }
    val currentSave by rememberUpdatedState(save)
    val visible = remember(from,to,tools) { tools.moving(from,to) }
    BoxWithConstraints(Modifier.fillMaxWidth().height(area).padding(horizontal = 4.dp)) {
        val style = MaterialTheme.typography.labelSmall
        val measure = rememberTextMeasurer(cacheSize = tools.size)
        val density = LocalDensity.current
        val board = maxWidth
        fun Tool.caption() = if (this == Tool.CLIPS) "Буфер" else title
        val compact = oneHand || floating || area < 185.dp
        val icon = if (compact) (area.value / 11f).coerceIn(15f,18f) else 18f
        val (cols,cells) = remember(board,oneHand,floating,compact,icon,style,density,measure,tools,count) {
            with(density) {
                val preferred = when {
                    oneHand || floating -> 3
                    board >= 580.dp -> 6
                    else -> 4
                }
                val columns = (board/maxOf(67.dp,style.lineHeight.toDp()*3.6f)).toInt().coerceIn(2,preferred)
                val limits = Constraints(maxWidth = ((board / columns - 6.dp).roundToPx()).coerceAtLeast(1))
                val labels = tools.map { measure.measure(it.caption(),style,constraints = limits).size.height.toDp() }
                val groups = labels.take(count).chunked(columns) + labels.drop(count).chunked(columns)
                val regular = maxOf(48.dp,labels.max()+25.dp)
                columns to groups.map { row ->
                    if (compact) maxOf(42.dp,row.max()+icon.dp+7.dp) else regular
                }
            }
        }
        val pinnedRows = (count+cols-1)/cols
        val header = lineSpace(MaterialTheme.typography.labelMedium)+2.dp
        val width = board / cols
        val inset = if (compact) 1.dp else 0.dp
        val offsets = remember(cells,header,pinnedRows) {
            cells.runningFold(header) { y,h -> y+h }.mapIndexed { row,y -> if (row < pinnedRows) y else y+header }
        }
        val other = offsets[pinnedRows]-header
        fun row(i: Int) = if (i < count) i/cols else pinnedRows + (i-count)/cols
        fun left(i: Int) = width * (if (i < count) i%cols else (i-count)%cols)
        // At the scroll limit and on return from another panel, keep the
        // first visible tile clear of the header. Do not snap during a drag.
        val overflow = offsets.last()+inset*2-area
        val stops = remember(offsets,other) { (listOf(0.dp,other)+offsets.dropLast(1)).sorted() }
        val tail = if (compact && overflow > 0.dp)
            (stops.firstOrNull { it >= overflow } ?: overflow)-overflow else 0.dp
        LaunchedEffect(scroll,board,area,stops) {
            if (compact && scroll.value > 0) {
                val nearest = with(density) { stops.minBy { kotlin.math.abs(it.roundToPx()-scroll.value) }.roundToPx() }
                scroll.scrollTo(nearest)
            }
        }
        Box(Modifier.fillMaxWidth().verticalScroll(scroll).padding(top = inset,bottom = inset+tail)) {
          Box(Modifier.fillMaxWidth().height(offsets.last())
            .pointerInput(order,count,cols,offsets) {
                fun index(pt: Offset): Int {
                    val pin = pt.y < other.toPx()
                    val first = if (pin) 0 else count
                    val col = (pt.x/size.width*cols).toInt().coerceIn(0,cols-1)
                    val line = offsets.indexOfLast { it.toPx() <= pt.y }
                    val local = (line - if (pin) 0 else pinnedRows).coerceAtLeast(0)
                    return (first+local*cols+col).coerceAtMost(if (pin) count-1 else tools.lastIndex)
                }
                var start = Offset.Zero
                fun reset() { from = -1; to = -1; translation = Offset.Zero }
                detectDragGesturesAfterLongPress(onDragStart = { pt ->
                    start = pt
                    from = index(pt).takeIf { it in tools.indices } ?: -1
                    to = from
                },onDragCancel = ::reset,onDragEnd = {
                    if (from >= 0 && from != to) currentSave(tools.moving(from,to).toolbarValue())
                    reset()
                }) { change,delta ->
                    if (from >= 0) {
                        change.consume()
                        translation += delta
                        to = index(start+translation).coerceAtMost(tools.lastIndex)
                    }
                }
            }) {
            PanelSection("Закреплено",Modifier.height(header))
            PanelSection("Остальные",Modifier.absoluteOffset(y = other).height(header))
            visible.forEachIndexed { i,tool ->
                val pinned = i < count
                val moving = from >= 0 && i == to
                val base = if (moving) from else i
                val tint = if (pinned) colors.action else colors.key
                val touch = remember(tool) { MutableInteractionSource() }
                Surface(onClick = { if (from < 0) select(tool) },interactionSource = touch,
                    modifier = Modifier.absoluteOffset(left(base),offsets[row(base)])
                        .size(width,cells[row(base)]).zIndex(if (moving) 1f else 0f).padding(2.dp).respond(touch)
                        .graphicsLayer {
                            if (moving) {
                                translationX = translation.x
                                translationY = translation.y
                                scaleX = 1.08f
                                scaleY = 1.08f
                            }
                        },shape = RoundedCornerShape(if (moving) 26.dp else 18.dp),
                    color = if (moving) colors.enter else tint,contentColor = if (moving) colors.enter.ink() else if (pinned) colors.symbol else colors.ink) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.Center) {
                        KeyLabel(tool.glyph,LocalContentColor.current,icon.sp)
                        Text(tool.caption(),style = style,textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
    }
}
