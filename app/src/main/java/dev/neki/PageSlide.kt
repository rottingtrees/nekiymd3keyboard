package dev.neki

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.clearAndSetSemantics

internal val LocalDeparting = compositionLocalOf { false }

// Only the drawing slides. Incoming hit targets stay in their final positions.
@Composable
internal fun PageSlide(page: Int,ms: Int,transition: Int,content: @Composable (Int) -> Unit) {
    if (ms == 0) {
        Column(Modifier.fillMaxWidth()) { content(page) }
        return
    }
    var previous by remember { mutableIntStateOf(page) }
    val from = remember(page) { previous }
    val offset = remember(page,ms) {
        Animatable(if (from == page) 0f else if (from < page) 1f else -1f)
    }
    var moving by remember(offset) { mutableStateOf(offset.value != 0f) }
    LaunchedEffect(offset) {
        previous = page
        if (moving) {
            offset.animateTo(0f,tween(ms))
            moving = false
        }
    }
    Box(Modifier.fillMaxWidth().clipToBounds()) {
        if (moving && transition != 2) key(from) {
            CompositionLocalProvider(LocalDeparting provides true) {
                Column(Modifier.matchParentSize().clearAndSetSemantics { }.drawWithContent {
                    val delta = offset.value + if (from < page) -1f else 1f
                    translate(if (transition == 1) 0f else size.width*delta,if (transition == 1) size.height*delta else 0f) {
                        this@drawWithContent.drawContent()
                    }
                }) { content(from) }
            }
        }
        key(page) {
            Column(Modifier.fillMaxWidth().then(if (!moving) Modifier else Modifier.drawWithContent {
                when (transition) {
                    1 -> translate(top = size.height*offset.value) { this@drawWithContent.drawContent() }
                    2 -> scale(1f-.2f*kotlin.math.abs(offset.value)) { this@drawWithContent.drawContent() }
                    else -> translate(left = size.width * offset.value) { this@drawWithContent.drawContent() }
                }
            })) { content(page) }
        }
    }
}
