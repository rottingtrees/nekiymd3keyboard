package dev.neki

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.content.ContextWrapper
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.inspector.WindowInspector
import android.view.accessibility.AccessibilityEvent
import java.util.concurrent.ConcurrentHashMap
import android.graphics.PointF
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class FastTypingTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val ui = runner.uiAutomation

    private fun nodes(root: AccessibilityNodeInfo): Sequence<AccessibilityNodeInfo> = sequence {
        yield(root)
        for (index in 0 until root.childCount) {
            root.getChild(index)?.let { yieldAll(nodes(it)) }
        }
    }

    private fun field() = ui.rootInActiveWindow?.let { root ->
        nodes(root).firstOrNull { it.className == "android.widget.EditText" }
    }

    private fun keyboard() = ui.windows.firstOrNull {
        it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD
    }?.root

    private fun center(node: AccessibilityNodeInfo): PointF {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        return PointF(rect.exactCenterX(),rect.exactCenterY())
    }

    private fun <T : Any> waitFor(name: String, find: () -> T?): T {
        repeat(60) {
            find()?.let { return it }
            SystemClock.sleep(100)
        }
        throw AssertionError("Timed out waiting for $name")
    }

    private fun inject(down: Long, action: Int, vararg points: PointF) {
        val props = Array(points.size) { index ->
            MotionEvent.PointerProperties().apply {
                id = index
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coords = Array(points.size) { index ->
            MotionEvent.PointerCoords().apply {
                x = points[index].x
                y = points[index].y
                pressure = 1f
                size = .1f
            }
        }
        val event = MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,points.size,
            props,coords,0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0)
        try {
            assertTrue("Touch rejected",ui.injectInputEvent(event,false))
        } finally { event.recycle() }
    }

    private fun tap(point: PointF) {
        val start = SystemClock.uptimeMillis()
        inject(start,MotionEvent.ACTION_DOWN,point)
        SystemClock.sleep(35)
        inject(start,MotionEvent.ACTION_UP,point)
    }

    private fun imeWindow(view: View): Window? {
        var context = view.context
        while (context is ContextWrapper) {
            if (context is InputMethodService) return context.window?.window
            context = context.baseContext
        }
        if (view is ViewGroup) for (index in 0 until view.childCount) {
            imeWindow(view.getChildAt(index))?.let { return it }
        }
        return null
    }

    private val commits = ArrayList<Long>()
    private val changes = ConcurrentHashMap<Int,Long>()

    private fun pair(a: PointF,b: PointF) {
        val start = SystemClock.uptimeMillis()
        val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        inject(start,MotionEvent.ACTION_DOWN,a)
        SystemClock.sleep(40)
        commits.add(SystemClock.uptimeMillis())
        inject(start,MotionEvent.ACTION_POINTER_DOWN or second,a,b)
        SystemClock.sleep(18)
        // Lift the second finger first. Release-order input would reverse each pair.
        commits.add(SystemClock.uptimeMillis())
        inject(start,MotionEvent.ACTION_POINTER_UP or second,a,b)
        SystemClock.sleep(12)
        inject(start,MotionEvent.ACTION_UP,a)
        SystemClock.sleep(25)
    }

    @Test fun rapidTwoThumbInput() {
        val info = ui.serviceInfo
        info.flags = info.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        ui.serviceInfo = info
        val context = runner.targetContext
        runner.startActivitySync(Intent(context,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        tap(center(waitFor("test editor") { field() }))
        waitFor("Neki IME") { keyboard() }
        SystemClock.sleep(700)
        val sample = "фывапролдж".repeat(8)
        fun keyPositions() = sample.toSet().associateWith { letter ->
            center(waitFor("key $letter") {
                keyboard()?.let { root -> nodes(root).firstOrNull {
                    it.text?.toString()?.lowercase() == letter.toString()
                } }
            })
        }
        val keys = keyPositions()
        assertTrue("Row is misaligned: $keys", keys.values.maxOf { it.y } - keys.values.minOf { it.y } <= 3f)
        val metricsThread = HandlerThread("frame-metrics").apply { start() }
        val frames = mutableListOf<Long>()
        var late = 0
        var lostReports = 0
        val listener = Window.OnFrameMetricsAvailableListener { _, frame, dropped ->
            val duration = frame.getMetric(FrameMetrics.TOTAL_DURATION)
            val deadline = frame.getMetric(FrameMetrics.DEADLINE)
            frames.add(duration / 1_000_000)
            if (duration > deadline && deadline > 0) late++
            lostReports += dropped
        }
        var window: Window? = null
        runner.runOnMainSync {
            window = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { imeWindow(it) }
            window?.addOnFrameMetricsAvailableListener(listener, Handler(metricsThread.looper))
        }
        ui.setOnAccessibilityEventListener { event ->
            if (event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED &&
                event.className == "android.widget.EditText") {
                event.text.firstOrNull()?.let { changes.putIfAbsent(it.length,event.eventTime) }
            }
        }
        try {
            sample.chunked(2).forEach { pair(keys.getValue(it[0]),keys.getValue(it[1])) }
        } finally {
            SystemClock.sleep(200)
            ui.setOnAccessibilityEventListener(null)
            runner.runOnMainSync { window?.removeOnFrameMetricsAvailableListener(listener) }
            metricsThread.quitSafely()
            metricsThread.join()
        }
        val elapsed = commits.last() - commits.first()
        val expected = sample.replaceFirstChar { it.uppercase() }
        var actual = ""
        for (attempt in 1..30) {
            SystemClock.sleep(100)
            actual = field()?.text?.toString().orEmpty()
            if (actual.length >= expected.length) break
        }
        val finalKeys = keyPositions()
        val points = "positions before $keys, after $finalKeys"
        assertEquals(points,expected,actual)
        for ((key, startPoint) in keys) {
            val endPoint = finalKeys.getValue(key)
            assertEquals(points,startPoint.y,endPoint.y,3f)
        }
        val latency = commits.mapIndexedNotNull { index,time -> changes[index+1]?.minus(time) }
            .filter { it >= 0 }.sorted()
        fun stats(data: List<Long>): String {
            if (data.isEmpty()) return "no samples"
            val ordered = data.sorted()
            return "n=${ordered.size},p50=${ordered[(ordered.size-1)/2]}ms,p95=${ordered[(ordered.size-1)*95/100]}ms"
        }
        runner.sendStatus(0, Bundle().apply {
            putString("stream", "Neki: verified ${actual.length} characters in ${elapsed}ms; " +
                "trigger to editor change ${stats(latency)}; IME frames ${stats(frames)}, " +
                "missed deadlines=$late, lost reports=$lostReports\n")
        })
    }
}
