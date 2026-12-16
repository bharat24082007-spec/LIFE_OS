package app.lifeos

import android.content.Intent
import android.graphics.Rect
import android.view.InputDevice
import android.view.MotionEvent
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LifeOsWorkflowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val automation get() = instrumentation.uiAutomation

    @Before fun launch() {
        val context = instrumentation.targetContext
        context.startActivity(Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        })
        val start = find("LifeOS home or onboarding") {
            it.text?.toString() in setOf("LifeOS", "Get started")
        }
        if (start.text?.toString() == "Get started") click(start)
        text("LifeOS")
    }

    @Test fun incomingTextShareAppearsInTodayAndSuggestsTask() {
        val title = "Robotics workflow ${System.nanoTime()}"
        val context = instrumentation.targetContext
        context.startActivity(Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_SEND
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "$title\nRegister for the robotics exhibition by 2027-02-20")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        })
        text(title)
        text("Register for the robotics exhibition by 2027-02-20")
    }

    @Test fun noteCaptureSearchAndUndo() {
        val title = "Astronomy list ${System.nanoTime()}"
        click(tag("capture"))
        click(text("Write a note"))
        type(tag("Title"), title)
        click(text("Save note"))
        click(find("global search") { node ->
            node.viewIdResourceName == "global-search" || node.contentDescription?.toString() == "Global search"
        })
        type(tag("Search saved information"), title)
        val matchingCapture = { node: AccessibilityNodeInfo ->
            node.viewIdResourceName?.startsWith("capture-item-") == true &&
                walk(node).any { it.text?.toString() == title }
        }
        click(find("capture search result", matchingCapture))
        text(title)
        click(tag("trash-capture"))
        click(text("Undo"))
        find("restored capture", matchingCapture)
    }

    @Test fun taskAppearsTodayAndCanBeCompleted() {
        val title = "Water the basil ${System.nanoTime()}"
        click(tag("actions"))
        click(tag("new-task"))
        type(tag("Task title"), title)
        click(text("Today"))
        click(text("Save task"))
        text(title)
        click(tag("today"))
        click(find("complete task") { it.contentDescription?.toString() == "Complete $title" })
        click(tag("actions"))
        click(text("Completed"))
        text(title)
    }

    private fun click(node: AccessibilityNodeInfo) {
        var candidate: AccessibilityNodeInfo? = node
        while (candidate != null) {
            if (candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            candidate = candidate.parent
        }
        val bounds = Rect().also(node::getBoundsInScreen)
        val timestamp = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            val touch = MotionEvent.obtain(timestamp, SystemClock.uptimeMillis(), action,
                bounds.exactCenterX(), bounds.exactCenterY(), 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
            try { check(automation.injectInputEvent(touch, true)) } finally { touch.recycle() }
        }
        SystemClock.sleep(350)
    }

    private fun type(node: AccessibilityNodeInfo, value: String) {
        val arguments = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        check(node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments))
    }

    private fun tag(id: String) = find(id) { it.viewIdResourceName == id }
    private fun text(label: String) = find(label) { it.text?.toString() == label && !it.isEditable }

    private fun find(label: String, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        val stop = SystemClock.elapsedRealtime() + 10_000
        while (SystemClock.elapsedRealtime() < stop) {
            automation.rootInActiveWindow?.let { root ->
                walk(root).firstOrNull { predicate(it) && (it.isVisibleToUser || it.viewIdResourceName == "global-search") }?.let { return it }
            }
            SystemClock.sleep(100)
        }
        val visible = automation.rootInActiveWindow?.let { root ->
            walk(root).mapNotNull { it.text?.toString()?.takeIf(String::isNotBlank) }.take(15).toList()
        }
        error("Couldn't find $label. Visible text: $visible")
    }

    private fun walk(node: AccessibilityNodeInfo): Sequence<AccessibilityNodeInfo> = sequence {
        yield(node)
        for (index in 0 until node.childCount) {
            node.getChild(index)?.let { yieldAll(walk(it)) }
        }
    }
}
