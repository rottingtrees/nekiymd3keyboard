package dev.neki

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt

// Compose supplies the system duration scale. The user's setting can additionally
// disable motion. Only spatial changes may overshoot, never colour or opacity.
internal val LocalUiMotion = staticCompositionLocalOf { 0 }

@Composable
internal fun uiColor(target: Color): Color {
    val ms = LocalUiMotion.current
    return if (ms == 0) target else animateColorAsState(target,tween(ms),label = "selection").value
}

@Composable
internal fun lineSpace(style: TextStyle) = with(LocalDensity.current) { style.lineHeight.toDp() }

internal fun connectedShape(index: Int,last: Int,outer: Dp = 22.dp): RoundedCornerShape {
    val start = if (index == 0) outer else 5.dp
    val end = if (index == last) outer else 5.dp
    return RoundedCornerShape(start,end,end,start)
}

// Keep every choice readable. Only the horizontal viewport follows selection,
// so a segmented group below the fold cannot move the settings page.
@Composable
internal fun Choices(labels: List<String>,selected: Int,icons: List<Int>? = null,iconsOnly: Boolean = false,choose: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    var bounds by remember(selected) { mutableStateOf<IntRange?>(null) }
    LaunchedEffect(bounds,scroll.viewportSize) {
        val range = bounds ?: return@LaunchedEffect
        if (scroll.viewportSize > 0) {
            val offset = (range.first + range.last - scroll.viewportSize) / 2
            scroll.scrollTo(offset.coerceIn(0,scroll.maxValue))
        }
    }
    Row(Modifier.horizontalScroll(scroll).selectableGroup().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        labels.forEachIndexed { i,label ->
            val picked = i == selected
            val full = icons == null || (picked && !iconsOnly)
            val ms = LocalUiMotion.current
            val interaction = remember { MutableInteractionSource() }
            val observe = if (!picked) Modifier else Modifier.onPlaced {
                val left = it.positionInParent().x.roundToInt()
                bounds = left until left + it.size.width
            }
            val inset = when {
                icons == null -> 13.dp
                !iconsOnly -> 9.dp
                else -> animateDpAsState(if (picked) 16.dp else 9.dp,spatial(ms,true),label = "tab width").value
            }
            Surface(checked = picked,onCheckedChange = { choose(i) },
                modifier = observe.respond(interaction).semantics {
                    role = Role.RadioButton
                    if (!full) contentDescription = label
                },
                shape = activeShape(picked,i,labels.lastIndex),
                color = uiColor(if (picked) c.primary else c.surfaceContainerHigh),
                contentColor = uiColor(if (picked) c.onPrimary else c.onSurface),
                interactionSource = interaction) {
                Row(Modifier.heightIn(min = 40.dp).padding(horizontal = inset,vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.Start) {
                    if (icons != null) Glyph(icons[i])
                    if (icons == null) Text(label,style = MaterialTheme.typography.labelLarge,maxLines = 1)
                    else if (!iconsOnly) {
                        AnimatedVisibility(picked,
                            enter = expandHorizontally(spatial(ms,true),expandFrom = Alignment.Start) + fadeIn(tween(ms)),
                            exit = shrinkHorizontally(spatial(ms,true),shrinkTowards = Alignment.Start) + fadeOut(tween(ms/2))) {
                            Text(label,Modifier.padding(start = 6.dp),style = MaterialTheme.typography.labelLarge,maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SettingRow(label: String,icon: Int,detail: String? = null,click: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Surface(onClick = click,modifier = Modifier.fillMaxWidth().respond(interaction),
        shape = RoundedCornerShape(7.dp),color = c.surfaceContainer,interactionSource = interaction) {
        Row(Modifier.padding(horizontal = 14.dp,vertical = 11.dp),verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Glyph(icon,color = c.primary)
            Column(Modifier.weight(1f)) {
                Text(label,style = MaterialTheme.typography.titleMedium)
                if (detail != null) Text(detail,style = MaterialTheme.typography.bodySmall,color = c.onSurfaceVariant)
            }
            Glyph(R.drawable.ic_chevron,color = c.onSurfaceVariant)
        }
    }
}

@Composable
internal fun NekiField(value: String,change: (String) -> Unit,hint: String,lines: Int = 1,
    leading: (@Composable () -> Unit)? = null) {
    val c = MaterialTheme.colorScheme
    OutlinedTextField(value,change,Modifier.fillMaxWidth(),singleLine = lines == 1,maxLines = lines,
        shape = MaterialTheme.shapes.large,placeholder = { Text(hint) },leadingIcon = leading,
        trailingIcon = if (value.isEmpty()) null else ({
            IconButton({ change("") }) { Glyph(R.drawable.ic_close,"Очистить") }
        }),colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = c.surface,
            unfocusedContainerColor = c.surface,unfocusedBorderColor = c.outlineVariant))
}

@Composable
internal fun NekiDialog(onDismissRequest: () -> Unit,title: @Composable () -> Unit,
    text: @Composable () -> Unit,confirmButton: @Composable () -> Unit,dismissButton: (@Composable () -> Unit)? = null) {
    // Keep window dismissal native. A visual exit must not postpone the action
    // or keep a hidden Compose dialog active over the next screen.
    AlertDialog(onDismissRequest = onDismissRequest,modifier = Modifier.arrive(Unit,12.dp,true),shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,title = {
            val parent = androidx.compose.ui.platform.LocalView.current.parent
            val window = (parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
            val enabled = LocalUiMotion.current > 0
            DisposableEffect(window,enabled) {
                window?.setWindowAnimations(if (enabled) android.R.style.Animation_Dialog else 0)
                onDispose { }
            }
            title()
        },
        text = text,confirmButton = confirmButton,dismissButton = dismissButton)
}

@Composable
internal fun EmptyState(message: String,modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(6.dp),
        contentAlignment = Alignment.Center) {
        Text(message,style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun LoadingState() {
    // Surface propagates its minimum height. Material sizes the round stroke
    // from the measured height, so never pass a whole IME viewport to the bar.
    Box(Modifier.fillMaxWidth(),contentAlignment = Alignment.Center) {
        if (LocalUiMotion.current == 0) Text("Загрузка…",style = MaterialTheme.typography.labelMedium)
        else LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp))
    }
}

@Composable
internal fun InitialLoad() {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(220); slow = true }
    if (slow) LoadingState()
}
