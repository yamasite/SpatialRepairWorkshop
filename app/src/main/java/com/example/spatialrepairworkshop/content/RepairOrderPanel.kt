package com.example.spatialrepairworkshop.content

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

// App-owned sRGB instrument-console colors from design/design-spec.json panelRevision.
private object WorkshopInk {
    val surface = Color(0xFF111C22)
    val raised = Color(0xFF203039)
    val brass = Color(0xFFB9955B)
    val amber = Color(0xFFFFC477)
    val mint = Color(0xFF88DFC0)
    val text = Color(0xFFF3EDE2)
    val muted = Color(0xFFABB8BB)
}

@Composable
internal fun RepairOrderPanel(controller: RepairController, scene: RepairScene?) {
    val sceneReady = scene != null
    val progress = controller.progress
    val theme = controller.theme
    val accent = if (progress.isComplete) WorkshopInk.mint else WorkshopInk.amber
    val instruction = theme.instructionFor(progress.phase)
    // Feedback owns the single live message; routine calibration limits live in the meter.
    val message = controller.sceneError ?: when {
        progress.phase == RepairPhase.Tuning && controller.feedback == instruction ->
            "转动校准旋钮，让指示线进入亮色区域，然后松手测试。"
        controller.feedback.isNotBlank() -> controller.feedback
        else -> instruction
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(Brush.verticalGradient(listOf(WorkshopInk.raised, WorkshopInk.surface)))
            .drawBehind {
                // Fine brushed-metal strokes and machined corner marks share the 3D brass treatment.
                for (line in 0..(size.height / 5.dp.toPx()).toInt()) {
                    val y = line * 5.dp.toPx()
                    drawLine(WorkshopInk.text.copy(alpha = 0.018f), Offset(0f, y), Offset(size.width, y), 0.5.dp.toPx())
                }
                val inset = 9.dp.toPx()
                val arm = 8.dp.toPx()
                for (x in listOf(inset, size.width - inset)) {
                    for (y in listOf(inset, size.height - inset)) {
                        drawCircle(WorkshopInk.brass.copy(alpha = .7f), 1.5.dp.toPx(), Offset(x, y))
                        drawLine(WorkshopInk.brass.copy(alpha = .35f), Offset(x, y),
                            Offset(x + if (x < size.width / 2) arm else -arm, y), 1.dp.toPx())
                    }
                }
            }
            .border(1.dp, WorkshopInk.brass.copy(alpha = 0.65f), RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(28.dp)) {
                    val center = Offset(size.width / 2, size.height / 2)
                    val radius = size.width * .34f
                    for (tooth in 0..11) {
                        val angle = tooth * Math.PI * 2 / 12
                        val dx = kotlin.math.cos(angle).toFloat()
                        val dy = kotlin.math.sin(angle).toFloat()
                        drawLine(WorkshopInk.brass, center + Offset(dx * radius, dy * radius),
                            center + Offset(dx * radius * 1.28f, dy * radius * 1.28f), 3.dp.toPx())
                    }
                    drawCircle(WorkshopInk.brass, radius, center)
                    drawCircle(WorkshopInk.surface, radius * .72f, center)
                    drawCircle(accent, radius * .26f, center)
                }
                Text("维修工坊", color = WorkshopInk.text, style = PicoTheme.typography.titleLarge)
            }
            Text("已修复 ${controller.workshop.completedCount()} / ${RepairThemes.all.size}",
                color = WorkshopInk.brass, style = PicoTheme.typography.bodySmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RepairThemes.all.forEach { candidate ->
                val selected = candidate.id == theme.id
                Button(onClick = { controller.selectTheme(candidate.id) }, enabled = !selected,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = WorkshopInk.raised, contentColor = WorkshopInk.text),
                    modifier = Modifier.weight(1f).then(if (selected)
                        Modifier.border(1.dp, accent, RoundedCornerShape(10.dp)) else Modifier)) {
                    Text(candidate.title, color = if (selected) accent else WorkshopInk.text)
                }
            }
        }
        if (progress.isComplete) DeliveryReceipt(controller)
        else Text(when (progress.phase) {
            RepairPhase.Diagnostic -> complaint(theme.id)
            else -> theme.itemLabel
        }, color = WorkshopInk.text,
            style = PicoTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("检查", "选件", "安装", "校准", "完成").forEachIndexed { index, label ->
                val reached = index <= progress.phase.ordinal
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Canvas(Modifier.fillMaxWidth().height(3.dp)) {
                        drawRoundRect(if (reached) accent else WorkshopInk.muted.copy(alpha = 0.22f))
                    }
                    Text(label, color = if (reached) accent else WorkshopInk.muted,
                        style = PicoTheme.typography.bodySmall)
                }
            }
        }
        Text(message, color = if (controller.sceneError != null) PicoTheme.colorScheme.error else WorkshopInk.text,
            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            style = PicoTheme.typography.bodyLargeMultiline)
        if (progress.phase == RepairPhase.Tuning) CalibrationMeter(theme, progress)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            when (progress.phase) {
                RepairPhase.Diagnostic -> {
                    theme.probes.forEach { probe ->
                        val examined = probe in progress.observedProbes
                        WorkshopAction(probe.label, sceneReady, marked = examined) { controller.probe(probe) }
                    }
                    WorkshopAction("诊断故障", sceneReady) { controller.test() }
                }
                RepairPhase.PartsSorted -> {
                    val parts = listOf(theme.partLabel) + theme.wrongPartLabels
                    parts.withIndex().sortedBy { it.value }.forEach { part ->
                        WorkshopAction(part.value, sceneReady) { controller.pick(part.index) }
                    }
                }
                RepairPhase.PartInstalled -> WorkshopAction("对齐装入", sceneReady) { scene?.installCurrent() }
                RepairPhase.Tuning -> {
                    WorkshopAction("微调 −", sceneReady) { controller.adjust(progress.tuningValue - 5f) }
                    WorkshopAction("微调 +", sceneReady) { controller.adjust(progress.tuningValue + 5f) }
                    if (theme.id == "reel") WorkshopAction(RepairProbe.PullLine.label, sceneReady) {
                        controller.probe(RepairProbe.PullLine)
                    } else WorkshopAction(theme.testLabel, sceneReady) { controller.test() }
                }
                RepairPhase.Tested -> {
                    WorkshopAction("下一件", sceneReady) { controller.next() }
                    WorkshopAction("重新开始", sceneReady) { controller.restart() }
                }
            }
        }
        if (progress.phase != RepairPhase.Tested && progress.phase != RepairPhase.Diagnostic)
            WorkshopAction("重新开始", sceneReady) { controller.restart() }
    }
}

@Composable
private fun DeliveryReceipt(controller: RepairController) {
    val stamp = remember(controller.theme.id) { Animatable(0f) }
    LaunchedEffect(stamp) { stamp.animateTo(1f, tween(420)) }
    Row(Modifier.fillMaxWidth().background(WorkshopInk.surface, RoundedCornerShape(8.dp)).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(44.dp)) {
            val opacity = stamp.value
            val ink = WorkshopInk.mint.copy(alpha = opacity)
            val radius = size.minDimension * (.50f - .09f * opacity)
            drawCircle(ink, radius, style = Stroke(1.5.dp.toPx()))
            drawCircle(ink.copy(alpha = opacity * .55f), radius * .83f, style = Stroke(.75.dp.toPx()))
            val middle = center + Offset(-radius*.12f,radius*.25f)
            drawLine(ink, center + Offset(-radius*.48f,-radius*.03f), middle, 2.dp.toPx())
            drawLine(ink, middle, center + Offset(radius*.50f,-radius*.35f), 2.dp.toPx())
        }
        Column {
            val complete = controller.workshop.completedCount()
            Text(if (complete == RepairThemes.all.size) "工单簿 · 全部交付" else "工单簿 · 已交付 $complete 件",
                color = WorkshopInk.mint, style = PicoTheme.typography.bodyMedium)
            Text(handover(controller.theme.id), color = WorkshopInk.text, style = PicoTheme.typography.bodySmall)
        }
    }
}

private fun complaint(id: String) = when (id) {
    "radio_contact" -> "岚姐 · 「手一松，报潮就听不见了。我还得腾手称鱼呢。」"
    "radio" -> "鱼市早班 · 「我在调台钮上留了红线。转回那里，也只剩沙沙声。」"
    "reel" -> "岚姐 · 「空摇顺得很，鱼一拽，线轮就兜不住了。」"
    "lamp" -> "夜班摊主 · 「数零钱的时候，灯总闪。昨晚又找错了一块钱。」"
    else -> "开市人 · 「每天照这钟起摊，今天却是隔壁先开了门。」"
}

private fun handover(id: String) = when (id) {
    "radio_contact" -> "岚姐松开后盖。收音机还响着，她终于能用两只手称鱼了。"
    "radio" -> "红线重新对上早班频道。隔壁摊主探过头来，也想听听潮讯。"
    "reel" -> "一松一紧，线轮都接住了。岚姐收回试线，把竿放回明早出船的筐里。"
    "lamp" -> "暖灯稳稳亮着。摊主把两枚硬币放在灯下，这回看清了。"
    else -> "分针过了刻线，滴答声稳了下来。摊主照着它写下明早的开市时间。"
}

@Composable
private fun WorkshopAction(label: String, enabled: Boolean, marked: Boolean = false, click: () -> Unit) {
    Button(onClick = click, enabled = enabled, shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.buttonColors(containerColor = WorkshopInk.raised,
            contentColor = if (marked) WorkshopInk.mint else WorkshopInk.text)) {
        Text(label)
    }
}

@Composable
private fun CalibrationMeter(theme: RepairTheme, progress: RepairOrderProgress) {
    val onTarget = progress.isTuningOnTarget()
    val accent = if (onTarget) WorkshopInk.mint else WorkshopInk.amber
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(WorkshopInk.surface)
        .padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${theme.calibrationLabel}  ${progress.tuningValue.toInt()}", color = accent,
                style = PicoTheme.typography.bodyMedium)
            Text("目标 ${progress.targetBand.start.toInt()}–${progress.targetBand.endInclusive.toInt()}",
                color = WorkshopInk.muted, style = PicoTheme.typography.bodySmall)
        }
        Canvas(Modifier.fillMaxWidth().height(28.dp)) {
            val inset = 3.dp.toPx()
            val width = size.width - inset * 2
            val y = size.height * 0.6f
            drawLine(WorkshopInk.muted.copy(alpha = 0.45f), Offset(inset, y), Offset(size.width - inset, y), 1.dp.toPx())
            for (tick in 0..20) {
                val x = inset + width * tick / 20f
                drawLine(WorkshopInk.muted.copy(alpha = 0.45f), Offset(x, y),
                    Offset(x, y - if (tick % 5 == 0) 10.dp.toPx() else 5.dp.toPx()), 1.dp.toPx())
            }
            val left = inset + width * progress.targetBand.start / 100f
            drawRect(WorkshopInk.mint.copy(alpha = 0.22f), Offset(left, 0f),
                Size(width * (progress.targetBand.endInclusive - progress.targetBand.start) / 100f, y + 3.dp.toPx()))
            val x = inset + width * progress.tuningValue.coerceIn(0f, 100f) / 100f
            drawLine(accent, Offset(x, 0f), Offset(x, y + 5.dp.toPx()), 2.dp.toPx())
            drawCircle(accent, 3.dp.toPx(), Offset(x, y))
        }
        val hold = (progress.stableTuningMillis.toFloat() / theme.stableDwellMillis.coerceAtLeast(1L)).coerceIn(0f, 1f)
        Canvas(Modifier.fillMaxWidth().height(4.dp)) {
            for (index in 0..15) {
                val gap = 3.dp.toPx()
                val width = (size.width - gap * 15) / 16f
                drawRect(if ((index + 1) / 16f <= hold) WorkshopInk.mint else WorkshopInk.raised,
                    Offset(index * (width + gap), 0f), Size(width, size.height))
            }
        }
        Text(if (hold >= 1f) "稳定就绪，可以测试" else
            "松手保持稳定 · ${progress.stableTuningMillis / 1000f} / ${theme.stableDwellMillis / 1000f} 秒",
            color = if (hold >= 1f) WorkshopInk.mint else WorkshopInk.muted, style = PicoTheme.typography.bodySmall)
    }
}
