package com.example.spatialrepairworkshop.content

import android.content.SharedPreferences
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

interface RepairAudioOutput {
    fun scanRadio(value: Float) { signal("radio", value in 45f..55f, value) }
    fun signal(theme: String, ready: Boolean, value: Float)
    fun audition(themeId: String, probe: RepairProbe, repaired: Boolean) {}
    fun failure()
    fun success()
    fun deliver(themeId: String) { success() }
    fun stopSignal()
    fun pause()
}

interface RepairSceneOutput {
    fun render(progress: RepairOrderProgress)
    fun animate(now: Long)
}

/** All input surfaces enter here. Spatial transforms alone never complete an order. */
class RepairController(
    private val preferences: SharedPreferences,
    private val audio: RepairAudioOutput,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
    private val trace: (String) -> Unit = {},
) {
    var workshop by mutableStateOf(repairWorkshopFromPreference(preferences.getString("current_order", null)))
        private set
    val progress get() = workshop.currentProgress
    val theme get() = RepairThemes.byId(workshop.selectedThemeId) ?: RepairThemes.radio
    var feedback by mutableStateOf(theme.instructionFor(progress.phase))
        private set
    var sceneError by mutableStateOf<String?>(null)
        private set
    var scene: RepairSceneOutput? = null
        private set
    var lastProbe by mutableStateOf<RepairProbe?>(null)
        private set
    var probeSequence by mutableStateOf(0)
        private set
    var pulling by mutableStateOf(false)
        private set
    var replayRunning by mutableStateOf(false)
        private set
    var loadLevel by mutableStateOf(0f)
        private set
    var lineSlip by mutableStateOf(0f)
        private set
    private val stroke = mutableListOf<Int>()
    private var nextSampleTime = 0L
    private var foreground = true
    val isForeground get() = foreground
    private var manipulating = false
    private var lastTick = clock()

    fun attach(scene: RepairSceneOutput) {
        this.scene = scene
        sceneError = null
        scene.render(progress)
        signal()
    }

    fun detach(scene: RepairSceneOutput) {
        if (this.scene === scene) {
            stopLoadBench()
            this.scene = null
            audio.stopSignal()
        }
    }

    fun loadingFailed(message: String) { sceneError = message; feedback = message; audio.stopSignal() }

    private fun apply(action: RepairAction, persist: Boolean = true) {
        workshop = reduceRepairWorkshop(workshop, action)
        if (persist) preferences.edit().putString("current_order", workshop.toPreferenceValue()).apply()
        scene?.render(progress)
    }

    fun selectTheme(id: String): Boolean {
        if (RepairThemes.byId(id) == null || id == theme.id) return false
        stopLoadBench()
        audio.stopSignal()
        manipulating = false
        lastTick = clock()
        // The old scene must never render the new recipe while its replacement loads.
        scene = null
        lastProbe = null
        apply(RepairAction.SelectTheme(id))
        feedback = theme.instructionFor(progress.phase)
        sceneError = null
        return true
    }

    fun restart(): Boolean {
        if (scene == null) return false
        stopLoadBench()
        manipulating = false
        lastProbe = null
        apply(RepairAction.Reset)
        feedback = theme.diagnosisInstruction
        signal()
        return true
    }

    fun next(): Boolean {
        if (!progress.isComplete) return false
        val index = RepairThemes.all.indexOfFirst { it.id == theme.id }
        return selectTheme(RepairThemes.all[(index + 1) % RepairThemes.all.size].id)
    }

    private val needsReference get() = !progress.hasLightLoad || !progress.hasHeavyLoad

    fun beginPull(): Boolean {
        if (!foreground || scene == null || theme.asset?.mechanism != RepairMechanism.Reel ||
            replayRunning || pulling || (progress.phase != RepairPhase.Diagnostic &&
                !(progress.phase == RepairPhase.Tuning && needsReference))) return false
        stroke.clear()
        pulling = true
        loadLevel = 0f
        lineSlip = 0f
        return true
    }

    fun samplePull(load: Float): Boolean {
        if (!pulling || !load.isFinite()) return false
        loadLevel = load.coerceIn(0f, 1f)
        lineSlip = reelSlip(loadLevel, REEL_WORN_THRESHOLD)
        val level = (loadLevel * 10f + .5f).toInt()
        if (level > 0 && level != stroke.lastOrNull()) {
            if (stroke.size >= MAX_STROKE_POINTS) {
                // Retain first/last samples and the peak; discard the least distinct interior point.
                val peakIndex = stroke.indexOf(stroke.max())
                val index = (1 until stroke.lastIndex).filter { it != peakIndex }.minBy {
                    kotlin.math.abs(stroke[it - 1] - stroke[it]) + kotlin.math.abs(stroke[it] - stroke[it + 1])
                }
                stroke.removeAt(index)
            }
            stroke.add(level)
        }
        return true
    }

    fun endPull(): Boolean {
        if (!pulling) return false
        val samples = stroke.toList()
        val peak = samples.maxOrNull() ?: 0
        cancelPull()
        lastProbe = RepairProbe.PullLine
        probeSequence++
        apply(RepairAction.RecordStroke(samples))
        feedback = when (peak) {
            in 2..5 -> if (peak / 10f > REEL_WORN_THRESHOLD) "轻拉已录。线杯刚吃力就退线。"
                else "轻拉已录。轻力下手柄还能收线。"
            in 8..10 -> "重拉已录。线杯失载倒转，拉力针一下掉了。"
            else -> "这笔跨度不够鲜明。轻拉到两至五格就松手，重拉到八格以上。"
        }
        if (peak in 2..5 || peak in 8..10) {
            feedback += when {
                !progress.hasLightLoad -> " 再单独轻拉一次。"
                !progress.hasHeavyLoad -> " 再单独重拉一次。"
                else -> " 两笔载荷已存。"
            }
        }
        audio.audition(theme.id, RepairProbe.PullLine, false)
        return true
    }

    fun cancelPull() {
        pulling = false
        stroke.clear()
        loadLevel = 0f
        lineSlip = 0f
    }

    fun pullPreset(heavy: Boolean): Boolean {
        if (!beginPull()) return false
        val ramp = if (heavy) listOf(.2f, .5f, .8f, .95f, .7f, .4f) else listOf(.1f, .2f, .4f, .3f, .1f)
        ramp.forEach(::samplePull)
        return endPull()
    }

    fun replayLoad(): Boolean {
        if (!foreground || scene == null || theme.asset?.mechanism != RepairMechanism.Reel ||
            progress.phase != RepairPhase.Tuning || replayRunning || manipulating || pulling) return false
        if (needsReference) {
            feedback = "旧工单缺少负载记录。在桌边各补录一笔轻拉和重拉，再回放。"
            return false
        }
        lastProbe = RepairProbe.PullLine
        probeSequence++
        replayRunning = true
        nextSampleTime = clock()
        feedback = "正在回放原样载荷。看轻拉时线杯能否咬住、重拉时能否平顺让线。"
        audio.audition(theme.id, RepairProbe.PullLine, false)
        return true
    }

    private fun stopLoadBench() {
        cancelPull()
        if (replayRunning) {
            replayRunning = false
            apply(RepairAction.ResetTuningDwell, persist = false)
            feedback = "回放已中断。两笔载荷仍在，可从头再验。"
        }
    }

    private fun replayTick(now: Long) {
        if (!replayRunning || now < nextSampleTime) return
        val position = progress.replayIndex
        val trace = progress.loadTrace
        loadLevel = trace[position] / 10f
        lineSlip = reelSlip(loadLevel, progress.clutchThreshold)
        val last = position == trace.lastIndex
        apply(RepairAction.ReplaySample(position), persist = last)
        nextSampleTime = now + 105L
        if (!last) return
        replayRunning = false
        feedback = when (progress.clutchResult()) {
            ClutchResult.TooLoose -> "回放过松：受力时放线太多。拧紧泄力，再用刚才那条曲线复测。"
            ClutchResult.TooTight -> "回放过紧：重拉时线杯咬死。松一点泄力，让线先于断线。"
            ClutchResult.Balanced -> theme.result
        }
        if (progress.isComplete) audio.deliver(theme.id) else audio.failure()
        signal()
    }

    fun probe(probe: RepairProbe): Boolean {
        if (!foreground || scene == null || probe !in theme.observations) return false
        if (theme.asset?.mechanism == RepairMechanism.Reel && probe == RepairProbe.PullLine) {
            return if (progress.phase == RepairPhase.Diagnostic || (progress.phase == RepairPhase.Tuning && needsReference))
                pullPreset(heavy = progress.hasLightLoad) else replayLoad()
        }
        if (progress.phase != RepairPhase.Diagnostic) return false
        lastProbe = probe
        probeSequence++
        apply(RepairAction.Probe(probe))
        feedback = theme.observations.getValue(probe)
        audio.audition(theme.id, probe, false)
        return true
    }

    fun test(): Boolean {
        if (!foreground || scene == null) return false
        tick()
        trace("test at=${clock()} phase=${progress.phase} value=${progress.tuningValue} dwell=${progress.stableTuningMillis}")
        when (progress.phase) {
            RepairPhase.Diagnostic -> {
                if (theme.asset?.mechanism == RepairMechanism.Reel && needsReference) {
                    feedback = "请分别录下两次受力：" + (if (!progress.hasLightLoad) "轻拉到两至五格。" else "") +
                        (if (!progress.hasHeavyLoad) "重拉到八格以上。" else "")
                    return true
                }
                val missing = theme.probes.filterNot { it in progress.observedProbes }
                if (pulling) return false
                if (missing.isNotEmpty()) {
                    feedback = "还需要检查：" + missing.joinToString("、") { it.label } + "。"
                    return true
                }
                apply(RepairAction.CompleteDiagnosis)
                feedback = theme.sortingInstruction
                if (theme.probes.isEmpty()) audio.failure()
                signal(forceFault = true)
            }
            RepairPhase.Tuning -> {
                theme.acceptanceProbe?.let {
                    feedback = "扣好桌边拉力计，用“${it.label}”验证受力时能否收线。"
                    return true
                }
                apply(RepairAction.Test)
                feedback = if (progress.isComplete) theme.result else if (!progress.isTuningOnTarget())
                    "${theme.calibrationLabel}尚未进入目标范围，请继续调整。" else
                    "控件需要静止 ${theme.stableDwellMillis / 1000f} 秒，再测试。"
                if (progress.isComplete) audio.deliver(theme.id) else audio.failure()
                signal()
            }
            RepairPhase.Tested -> { feedback = theme.result; signal() }
            else -> return fail("先挑选正确零件并装入插槽，再进行测试。")
        }
        return true
    }

    fun pick(candidate: Int): Boolean {
        if (!foreground || scene == null || progress.phase != RepairPhase.PartsSorted) return false
        if (candidate != 0) return wrongPick(candidate)
        apply(RepairAction.SortParts)
        feedback = theme.installationInstruction
        return true
    }

    /** Used after pointer release, SDK move callbacks, and the screen reader install action. */
    fun place(candidate: Int, atSocket: Boolean): Boolean {
        if (!foreground || scene == null) return false
        if (progress.phase !in listOf(RepairPhase.PartsSorted, RepairPhase.PartInstalled)) return false
        if (candidate != 0) return wrongPick(candidate)
        if (progress.phase == RepairPhase.PartsSorted) pick(0)
        if (!atSocket) return fail("位置未对齐：将${theme.partLabel}移到标记的${theme.socketLabel}。")
        apply(RepairAction.InstallPart)
        feedback = theme.calibrationInstruction
        audio.success()
        signal()
        return true
    }

    fun adjust(value: Float): Boolean {
        if (replayRunning || !foreground || scene == null || progress.phase != RepairPhase.Tuning || !value.isFinite()) return false
        lastTick = clock()
        apply(RepairAction.SetTuning(value))
        feedback = if (theme.asset?.mechanism == RepairMechanism.Reel) "预紧力 ${progress.tuningValue.toInt()}。回放原样载荷，观察线杯收放。"
        else if (progress.isTuningOnTarget()) "已进入目标范围，松手保持稳定，再按${theme.testLabel}。" else theme.calibrationInstruction
        signal()
        return true
    }

    fun beginManipulation() {
        if (replayRunning) return
        manipulating = true
        resetDwell()
    }

    /** A semantic transform was applied even when its axis does not change the tuning value. */
    fun adjustAfterAppliedTransform(value: Float): Boolean {
        if (replayRunning) return false
        trace("transform at=${clock()} dwell_before=${progress.stableTuningMillis}")
        beginManipulation()
        return try { adjust(value) } finally {
            endManipulation()
            trace("transform-ended at=${clock()} dwell_after=${progress.stableTuningMillis}")
        }
    }

    fun endManipulation() { manipulating = false; lastTick = clock() }

    private fun resetDwell() {
        val id = theme.id
        workshop = workshop.copy(progressByTheme = workshop.progressByTheme + (id to progress.copy(stableTuningMillis = 0L)))
        lastTick = clock()
        scene?.render(progress)
    }

    fun setForeground(active: Boolean) {
        if (!active) stopLoadBench()
        foreground = active
        manipulating = false
        resetDwell()
        if (active) signal() else audio.pause()
    }

    fun tick() {
        val now = clock()
        val elapsed = (now - lastTick).coerceIn(0L, 100L)
        lastTick = now
        if (replayRunning) { replayTick(now); return }
        if (theme.asset?.mechanism == RepairMechanism.Reel) return
        if (foreground && !manipulating && scene != null && progress.phase == RepairPhase.Tuning && !progress.isCalibrationStable) {
            apply(RepairAction.AdvanceTuningDwell(elapsed), persist = false)
        }
    }

    private fun wrongPick(candidate: Int): Boolean {
        val name = theme.wrongPartLabels.getOrNull(candidate - 1) ?: "零件"
        return fail(theme.wrongPartEvidence.getOrNull(candidate - 1) ?: "${name}不匹配，请放回零件盘。")
    }

    private fun fail(message: String): Boolean {
        workshop = workshop.copy(progressByTheme = workshop.progressByTheme +
            (theme.id to progress.copy(errorCount = (progress.errorCount.toLong() + 1).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())))
        preferences.edit().putString("current_order", workshop.toPreferenceValue()).apply()
        feedback = message
        scene?.render(progress)
        audio.failure()
        return true // The rejected attempt was handled, but no phase advanced.
    }

    private fun signal(forceFault: Boolean = false) {
        if (foreground && scene != null && !forceFault && theme.id == "radio" && progress.phase == RepairPhase.Tuning) {
            audio.scanRadio(progress.tuningValue)
            return
        }
        if (foreground && scene != null) audio.signal(theme.id, !forceFault && (progress.isComplete ||
            (theme.asset?.mechanism != RepairMechanism.Reel && progress.phase == RepairPhase.Tuning && progress.isTuningOnTarget())), progress.tuningValue)
    }
}
