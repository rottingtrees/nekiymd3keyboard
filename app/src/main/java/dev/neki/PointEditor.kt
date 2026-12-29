package dev.neki

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.*
import kotlin.math.roundToInt

internal const val POINT_SHAPE = 40
internal val pointKeys = List(8) { intPreferencesKey("vertex$it") }
internal val pointDefaults = listOf(
    15 to 0,85 to 0,100 to 15,100 to 85,85 to 100,15 to 100,0 to 85,0 to 15
).map { (x,y) -> packPoint(x.toFloat(),y.toFloat()) }

// Each vertex occupies one preference, with x and y in whole percentages.
internal fun packPoint(x: Float, y: Float) =
    y.roundToInt().coerceIn(0,100) * 101 + x.roundToInt().coerceIn(0,100)

internal fun Preferences?.vertex(i: Int): Offset {
    val code = this?.get(pointKeys[i]) ?: pointDefaults[i]
    return Offset((code % 101).toFloat(),(code / 101).toFloat())
}

@Composable
internal fun Editor.PointEditor() {
    SectionTitle("Контур по точкам")
    Note("Перетащите вершину или выберите её номер и сдвигайте стрелками. Размер области нажатия сохранится.")
    val color = MaterialTheme.colorScheme.primary
    val paper = MaterialTheme.colorScheme.surface
    var selected by remember { mutableIntStateOf(0) }
    val current by rememberUpdatedState(this)
    Box(Modifier.fillMaxWidth(),contentAlignment = androidx.compose.ui.Alignment.Center) {
        Canvas(Modifier.size(196.dp,220.dp).semantics { contentDescription = "Редактор контура" }
            .pointerInput(Unit) {
                val pad = 18.dp.toPx()
                val w = (size.width - 2*pad).coerceAtLeast(1f)
                val h = (size.height - 2*pad).coerceAtLeast(1f)
                var active = -1
                detectDragGestures(onDragStart = { pos ->
                    active = pointKeys.indices.minBy { i ->
                        val v = current.p.vertex(i)
                        (Offset(pad+v.x*w/100,pad+v.y*h/100)-pos).getDistanceSquared()
                    }
                    selected = active
                },onDragCancel = { current.draft = current.p },onDragEnd = {
                    if (active < 0) return@detectDragGestures
                    val key = pointKeys[active]
                    current.draft[key]?.let { current.save(key,it) }
                }) { event,_ ->
                    event.consume()
                    val pos = event.position
                    val code = packPoint((pos.x-pad)*100/w,(pos.y-pad)*100/h)
                    val editor = current
                    if (editor.draft[pointKeys[active]] != code)
                        editor.draft = editor.p.toMutablePreferences().apply { this[pointKeys[active]] = code }
                }
            }) {
            val pad = 18.dp.toPx()
            fun point(i: Int): Offset {
                val v = draft.vertex(i)
                return Offset(pad + v.x*(size.width-2*pad)/100,pad + v.y*(size.height-2*pad)/100)
            }
            val path = Path()
            pointKeys.indices.forEach { i ->
                val v = point(i)
                if (i == 0) path.moveTo(v.x,v.y) else path.lineTo(v.x,v.y)
            }
            path.close()
            drawPath(path,color.copy(alpha=.16f))
            drawPath(path,color,style=Stroke(2.dp.toPx()))
            pointKeys.indices.forEach { i ->
                drawCircle(color,8.dp.toPx(),point(i))
                if (i != selected) drawCircle(paper,5.dp.toPx(),point(i))
            }
        }
    }
    Options(pointKeys.indices.map { (it+1).toString() },selected) { selected = it }
    val v = p.vertex(selected)
    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceEvenly) {
        listOf("←","↑","↓","→").forEachIndexed { i,arrow ->
            TextButton({
                save(pointKeys[selected],packPoint(v.x + when(i) { 0 -> -1; 3 -> 1; else -> 0 },
                    v.y + when(i) { 1 -> -1; 2 -> 1; else -> 0 }))
            }) { Text(arrow) }
        }
    }
    TextButton({ change { pointKeys.forEach { remove(it) } } }) { Text("Сбросить контур") }
}
