package dev.neki

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import android.media.AudioManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.Preferences
import kotlin.math.roundToInt

private data class Bubble(
    val owner: Any, val left: Int, val top: Int, val text: String, val selected: Int
)

private class KeySurface(val feedback: KeyFeedback, p: Preferences, val burst: Burst?) {
    val order = PressOrder()
    val switchLanguage = p[spaceSwitch] != false
    val moveCursor = p[spaceCursor] != false
    val eraseWords = p[wordErase] != false
    val switchDistance = (p[languageDistance] ?: 38).dp
    val upDistance = (p[upwardDistance] ?: 26).dp
    val eraseDistance = (p[eraseStep] ?: 36).dp
    val step = (p[cursorStep] ?: 13).dp
    val threshold = (p[glideThreshold] ?: 70) / 100f
    val trail = Path()
    var revision by mutableIntStateOf(0)
    var tracing: Any? = null
    val showTrail = p[traceVisible] != false
    val directEnabled = p.profile() != Profile.SAVER
    val preview = p.enabled(11)
    val holdMillis = (p[holdTime] ?: 370).toLong()
    val repeatSpeed = p[deleteSpeed] ?: 100
    var coordinates: LayoutCoordinates? = null
    var bubble by mutableStateOf<Bubble?>(null)
    fun hide(owner: Any) {
        if (bubble?.owner === owner) bubble = null
    }
}

// Palette edits should not query vibrator capabilities on every slider tick.
private class KeyFeedback(private val view: View, vibration: Boolean, sound: Boolean, strengthLevel: Int) {
    private val vibrator = if (vibration) view.context.getSystemService(Vibrator::class.java) else null
    private val audio = if (sound) view.context.getSystemService(AudioManager::class.java) else null
    private val effect = vibrator?.takeIf { it.hasVibrator() }?.let {
        val level = strengthLevel.coerceIn(1,100)
        val amplitude = if (it.hasAmplitudeControl()) 1 + level * 209 / 100 else VibrationEffect.DEFAULT_AMPLITUDE
        VibrationEffect.createOneShot(4L + level / 12, amplitude)
    }

    // A slow system service must not stall the next pointer event or queue old clicks.
    private val pulses = Channel<Pair<Long, Boolean>>(Channel.CONFLATED)
    fun play() {
        val enabled = vibrator != null && view.isHapticFeedbackEnabled
        if (enabled && effect == null) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        val vibrate = enabled && effect != null
        if (vibrate || audio != null) pulses.trySend(SystemClock.uptimeMillis() to vibrate)
    }

    suspend fun consume() = withContext(Dispatchers.Default) {
        for ((time,vibrate) in pulses) {
            if (SystemClock.uptimeMillis() - time > 60L) continue
            if (vibrate && effect != null) vibrator?.vibrate(effect)
            audio?.playSoundEffect(AudioManager.FX_KEY_CLICK)
        }
    }
}

private class Anchor { var coordinates: LayoutCoordinates? = null }
private val LocalKeys = staticCompositionLocalOf<KeySurface> { error("Key outside KeyHost") }

// A single in-tree overlay. Showing a key never creates a WindowManager popup.
@Composable
fun KeyHost(p: Preferences, session: Int = 0, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val view = LocalView.current
    val vibration = p.enabled(3)
    val sound = p.enabled(4)
    val level = p[strength] ?: 35
    val feedback = remember(view,vibration,sound,level) { KeyFeedback(view,vibration,sound,level) }
    LaunchedEffect(feedback) { feedback.consume() }
    val burst = if (p[animations] != false && (p.hasParticles || p.hasReaction)) {
        val settings = remember(p) { p.particleSettings() }
        remember(settings,session) {
            if (android.animation.ValueAnimator.areAnimatorsEnabled()) Burst(p) else null
        }
    } else null
    val host = remember(feedback,p,session,burst) { KeySurface(feedback,p,burst) }
    val weight = p[letterWeight] ?: 500
    val family = p[mainFace] ?: "system"
    val face = rememberFace(family,weight)
    val small = p[smallFace]?.let { rememberFace(it,weight) } ?: face
    val scheme = LocalTargetScheme.current ?: MaterialTheme.colorScheme
    val target = remember(p,scheme) { keyboardColors(p,scheme) }
    val style = remember(p,target,face,small) { KeyStyle(p,target,face,small) }
    val transition = keyTransition(p,style)
    CompositionLocalProvider(LocalKeys provides host,LocalKeyStyle provides style,
        LocalKeyTransition provides transition,LocalKeyColors provides target.motionColors()) {
        Box(modifier.fillMaxWidth().onPlaced { host.coordinates = it }) {
            content()
            if (p[glideEnabled] == true && host.showTrail) {
                val ink = p[traceColor]?.let { Color(it) } ?: scheme.primary
                val thickness = (p[traceWidth] ?: 5).dp
                val kind = p[traceStyle] ?: 0
                val opacity = (p[traceOpacity] ?: 82)/100f
                val stroke = with(androidx.compose.ui.platform.LocalDensity.current) {
                    remember(thickness,density,kind) {
                        val w = thickness.toPx()
                        Stroke(w,cap = StrokeCap.Round,join = StrokeJoin.Round,pathEffect = if (kind == 1)
                            androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(.1f*w,1.8f*w)) else null)
                    }
                }
                val halo = remember(stroke,kind) {
                    if (kind == 2) Stroke(stroke.width*2.4f,cap = StrokeCap.Round,join = StrokeJoin.Round) else null
                }
                Canvas(Modifier.matchParentSize().graphicsLayer()) {
                    if (host.revision != 0 && host.tracing != null) {
                        if (halo != null) drawPath(host.trail,ink,alpha = .28f*opacity,style = halo)
                        drawPath(host.trail,ink,alpha = opacity,style = stroke)
                    }
                }
            }
            host.burst?.Layer(Modifier.matchParentSize())
            KeyPreview(host)
        }
    }
}

// The preview stays mounted. A fast sequence of presses invalidates this
// drawing layer only, without inserting, measuring or disposing any keys.
@Composable
private fun BoxScope.KeyPreview(host: KeySurface) {
    val keys = LocalKeyStyle.current
    val plateColor = keys.colors.key.copy(alpha = 1f)
    val plateInk = plateColor.ink()
    val style = TextStyle(fontFamily = keys.face, fontSize = 23.sp,textGeometricTransform = keys.transform)
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val accent = keys.colors.enter
    val onAccent = accent.ink()
    // Bound damage to the popup instead of a transparent keyboard-sized
    // layer. The longest alternate strip has five cells including the digit.
    Canvas(Modifier.align(AbsoluteAlignment.TopLeft).size(190.dp,44.dp).graphicsLayer {
        val bubble = host.bubble
        translationX = bubble?.left?.toFloat() ?: 0f
        translationY = bubble?.top?.toFloat() ?: 0f
    }) {
        val bubble = host.bubble ?: return@Canvas
        val start = Offset.Zero
        val cell = Size(38.dp.roundToPx().toFloat(),44.dp.toPx())
        val single = bubble.text.length == 1
        val corner = CornerRadius((if (single) 15 else 21).dp.toPx())
        val plate = Size(cell.width * bubble.text.length,cell.height)
        drawRoundRect(Color.Black.copy(alpha = .18f),Offset(0f,2.dp.toPx()),plate,corner)
        drawRoundRect(if (bubble.selected < 0) accent else plateColor,start,plate,corner)
        if (single) {
            val y = cell.height - 3.dp.toPx()
            drawLine(onAccent.copy(alpha = .65f),Offset(cell.width*.38f,y),Offset(cell.width*.62f,y),
                strokeWidth = 2.dp.toPx(),cap = StrokeCap.Round)
        }
        bubble.text.forEachIndexed { i, ch ->
            val pos = Offset(start.x + i * cell.width,start.y)
            val selected = i == bubble.selected
            if (selected) drawRoundRect(accent,pos,cell,corner)
            val glyph = measurer.measure(ch.toString(),style = style,softWrap = false,maxLines = 1, constraints = Constraints(maxWidth = cell.width.toInt()))
            drawText(glyph,color = if (selected || bubble.selected < 0) onAccent else plateInk,
                topLeft = pos + Offset((cell.width - glyph.size.width) * .5f,(cell.height - glyph.size.height) * .5f))
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun RowScope.Key(label: String, size: Dp, width: Float = 1f,
    special: Boolean = false, alternatives: String = "", gesture: String = "",
    layout: LetterLayout? = null, swipe: ((List<Knot>) -> Unit)? = null,
    previewSwipe: (() -> GlidePreview?)? = null,
    splitGap: Dp = 0.dp, up: UpGesture? = null,
    edge: TouchEdge? = null, adjacentTap: ((String) -> Unit)? = null,
    move: (Int) -> Unit = { error("Unexpected gesture") }, tap: (String) -> Unit) {
    val host = LocalKeys.current
    val anchor = remember { Anchor() }
    val currentLabel by rememberUpdatedState(label)
    val currentOptions by rememberUpdatedState(alternatives)
    val glide by rememberUpdatedState(swipe)
    val beginPreview by rememberUpdatedState(previewSwipe)
    val action by rememberUpdatedState(tap)
    val adjacent = if (special && edge != null) rememberUpdatedState(requireNotNull(adjacentTap)) else null
    val drag by rememberUpdatedState(move)
    val upward by rememberUpdatedState(up)
    val scope = rememberCoroutineScope()
    val style = LocalKeyStyle.current
    val touch = remember(style) { KeyPress(scope,style) }
    if (LocalDeparting.current) {
        Box(Modifier.weight(width).height(size)) { KeyFace(label,alternatives,size,special,gesture,touch) }
        return
    }
    Box(Modifier.weight(width).height(size)
        .onPlaced {
            anchor.coordinates = it
            if (style.wave != null) touch.center = it.localToRoot(Offset(it.size.width/2f,it.size.height/2f))
        }
        .semantics {
            onClick { host.order.settle(); action(label); true }
            if (alternatives.isNotEmpty()) customActions = alternatives.map { symbol ->
                CustomAccessibilityAction("Ввести $symbol") {
                    host.order.settle()
                    action(symbol.toString())
                    true
                }
            }
        }
        .pointerInput(label.lowercase(), alternatives.lowercase(), host, gesture, touch, layout, swipe != null, splitGap, up?.action, edge) {
            val immediate = swipe == null && host.order.immediate(host.directEnabled,label,alternatives,special)
            val cursorPitch = host.step.toPx()
            val switchDistance = host.switchDistance.toPx()
            val upDistance = host.upDistance.toPx()
            val eraseDistance = host.eraseDistance.toPx()
            val cell = 38.dp.roundToPx()
            val rise = 44.dp.toPx()
            // A second thumb may tap again before the first one lifts. Waiting
            // for all pointers to go up would discard that third press.
            awaitPointerEventScope {
                while (true) {
                    var first = awaitPointerEvent().changes.firstOrNull { it.changedToDown() } ?: continue
                    var received = if (LatencyProbe.active != null) SystemClock.uptimeMillis() else 0L
                    first.consume()
                    val ordered = !special || gesture == "space" || gesture == "delete" || gesture == "shift"
                    val w = this.size.width.toFloat()
                    val h = this.size.height.toFloat()
                    fun onDown() = immediate && edge?.near(first.position.x/w,first.position.y/h) != true
                    var direct = onDown()
                    val owner = touch
                    // Settle older taps and dispatch before coordinate transforms or haptics.
                    host.order.settle(first.uptimeMillis)
                    fun dispatch(value: String, neighbor: Boolean = false) {
                        LatencyProbe.active?.let { probe ->
                            if ((!special || neighbor) && value.singleOrNull()?.isLetter() == true)
                                probe.sent(first.uptimeMillis,SystemClock.uptimeMillis(),received)
                        }
                        if (neighbor && adjacent != null) adjacent.value(value) else action(value)
                    }
                    if (direct) dispatch(currentLabel)
                    val position = if (host.burst != null || (gesture == "delete" && host.eraseWords) ||
                        (!special && (host.preview || alternatives.isNotEmpty() || swipe != null))) {
                        val parent = host.coordinates
                        val key = anchor.coordinates
                        if (parent?.isAttached == true && key?.isAttached == true) parent.localPositionOf(key,Offset.Zero) else Offset.Zero
                    } else Offset.Zero
                    val center = position.x + this.size.width / 2f
                    val top = (position.y - rise).roundToInt().coerceAtLeast(0)
                    fun bubbleLeft(length: Int): Int {
                        val limit = (host.coordinates?.size?.width ?: 0) - length * cell
                        return (center - length * cell / 2f).roundToInt().coerceIn(0,limit.coerceAtLeast(0))
                    }
                    var erasing = false
                    var repeats = 0
                    fun press(): PressOrder.Press? {
                        touch.set(true)
                        val key = currentLabel
                        if (!special && gesture != "pin" && host.preview) host.bubble = Bubble(owner,bubbleLeft(1),top,key,-1)
                        host.feedback.play()
                        host.burst?.emit(position + first.position)
                        return if (ordered && !direct) host.order.begin {
                            touch.set(false)
                            host.hide(owner)
                            if (repeats == 0 && !erasing) dispatch(key)
                        } else null
                    }
                    var ticket = press()
                    val origin = if (swipe != null) layout?.center(currentLabel.first()) else null
                    val pitch = if (origin == null) 1f else requireNotNull(layout).pitch(currentLabel.first())
                    var splitTrace: SplitTrace? = null
                    var vertical = false
                    var startX = 0f
                    fun startsSwipe(point: Offset) = crossesGlideThreshold(
                        first.position.x,first.position.y,point.x,point.y,w,h,host.threshold)
                    val minSample = w*.08f
                    var path: MutableList<Knot>? = null
                    var prediction: GlidePreview? = null
                    var previous = first.position
                    var choices = ""
                    var choice = -1
                    val hold = host.holdMillis
                    var deadline = SystemClock.uptimeMillis() + hold
                    var steps = 0
                    var moved = false
                    try {
                        while (ticket?.open != false) {
                            val timed = choices.isEmpty() && !moved && (alternatives.isNotEmpty() || gesture == "delete")
                            val event = if (timed) {
                                val leftMs = deadline - SystemClock.uptimeMillis()
                                withTimeoutOrNull(leftMs.coerceAtLeast(1L)) { awaitPointerEvent() }
                            } else awaitPointerEvent()
                            if (event == null) {
                                if (ticket?.open == false) break
                                if (gesture == "delete") {
                                    action(currentLabel)
                                    deadline = SystemClock.uptimeMillis() + repeatDelay(repeats++,host.repeatSpeed)
                                } else {
                                    ticket?.popupAt = first.uptimeMillis + hold
                                    choices = currentOptions
                                    val start = bubbleLeft(choices.length)
                                    choice = ((center - start) / cell).toInt().coerceIn(choices.indices)
                                    host.bubble = Bubble(owner,start,top,choices,choice)
                                }
                                continue
                            }
                            if (choices.isNotEmpty()) {
                                val elapsed = event.changes.first().uptimeMillis - first.uptimeMillis
                                if (elapsed < hold) {
                                    // The physical tap ended (or moved) before the popup deadline.
                                    choices = ""
                                    choice = -1
                                    ticket?.popupAt = 0L
                                    host.hide(owner)
                                    deadline = SystemClock.uptimeMillis() + (hold - elapsed)
                                }
                            }
                            // A second thumb can hit the same letter before the first lifts.
                            val second = event.changes.firstOrNull { it.id != first.id && it.changedToDown() }
                            if (second != null && ordered && !moved && choices.isEmpty()) {
                                val nextReceived = if (LatencyProbe.active != null) SystemClock.uptimeMillis() else 0L
                                second.consume()
                                host.order.settle(second.uptimeMillis)
                                repeats = 0
                                first = second
                                received = nextReceived
                                direct = onDown()
                                previous = second.position
                                steps = 0
                                if (direct) dispatch(currentLabel)
                                ticket = press()
                                deadline = SystemClock.uptimeMillis() + hold
                                continue
                            }
                            if (ticket?.open == false) break
                            val change = event.changes.firstOrNull { it.id == first.id } ?: break
                            if (change.isConsumed) break
                            val dx = change.position.x - first.position.x
                            if (!moved && repeats == 0 && upward != null &&
                                isUpGesture(dx,change.position.y-first.position.y,upDistance)) {
                                ticket?.detach()
                                host.hide(owner)
                                vertical = true
                                moved = true
                                startX = change.position.x
                            }
                            if (vertical) {
                                val gestureUp = upward ?: break
                                val distance = gestureUp.steps(change.position.x-startX,cursorPitch,steps)
                                if (distance != steps) {
                                    gestureUp.dispatch(distance-steps)
                                    steps = distance
                                }
                                if (!change.pressed) gestureUp.dispatch(0)
                            // Coalesced events may already be back near the starting key.
                            } else if (origin != null && choices.isEmpty() && (moved ||
                                startsSwipe(change.position) ||
                                change.historical.any { startsSwipe(it.position) })) {
                                if (!moved) {
                                    ticket?.detach()
                                    host.hide(owner)
                                    touch.set(false)
                                    moved = true
                                    if (splitGap > 0.dp) splitTrace = SplitTrace(requireNotNull(layout),origin,pitch,w,splitGap.toPx())
                                    path = ArrayList<Knot>(64).apply { add(origin) }
                                    prediction = beginPreview?.invoke()
                                    previous = first.position
                                    if (host.showTrail) {
                                        host.tracing = owner
                                        host.trail.reset()
                                        host.trail.moveTo(position.x + previous.x,position.y + previous.y)
                                    }
                                }
                                val samples = requireNotNull(path)
                                val lastSample = samples.last()
                                fun appendPoint(at: Offset, finalPoint: Boolean) {
                                    if (!finalPoint && (at - previous).getDistanceSquared() <= minSample*minSample) return
                                    val y = origin.y + at.y/h-.5f
                                    val point = Knot(splitTrace?.x(at.x,y) ?: (origin.x + (at.x/w-.5f)*pitch),y)
                                    Glide.append(samples,point,release = finalPoint)
                                    if (host.tracing === owner) {
                                        val mid = (previous + at) * .5f + position
                                        host.trail.quadraticTo(position.x + previous.x,position.y + previous.y,mid.x,mid.y)
                                    }
                                    previous = at
                                }
                                // Android can deliver several turns in one motion event.
                                for (past in change.historical) appendPoint(past.position,false)
                                appendPoint(change.position,!change.pressed)
                                // Sub-threshold motion changes neither the trail nor the preview.
                                // Compare identity, since compaction can also change the sample count.
                                if (change.pressed) {
                                    if (samples.last() !== lastSample) {
                                        if (host.tracing === owner) host.revision++
                                        prediction?.update(samples)
                                    }
                                } else {
                                    prediction?.close()
                                    glide?.invoke(samples)
                                }
                            } else if (choices.isNotEmpty()) {
                                val start = bubbleLeft(choices.length)
                                choice = ((center + dx - start) / cell).toInt().coerceIn(choices.indices)
                                host.bubble = Bubble(owner,start,top,choices,choice)
                            } else if (gesture == "space" && steps != SWITCH_LANGUAGE) {
                                fun track(x: Float, time: Long, released: Boolean) {
                                    if (steps == SWITCH_LANGUAGE) return
                                    val target = spaceTarget(x-first.position.x,time-first.uptimeMillis,
                                        released,moved,host.switchLanguage,host.moveCursor,switchDistance,cursorPitch,steps)
                                    if (target == steps) return
                                    ticket?.detach()
                                    moved = true
                                    drag(if (target == SWITCH_LANGUAGE) 0 else target-steps)
                                    steps = target
                                }
                                for (past in change.historical) track(past.position.x,past.uptimeMillis,false)
                                track(change.position.x,change.uptimeMillis,!change.pressed)
                            } else if (gesture == "delete" && host.eraseWords && repeats == 0) {
                                // Keep the press ordered so another key cancels the preview.
                                // Even a complete out-and-back in one event must suppress the tap.
                                val oldSteps = steps
                                fun trackErase(x: Float) {
                                    steps = eraseSteps(first.position.x-x,eraseDistance,steps)
                                    if (steps > 0) {
                                        erasing = true
                                        moved = true
                                    }
                                }
                                for (past in change.historical) trackErase(past.position.x)
                                trackErase(change.position.x)
                                if (!change.pressed) {
                                    if (steps > 0) drag(-steps)
                                } else if (steps != oldSteps) {
                                    val count = steps.toString()
                                    host.bubble = Bubble(owner,bubbleLeft(count.length),top,count,-1)
                                }
                            }
                            change.consume()
                            if (!change.pressed) {
                                if (!direct && !moved && repeats == 0) {
                                    val neighbor = if (choice < 0 && change.uptimeMillis-first.uptimeMillis < minOf(hold,240L))
                                        edge?.letter(first.position.x/w,first.position.y/h,change.position.x/w,change.position.y/h)
                                    else null
                                    val selected = neighbor?.toString() ?: if (choice >= 0) choices[choice].toString() else currentLabel
                                    val pending = ticket
                                    if (pending == null) dispatch(selected,neighbor != null)
                                    else pending.finish { dispatch(selected,neighbor != null) }
                                }
                                break
                            }
                        }
                    } finally {
                        prediction?.close()
                        if (host.tracing === owner) {
                            host.tracing = null
                            host.trail.reset()
                            host.revision++
                        }
                        ticket?.finish()
                        touch.set(false)
                        host.hide(owner)
                    }
                }
            }
        }, contentAlignment = Alignment.Center) {
        KeyFace(label,alternatives,size,special,gesture,touch)
    }
}
