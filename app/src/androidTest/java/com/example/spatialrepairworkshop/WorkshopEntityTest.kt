package com.example.spatialrepairworkshop

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Input goes through the ROM's published spatial accessibility nodes. */
@RunWith(AndroidJUnit4::class)
class WorkshopEntityTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val automation get() = instrumentation.uiAutomation
    private val context get() = instrumentation.targetContext
    private val extraKey = "com.pico.spatial.accessibility.extra.SPATIAL_NODE_DATA_V1"
    private val idKey = "pico.a11y.semantic_id"
    private val journal = "repair.journal"

    private fun nodes(): Map<String, AccessibilityNodeInfo> {
        automation.clearCache()
        val displays = automation.windowsOnAllDisplays
        val spatial = mutableMapOf<String, AccessibilityNodeInfo>()
        fun visit(node: AccessibilityNodeInfo) {
            if (extraKey in node.availableExtraData) node.refreshWithExtraData(extraKey, Bundle())
            node.extras.getString(idKey)?.let { spatial[it] = node }
            for (i in 0 until node.childCount) node.getChild(i)?.let(::visit)
        }
        for (i in 0 until displays.size()) {
            for (window in displays.valueAt(i)) {
                val root = window.root ?: continue
                if (root.packageName == context.packageName) visit(root)
            }
        }
        return spatial
    }

    private fun waitNode(id: String, match: (AccessibilityNodeInfo) -> Boolean = { true }): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + 60_000
        var last = emptyMap<String, AccessibilityNodeInfo>()
        do {
            last = nodes()
            last[id]?.takeIf(match)?.let { return it }
            SystemClock.sleep(110)
        } while (SystemClock.uptimeMillis() < deadline)
        error("找不到可用的 $id。实物 " + last.mapValues { it.value.text })
    }

    private fun action(id: String, label: String? = null, transform: Pair<String, FloatArray>? = null) {
        val code = when (transform?.first) {
            "translation" -> 0x02010001
            "rotation" -> 0x02010002
            else -> if (label == null) AccessibilityNodeInfo.ACTION_CLICK else null
        }
        fun target(node: AccessibilityNodeInfo) = node.actionList.firstOrNull {
            if (code != null) it.id == code else it.label?.toString() == label
        }
        val node = waitNode(id) { target(it) != null }
        val arguments = transform?.let { Bundle().apply { putFloatArray(it.first, it.second) } }
        assertTrue("实物动作 $id / $label", node.performAction(requireNotNull(target(node)).id, arguments))
        Log.i("WorkshopAcceptance", "实物操作 $id " + (label ?: transform?.first ?: "click"))
    }

    private fun paper(title: String, phase: String, clue: String = ""): String =
        waitNode(journal) { val value = it.text.toString()
            value.startsWith("$title，$phase，") && clue in value
        }.text.toString()

    private data class Order(val id: String, val title: String, val probes: List<Pair<String, String>>,
                             val incorrect: String, val target: Int, val outcome: String)

    private val orders = listOf(
        Order("radio", "红线那一台", listOf("cover" to "电源灯始终亮着", "dial" to "指针没动"),
            "电源灯没有变化", 50, "一字不落"),
        Order("radio_contact", "松手就静音", listOf("dial" to "电源灯一直没亮", "cover" to "手一松"),
            "指针能顺着旋钮", 40, "把鱼筐端上了秤"),
        Order("reel", "吃力才打滑", listOf("handle" to "没有卡顿"),
            "只有加上负载", 60, "轻拉咬合，重拉平顺让线"),
        Order("lamp", "暖灯重亮", emptyList(), "不匹配", 70, "恢复温暖灯光"),
        Order("clock", "滴答归时", emptyList(), "不匹配", 30, "重新准确走时"),
    )

    private fun complete(order: Order) {
        val ticket = "repair.order." + order.id
        val initial = waitNode(journal).text.toString()
        if (!initial.startsWith(order.title + "，")) action(ticket)
        val active = waitNode(journal) { it.text.toString().startsWith(order.title + "，") }.text.toString()
        if ("，已交付，" in active) {
            // The persistent paper changes first. Wait for this order's 3D workpiece to load.
            waitNode("repair.item") { order.outcome in it.text.toString() }
            action(ticket)
        }
        // Resume in-progress saves. On a replay all interactions below start from diagnosis.
        val phase = waitNode(journal) { it.text.toString().startsWith(order.title + "，") &&
            "，已交付，" !in it.text.toString() }.text.toString().split('，')[1]
        if (phase == "诊断") {
            for ((probe, observation) in order.probes) {
                action("repair.probe.$probe")
                paper(order.title, "诊断", observation)
            }
            if (order.id == "reel") {
                action("repair.probe.load", "记录轻拉")
                paper(order.title, "诊断", "轻拉已录")
                action("repair.test")
                paper(order.title, "诊断", "重拉")
                action("repair.probe.load", "记录重拉")
                paper(order.title, "诊断", "两笔载荷已存")
            }
            action("repair.test")
            paper(order.title, "选件")
        }
        if (phase == "诊断" || phase == "选件") {
            action("repair.part.wrong_a")
            paper(order.title, "选件", order.incorrect)
            action("repair.part.correct")
            paper(order.title, "安装")
        }
        if (phase != "校准") {
            action("repair.part.correct", transform = "translation" to floatArrayOf(.02f, 0f, 0f))
            paper(order.title, "安装", "位置未对齐")
            action("repair.socket", "安装当前正确零件")
            paper(order.title, "校准")
        }
        val verify = if (order.id == "reel") "repair.probe.load" else "repair.test"
        var reading = waitNode("repair.calibration").text.toString()
        val value = Regex("([0-9]+)，(?:目标|用原样载荷)").find(reading)?.groupValues?.get(1)?.toInt()
            ?: error("读不到仪表刻度：$reading")
        var measured = value
        if (measured == 0) {
            action(verify)
            paper(order.title, "校准", if (order.id == "reel") "回放过松" else "尚未进入目标范围")
        }
        fun turnTo(target: Int) {
            val step = if (target > measured) "增加校准值" else "减少校准值"
            repeat(kotlin.math.abs(target - measured) / 5) { action("repair.calibration", step) }
            measured = target
        }
        if (order.id == "reel") {
            turnTo(100)
            action(verify)
            paper(order.title, "校准", "回放过紧")
        }
        turnTo(order.target)
        if (order.id == "radio") {
            // Rotation around X leaves the radio's Y-axis tuning unchanged and restarts the dwell.
            action("repair.calibration", transform = "rotation" to floatArrayOf(.258819f, 0f, 0f, .965926f))
        }
        if (order.id != "reel") {
            reading = waitNode("repair.gauge") { "800 / 800" in it.text.toString() }.text.toString()
            assertTrue(reading, reading.contains(order.target.toString()))
        }
        action(verify)
        paper(order.title, "已交付", order.outcome)
        Log.i("WorkshopAcceptance", "实物交付 " + order.title)
    }

    @Test
    fun fiveOrdersOnThePhysicalWorkbench() {
        val service = automation.serviceInfo
        service.flags = service.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        automation.serviceInfo = service
        val intent = requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        waitNode(journal)
        val owners = nodes()
        assertFalse("默认场景保留了旧二维订单面板", "repair.order_panel" in owners)
        for (order in orders) waitNode("repair.order." + order.id)
        action(journal)
        action(journal)
        orders.forEach(::complete)
        val letter = "今早听着潮讯开的摊。给你留了条鱼。——岚"
        assertTrue(paper(orders.last().title, "已交付", letter).contains("已交付 5/5"))
        action("repair.order.lamp")
        paper("暖灯重亮", "已交付", letter)
        action("repair.order.clock")
        paper("滴答归时", "已交付", letter)
    }
}
