package dev.neki

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

@Composable
internal fun ClipboardCat() {
    var round by remember { mutableStateOf(CatRound()) }
    val misses = round.misses
    val last = round.last
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large, color = colors.tertiaryContainer) {
        Column(Modifier.fillMaxWidth().padding(8.dp)) {
            if (round.won) {
                Text(if (misses == 0) "Без ошибок! Вы приняты на должность котокопира."
                    else "Кот найден! Копий накормлено — $misses. Счёт отправлен мышке.")
                TextButton(onClick = { round = CatRound() }) { Text("Ещё раз 🐾") }
                return@Column
            }
            Text(when {
                last >= 0 -> when (misses % 3) {
                    1 -> "Копия съела клик. Ищи подмигивание!"
                    2 -> "Этот требует сметану. Кто подмигнул?"
                    else -> "Мяу.jpg тоже хочет домой. Ищи подмигивание!"
                }
                round.count == 3 -> "Найди оригинал — он подмигивает!"
                round.count == 4 -> "Упс, нажал Ctrl+V. Кто подмигивает?"
                else -> "Клавишу заело! Где хитрый прищур?"
            },Modifier.semantics { liveRegion = LiveRegionMode.Polite },style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth()) {
                repeat(round.count) { index ->
                    val wink = index == round.original
                    val bounce = remember { Animatable(0f) }
                    LaunchedEffect(round) {
                        bounce.snapTo(0f)
                        if (last == index || last < 0 && round.count > 3) {
                            bounce.animateTo(-5f)
                            bounce.animateTo(0f)
                        }
                    }
                    IconButton(onClick = { round = round.tap(index) },modifier = Modifier.weight(1f).semantics {
                        contentDescription = if (wink) "Кот подмигивает" else "Кот с открытыми глазами"
                    }) {
                        val fur = colors.onTertiaryContainer
                        val eyes = colors.tertiaryContainer
                        Canvas(Modifier.size(38.dp).graphicsLayer { translationY = bounce.value.dp.toPx() }) {
                            val u = size.minDimension / 20f
                            fun point(x: Int,y: Int) = Offset(x*u,y*u)
                            drawPath(Path().apply {
                                moveTo(2*u,11*u)
                                lineTo(2*u,2*u)
                                lineTo(10*u,8*u)
                                lineTo(18*u,2*u)
                                lineTo(18*u,11*u)
                                close()
                            },fur)
                            drawCircle(fur,8*u,point(10,11))
                            drawCircle(eyes,1.4f*u,point(7,10))
                            if (wink) drawLine(eyes,point(12,10),point(15,10),u,StrokeCap.Round)
                            else drawCircle(eyes,1.4f*u,point(13,10))
                            drawCircle(eyes,u,point(10,13))
                            for (side in listOf(-1,1)) {
                                drawLine(fur,point(10+6*side,13),point(10+9*side,12),u)
                                drawLine(fur,point(10+6*side,14),point(10+9*side,16),u)
                            }
                        }
                    }
                }
            }
        }
    }
}
