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
import androidx.compose.ui.text.style.TextOverflow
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
internal fun ToolGrid(area: Dp,scroll: ScrollState,order: String?,count: Int,save: (String) -> Unit,select: (Tool) -> Unit) {
    val tools = remember(order) { visibleTools(order) }
    val colors = LocalKeyColors.current
    var from by remember(order) { mutableIntStateOf(-1) }
    var to by remember(order) { mutableIntStateOf(-1) }
    var translation by remember(order) { mutableStateOf(Offset.Zero) }
    val currentSave by rememberUpdatedState(save)
    val visible = remember(from,to,tools) { tools.moving(from,to) }
    BoxWithConstraints(Modifier.fillMaxWidth().height(area).padding(horizontal = 4.dp)) {
        val label = lineSpace(MaterialTheme.typography.labelSmall)
        val slot = maxOf(74.dp,label*5f)
        val cols = (maxWidth/slot).toInt().coerceIn(2,8)
        val limit = (maxWidth/maxOf(68.dp,label*4.4f)).toInt().coerceAtLeast(2)
        val pinnedRows = (count+limit-1)/limit
        val topColumns = (count+pinnedRows-1)/pinnedRows
        val rest = tools.size-count
        val bottomColumns = if (rest <= cols*2 && rest > cols) (rest+1)/2 else cols
        val rows = pinnedRows + (rest+bottomColumns-1)/bottomColumns
        val header = lineSpace(MaterialTheme.typography.labelMedium)+4.dp
        val cell = maxOf(((area-header*2)/rows).coerceAtMost(80.dp),28.dp+label*2)
        val boardWidth = maxWidth
        fun width(i: Int) = boardWidth / if (i < count) topColumns else bottomColumns
        fun left(i: Int) = width(i) * (if (i < count) i%topColumns else (i-count)%bottomColumns)
        fun top(i: Int) = if (i < count) header + cell*(i/topColumns)
            else header*2 + cell*(pinnedRows+(i-count)/bottomColumns)
        Box(Modifier.fillMaxWidth().verticalScroll(scroll)) {
          Box(Modifier.fillMaxWidth().height(header*2 + cell*rows)
            .pointerInput(order,count,topColumns,bottomColumns,cell) {
                fun index(pt: Offset): Int {
                    val pin = pt.y < (header+cell*pinnedRows).toPx()
                    val first = if (pin) 0 else count
                    val n = if (pin) topColumns else bottomColumns
                    val col = (pt.x/size.width*n).toInt().coerceIn(0,n-1)
                    val row = ((pt.y-top(first).toPx())/cell.toPx()).toInt().coerceAtLeast(0)
                    return (first+row*n+col).coerceAtMost(if (pin) count-1 else tools.lastIndex)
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
            PanelSection("Остальные",Modifier.absoluteOffset(y = header+cell*pinnedRows).height(header))
            visible.forEachIndexed { i,tool ->
                val pinned = i < count
                val moving = from >= 0 && i == to
                val base = if (moving) from else i
                val tint = if (pinned) colors.action else colors.key
                Surface(onClick = { if (from < 0) select(tool) },
                    modifier = Modifier.absoluteOffset(left(base),top(base))
                        .size(width(base),cell).zIndex(if (moving) 1f else 0f).padding(2.dp)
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
                        KeyLabel(tool.glyph,LocalContentColor.current,18.sp)
                        Text(if (tool == Tool.CLIPS) "Буфер" else tool.title,style = MaterialTheme.typography.labelSmall,textAlign = TextAlign.Center,
                            maxLines = 2,overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    }
}
