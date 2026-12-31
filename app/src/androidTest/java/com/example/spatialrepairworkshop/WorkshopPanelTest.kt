package com.example.spatialrepairworkshop

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Exercise the same visible order panel as a seated player, including deliberately wrong repairs. */
@RunWith(AndroidJUnit4::class)
class WorkshopPanelTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val automation get() = instrumentation.uiAutomation
    private val context get() = instrumentation.targetContext

    private fun nodes(): List<AccessibilityNodeInfo> {
        automation.clearCache()
        val displays = automation.windowsOnAllDisplays
        val result = mutableListOf<AccessibilityNodeInfo>()
        fun visit(node: AccessibilityNodeInfo) {
            result.add(node)
            for (i in 0 until node.childCount) node.getChild(i)?.let(::visit)
        }
        for (i in 0 until displays.size()) {
            for (window in displays.valueAt(i)) {
                val root = window.root ?: continue
                if (root.packageName == context.packageName) visit(root)
            }
        }
        return result
    }

    private fun button(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var ancestor: AccessibilityNodeInfo? = node
        while (ancestor != null && !ancestor.isClickable) ancestor = ancestor.parent
        return ancestor?.takeIf { it.isEnabled }
    }

    private fun waitFor(clickable: Boolean = false, matches: (String) -> Boolean): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + 45_000
        var last = emptyList<String>()
        do {
            val current = nodes()
            last = current.mapNotNull { it.text?.toString() }
            for (node in current) {
                val label = node.text?.toString() ?: continue
                if (matches(label)) {
                    val result = if (clickable) button(node) else node
                    if (result != null) return result
                }
            }
            SystemClock.sleep(140)
        } while (SystemClock.uptimeMillis() < deadline)
        error("控件等待超时。面板文字：$last")
    }

    private fun click(label: String) {
        val target = waitFor(true) { it == label }
        assertTrue("点击 $label", target.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        Log.i("WorkshopAcceptance", "点击 $label")
    }

    private fun sees(fragment: String) {
        waitFor { it.contains(fragment) }
    }

    private fun launch() {
        val service = automation.serviceInfo
        service.flags = service.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = service
        val intent = requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        sees("维修工坊")
    }

    private data class Case(
        val title: String, val probes: List<Pair<String, String>>, val correct: String,
        val wrong: String, val wrongClue: String, val dial: Int, val verify: String, val outcome: String,
    )

    @Test
    fun fiveOrdersFromVisibleControls() {
        launch()
        val cases = listOf(
            Case("红线那一台", listOf("压住后盖" to "电源灯始终亮着", "转动调谐钮" to "指针没动"),
                "调频旋钮", "电池簧片", "电源灯没有变化", 50, "测试信号", "一字不落"),
            Case("松手就静音", listOf("转动调谐钮" to "电源灯一直没亮", "压住后盖" to "手一松"),
                "电池簧片", "调频旋钮", "指针能顺着旋钮", 40, "松手试机", "把鱼筐端上了秤"),
            Case("吃力才打滑", listOf("空摇手柄" to "没有卡顿", "挂载拉线" to "向后滑"),
                "泄力垫片", "手柄轴套", "只有加上负载", 60, "挂载拉线", "负载下线杯稳稳收线"),
            Case("暖灯重亮", emptyList(), "灯座接点", "调频旋钮", "不匹配", 70, "测试灯光", "恢复温暖灯光"),
            Case("滴答归时", emptyList(), "时钟校时齿轮", "调频旋钮", "不匹配", 30, "测试走时", "重新准确走时"),
        )
        for (case in cases) {
            // The active theme may be drawn as a non-clickable title.
            val available = nodes().firstOrNull { it.text?.toString() == case.title && button(it) != null }
            if (available != null) click(case.title)
            waitFor(true) { it == "诊断故障" || it == "重新开始" }
            if (nodes().any { it.text?.toString() == "重新开始" && button(it) != null }) click("重新开始")
            for ((probe, clue) in case.probes) {
                click(probe)
                sees(clue)
            }
            click("诊断故障")
            click(case.wrong)
            sees(case.wrongClue)
            click(case.correct)
            click("对齐装入")
            click(case.verify)
            sees(if (case.title == "吃力才打滑") "再加一点预紧力" else "尚未进入目标范围")
            repeat(case.dial / 5) { click("微调 +") }
            sees("稳定就绪")
            click(case.verify)
            sees(case.outcome)
            Log.i("WorkshopAcceptance", "订单交付 " + case.title)
        }
        sees("5 / 5")
    }
}
