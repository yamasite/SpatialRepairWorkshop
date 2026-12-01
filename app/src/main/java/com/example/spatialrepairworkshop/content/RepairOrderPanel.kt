package com.example.spatialrepairworkshop.content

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
internal fun RepairOrderPanel(controller: RepairController, sceneReady: Boolean) {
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
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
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
        Text(theme.itemLabel, color = WorkshopInk.text, style = PicoTheme.typography.titleMedium)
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
        if (progress.isComplete && progress.errorCount > 0) {
            Text("本次调整 ${progress.errorCount} 次", color = WorkshopInk.muted, style = PicoTheme.typography.bodySmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { controller.test() },
                enabled = sceneReady && progress.phase in listOf(RepairPhase.Diagnostic, RepairPhase.Tuning),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = WorkshopInk.surface),
                modifier = Modifier.weight(1f)) {
                Text(if (progress.phase == RepairPhase.Diagnostic) "诊断故障" else theme.testLabel)
            }
            Button(onClick = { controller.restart() }, enabled = sceneReady,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = WorkshopInk.raised, contentColor = WorkshopInk.text),
                modifier = Modifier.weight(1f)) { Text("重新开始") }
            if (progress.isComplete) Button(onClick = { controller.next() },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = WorkshopInk.raised, contentColor = WorkshopInk.mint),
                modifier = Modifier.weight(1f)) { Text("下一件") }
        }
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
