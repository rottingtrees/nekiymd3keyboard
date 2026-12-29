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

@Composable
internal fun ToolGrid(area: Dp,order: String?,count: Int,save: (String) -> Unit,select: (Tool) -> Unit) {
    val tools = remember(order) { toolSequence(order) }
    val colors = MaterialTheme.colorScheme
    var from by remember(order) { mutableIntStateOf(-1) }
    var to by remember(order) { mutableIntStateOf(-1) }
    var translation by remember(order) { mutableStateOf(Offset.Zero) }
    val currentSave by rememberUpdatedState(save)
    val visible = remember(from,to,tools) { tools.moving(from,to) }
    val columns = if (area < 192.dp) 5 else 4
    val rows = (tools.size+columns-1)/columns
    val cell = ((area-8.dp)/rows).coerceAtLeast(46.dp)
    Box(Modifier.fillMaxWidth().height(area).verticalScroll(rememberScrollState()).padding(4.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(cell*rows)
            .pointerInput(order,rows,columns,cell) {
                val w = size.width.toFloat()/columns
                val h = size.height.toFloat()/rows
                fun index(pt: Offset): Int {
                    val col = (pt.x/w).toInt().coerceIn(0,columns-1)
                    val row = (pt.y/h).toInt().coerceIn(0,rows-1)
                    return row*columns+col
                }
                var start = Offset.Zero
                fun reset() { from = -1; to = -1; translation = Offset.Zero }
                detectDragGesturesAfterLongPress(onDragStart = { pt ->
                    start = pt
                    from = index(pt).takeIf { it in tools.indices } ?: -1
                    to = from
                },onDragCancel = ::reset,onDragEnd = {
                    if (from >= 0 && from != to) currentSave(tools.moving(from,to).encoded())
                    reset()
                }) { change,delta ->
                    if (from >= 0) {
                        change.consume()
                        translation += delta
                        to = index(start+translation).coerceAtMost(tools.lastIndex)
                    }
                }
            }) {
            val width = maxWidth/columns
            visible.forEachIndexed { i,tool ->
                val pinned = i < count
                val moving = from >= 0 && i == to
                val base = if (moving) from else i
                val tint = if (pinned) colors.secondaryContainer else colors.surfaceContainerHigh
                Surface(onClick = { if (from < 0) select(tool) },
                    modifier = Modifier.absoluteOffset(width*(base%columns),cell*(base/columns))
                        .size(width,cell).zIndex(if (moving) 1f else 0f).padding(2.dp)
                        .graphicsLayer {
                            if (moving) {
                                translationX = translation.x
                                translationY = translation.y
                                scaleX = 1.08f
                                scaleY = 1.08f
                            }
                        },shape = RoundedCornerShape(if (moving) 26.dp else 18.dp),
                    color = if (moving) colors.primary else tint) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.Center) {
                        KeyLabel(tool.glyph,if (moving) colors.onPrimary else colors.primary)
                        Text(tool.title,style = MaterialTheme.typography.labelSmall,textAlign = TextAlign.Center,
                            maxLines = if (cell < 66.dp) 1 else 2,overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
