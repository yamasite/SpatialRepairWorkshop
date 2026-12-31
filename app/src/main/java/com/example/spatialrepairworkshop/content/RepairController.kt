package com.example.spatialrepairworkshop.content

import android.content.SharedPreferences
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

interface RepairAudioOutput {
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

    fun probe(probe: RepairProbe): Boolean {
        if (!foreground || scene == null || probe !in theme.observations) return false
        val diagnosing = progress.phase == RepairPhase.Diagnostic
        val retesting = progress.phase == RepairPhase.Tuning && probe == theme.acceptanceProbe
        if (!diagnosing && !retesting) return false
        tick()
        lastProbe = probe
        probeSequence++
        apply(RepairAction.Probe(probe))
        if (diagnosing) {
            feedback = theme.observations.getValue(probe)
        } else {
            feedback = when {
                progress.isComplete -> theme.result
                !progress.isTuningOnTarget() && progress.tuningValue < theme.targetBand.start ->
                    "拉力计一受力，线杯就开始滑。再加一点预紧力。"
                !progress.isTuningOnTarget() -> "指针顶到红区，线杯咬得太死。松一点预紧力。"
                else -> "指针还在摆动，松手稳住 0.8 秒，再挂载拉线。"
            }
            if (progress.isComplete) audio.deliver(theme.id) else audio.failure()
            signal()
        }
        audio.audition(theme.id, probe, progress.isComplete)
        return true
    }

    fun test(): Boolean {
        if (!foreground || scene == null) return false
        tick()
        trace("test at=${clock()} phase=${progress.phase} value=${progress.tuningValue} dwell=${progress.stableTuningMillis}")
        when (progress.phase) {
            RepairPhase.Diagnostic -> {
                val missing = theme.probes.filterNot { it in progress.observedProbes }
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
        if (!foreground || scene == null || progress.phase != RepairPhase.Tuning || !value.isFinite()) return false
        lastTick = clock()
        apply(RepairAction.SetTuning(value))
        feedback = if (progress.isTuningOnTarget()) "已进入目标范围，松手保持稳定，再按${theme.testLabel}。" else theme.calibrationInstruction
        signal()
        return true
    }

    fun beginManipulation() {
        manipulating = true
        resetDwell()
    }

    /** A semantic transform was applied even when its axis does not change the tuning value. */
    fun adjustAfterAppliedTransform(value: Float): Boolean {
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
        foreground = active
        manipulating = false
        resetDwell()
        if (active) signal() else audio.pause()
    }

    fun tick() {
        val now = clock()
        val elapsed = (now - lastTick).coerceIn(0L, 100L)
        lastTick = now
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
        if (foreground && scene != null) audio.signal(theme.id, !forceFault && (progress.isComplete ||
            (progress.phase == RepairPhase.Tuning && progress.isTuningOnTarget())), progress.tuningValue)
    }
}
