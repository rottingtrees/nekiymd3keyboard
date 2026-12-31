package dev.neki

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.roundToInt
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

// A disabled clickable still exposes its child text and old screen bounds
// to accessibility. Keep the painted snapshot but retire those nodes while
// the next query runs. Empty messages stay mounted and accessible throughout.
internal fun Modifier.currentResults(ready: Boolean) =
    if (ready) this else clearAndSetSemantics { }

// Respect the custom key palette when it provides enough contrast for UI text.
internal fun Color.readableOn(background: Color) =
    if (contrastRatio(luminance(),background.luminance()) >= 4.5f) this else background.ink()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PanelSurface(area: Dp,content: @Composable () -> Unit) {
    val c = LocalKeyColors.current
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        Surface(Modifier.fillMaxWidth().height(area),color = c.board,contentColor = c.board.ink(),
            shape = MaterialTheme.shapes.large,content = content)
    }
}

@Composable
internal fun PanelIcon(icon: Int,label: String,active: Boolean = false,click: () -> Unit) {
    val c = LocalKeyColors.current
    val source = remember { MutableInteractionSource() }
    val color = uiColor(if (active) c.action else c.key)
    FilledTonalIconButton(click,Modifier.size(36.dp).respond(source),interactionSource = source,
        colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = color,
            contentColor = (if (active) c.symbol else c.ink).readableOn(color))) {
        Glyph(icon,label)
    }
}

@Composable
internal fun PanelBar(height: Dp,title: String,back: () -> Unit,backLabel: String = "К буквам",
                      openSearch: (() -> Unit)? = null,searchLabel: String = "Поиск",
                      editing: Boolean = false,cursor: Boolean = false,clear: (() -> Unit)? = null,
                      actions: @Composable RowScope.() -> Unit = {}) {
    PanelSurface(height) {
        Row(Modifier.padding(horizontal = 5.dp),verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            PanelIcon(R.drawable.ic_back,backLabel,click = back)
            if (openSearch == null) {
                Text(title,Modifier.weight(1f).padding(start = 5.dp),maxLines = 1,
                    style = MaterialTheme.typography.titleSmall,overflow = TextOverflow.Ellipsis)
            } else {
                val c = LocalKeyColors.current
                val source = remember { MutableInteractionSource() }
                Surface(onClick = openSearch,interactionSource = source,modifier = Modifier.weight(1f).height(36.dp).respond(source),
                    shape = MaterialTheme.shapes.large,color = c.key,contentColor = c.ink.readableOn(c.key)) {
                    Row(Modifier.padding(horizontal = 8.dp),verticalAlignment = Alignment.CenterVertically) {
                        Glyph(if (editing) R.drawable.ic_edit else R.drawable.ic_search,searchLabel)
                        if (cursor) {
                            val offset = rememberScrollState()
                            LaunchedEffect(title,offset.maxValue) { offset.scrollTo(offset.maxValue) }
                            Row(Modifier.weight(1f).padding(start = 5.dp).horizontalScroll(offset)) {
                                Text(title.replace('\n',' '),maxLines = 1,style = MaterialTheme.typography.bodyMedium)
                                Text("│",style = MaterialTheme.typography.bodyMedium)
                            }
                        } else Text(title,Modifier.weight(1f).padding(start = 5.dp),maxLines = 1,
                            style = MaterialTheme.typography.bodyMedium,overflow = TextOverflow.Ellipsis)
                        if (clear != null) IconButton(clear,Modifier.size(30.dp)) { Glyph(R.drawable.ic_close,"Очистить поиск") }
                    }
                }
            }
            actions()
        }
    }
}

@Composable
internal fun PanelChip(label: String,modifier: Modifier = Modifier,active: Boolean = false,
                       description: String? = null,click: () -> Unit) {
    val c = LocalKeyColors.current
    val icon = description != null && label.none { it.isLetterOrDigit() }
    val source = remember { MutableInteractionSource() }
    val color = uiColor(if (active) c.action else c.key)
    val tint = (if (active) c.symbol else c.ink).readableOn(color)
    Surface(onClick = click,modifier = modifier.heightIn(min = 34.dp).respond(source).semantics {
        if (description != null) contentDescription = description
        selected = active
    },color = color,contentColor = tint,interactionSource = source,
        border = if (active) BorderStroke(1.dp,tint.copy(alpha = .55f)) else null,
        shape = activeShape(active)) {
        Box(Modifier.padding(horizontal = if (icon) 2.dp else 7.dp),contentAlignment = Alignment.Center) {
            val style = MaterialTheme.typography.labelMedium
            Text(label,maxLines = 1,overflow = TextOverflow.Ellipsis,style = if (icon)
                style.copy(fontSize = 18.sp,lineHeight = 22.sp,fontFamily = androidx.compose.ui.text.font.FontFamily.Default)
                else style)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PanelTile(modifier: Modifier,click: () -> Unit,hold: (() -> Unit)? = null,
                       active: Boolean = false,vertical: Dp = 5.dp,enabled: Boolean = true,content: @Composable ColumnScope.() -> Unit) {
    val c = LocalKeyColors.current
    val source = remember { MutableInteractionSource() }
    val color = uiColor(if (active) c.action else c.key)
    Surface(modifier.respond(source),shape = MaterialTheme.shapes.medium,color = color,
        contentColor = (if (active) c.symbol else c.ink).readableOn(color)) {
        Column(Modifier.fillMaxSize().combinedClickable(enabled = enabled,interactionSource = source,indication = LocalIndication.current,
            onClick = click,onLongClick = hold)
            .padding(horizontal = 10.dp,vertical = vertical),verticalArrangement = Arrangement.Center,content = content)
    }
}

@Composable
internal fun PanelSection(title: String,modifier: Modifier = Modifier) {
    Text(title,modifier.padding(start = 5.dp),style = MaterialTheme.typography.labelMedium,
        color = LocalKeyColors.current.board.ink().copy(alpha=.82f),maxLines = 1)
}

// Lazy grids round each gap and row independently. Divide the remaining
// pixels after headers so the last visible row clears the fixed footer.
@Composable
internal fun panelRowHeight(viewport: Dp,preferred: Dp,min: Dp,gap: Dp = 4.dp,
                            headers: Int = 0,heading: Dp = 0.dp): Dp = with(LocalDensity.current) {
    val space = gap.roundToPx()
    val available = viewport.roundToPx() + space - headers*(heading.roundToPx()+space)
    val rows = (available.toFloat()/(preferred.roundToPx()+space)).roundToInt().coerceAtLeast(1)
    (available/rows-space).coerceAtLeast(min.roundToPx()).toDp()
}
