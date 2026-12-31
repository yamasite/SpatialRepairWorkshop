package com.example.spatialrepairworkshop

import com.example.spatialrepairworkshop.content.RepairProbe
import com.example.spatialrepairworkshop.content.RepairAction
import com.example.spatialrepairworkshop.content.RepairOrderProgress
import com.example.spatialrepairworkshop.content.RepairPhase
import com.example.spatialrepairworkshop.content.RepairTheme
import com.example.spatialrepairworkshop.content.RepairThemes
import com.example.spatialrepairworkshop.content.RepairWorkshopProgress
import com.example.spatialrepairworkshop.content.reduceRepairOrder
import com.example.spatialrepairworkshop.content.reduceRepairWorkshop
import com.example.spatialrepairworkshop.content.repairOrderFromPreference
import com.example.spatialrepairworkshop.content.repairWorkshopFromPreference
import com.example.spatialrepairworkshop.content.toPreferenceValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RepairWorkshopTest {
    private fun apply(
        state: RepairWorkshopProgress,
        action: RepairAction,
        themes: List<RepairTheme> = RepairThemes.all,
    ): RepairWorkshopProgress = reduceRepairWorkshop(state, action, themes)

    private fun reachTuning(
        state: RepairWorkshopProgress,
        themes: List<RepairTheme> = RepairThemes.all,
    ): RepairWorkshopProgress {
        assertEquals(RepairPhase.Diagnostic, state.currentProgress.phase)
        val theme = themes.first { it.id == state.selectedThemeId }
        val examined = theme.probes.fold(state) { next, probe -> apply(next, RepairAction.Probe(probe), themes) }
        var next = apply(examined, RepairAction.CompleteDiagnosis, themes)
        assertEquals(RepairPhase.PartsSorted, next.currentProgress.phase)
        next = apply(next, RepairAction.SortParts, themes)
        assertEquals(RepairPhase.PartInstalled, next.currentProgress.phase)
        next = apply(next, RepairAction.InstallPart, themes)
        assertEquals(RepairPhase.Tuning, next.currentProgress.phase)
        return next
    }

    private fun complete(
        state: RepairWorkshopProgress,
        value: Float,
        themes: List<RepairTheme> = RepairThemes.all,
        dwellMillis: Long = 800L,
    ): RepairWorkshopProgress {
        var next = reachTuning(state, themes)
        next = apply(next, RepairAction.SetTuning(value), themes)
        assertTrue(next.currentProgress.isTuningOnTarget())
        assertFalse(next.currentProgress.isCalibrationStable)
        next = apply(next, RepairAction.AdvanceTuningDwell(dwellMillis), themes)
        assertTrue(next.currentProgress.isCalibrationStable)
        val accepted = themes.first { it.id == state.selectedThemeId }.acceptanceProbe
        next = apply(next, accepted?.let { RepairAction.Probe(it) } ?: RepairAction.Test, themes)
        assertEquals(RepairPhase.Tested, next.currentProgress.phase)
        assertTrue(next.currentProgress.isComplete)
        return next
    }

    @Test
    fun `diagnosis compares both observations and survives an intermission`() {
        for (id in listOf("radio", "radio_contact", "reel")) {
            val state = apply(RepairWorkshopProgress(), RepairAction.SelectTheme(id))
            val probes = RepairThemes.byId(id)!!.probes
            assertEquals(state, apply(state, RepairAction.CompleteDiagnosis))
            val partial = apply(state, RepairAction.Probe(probes.last()))
            assertEquals(partial, apply(partial, RepairAction.Probe(probes.last())))
            assertEquals(partial, apply(partial, RepairAction.CompleteDiagnosis))
            val restored = repairWorkshopFromPreference(partial.toPreferenceValue())
            assertEquals(partial, restored)
            val examined = apply(restored, RepairAction.Probe(probes.first()))
            assertEquals(RepairPhase.PartsSorted, apply(examined, RepairAction.CompleteDiagnosis).currentProgress.phase)
            assertTrue(apply(examined, RepairAction.Reset).currentProgress.observedProbes.isEmpty())
        }
    }

    @Test
    fun `loaded reel cannot pass an empty or unstable bench test`() {
        val initial = apply(RepairWorkshopProgress(), RepairAction.SelectTheme("reel"))
        val tuning = reachTuning(initial)
        val loose = apply(tuning, RepairAction.Probe(RepairProbe.PullLine))
        assertEquals(1, loose.currentProgress.errorCount)
        val adjusted = apply(loose, RepairAction.SetTuning(60f))
        val unstable = apply(adjusted, RepairAction.Probe(RepairProbe.PullLine))
        assertEquals(2, unstable.currentProgress.errorCount)
        val stable = apply(unstable, RepairAction.AdvanceTuningDwell(800))
        assertEquals(stable, apply(stable, RepairAction.Test))
        assertEquals(stable, apply(stable, RepairAction.Probe(RepairProbe.FreeSpin)))
        assertTrue(apply(stable, RepairAction.Probe(RepairProbe.PullLine)).currentProgress.isComplete)
    }

    @Test
    fun `radio completes its full repair flow at frequency 50`() {
        val state = complete(RepairWorkshopProgress(), 50f)
        assertEquals(45f..55f, state.currentProgress.targetBand)
        assertEquals(setOf("radio"), state.completedThemeIds)
        assertEquals(1, state.completedCount())
        assertFalse(state.isCatalogComplete())
    }

    @Test
    fun `lamp completes its full repair flow at calibration 70`() {
        val initial = apply(RepairWorkshopProgress(), RepairAction.SelectTheme("lamp"))
        val state = complete(initial, 70f)
        assertEquals(65f..75f, state.currentProgress.targetBand)
        assertEquals(setOf("lamp"), state.completedThemeIds)
        assertFalse(state.progressByTheme.getValue("radio").isComplete)
    }

    @Test
    fun `clock completes its full repair flow at timing 30`() {
        val initial = apply(RepairWorkshopProgress(), RepairAction.SelectOrder(2))
        val state = complete(initial, 30f)
        assertEquals("clock", state.selectedThemeId)
        assertEquals(25f..35f, state.currentProgress.targetBand)
        assertEquals(setOf("clock"), state.completedThemeIds)
    }

    @Test
    fun `all five repairs complete exactly once and next order wraps to saved radio`() {
        var state = complete(RepairWorkshopProgress(), 50f)
        state = apply(state, RepairAction.StartNextOrder)
        assertEquals("lamp", state.selectedThemeId)
        state = complete(state, 70f)
        state = apply(state, RepairAction.StartNextOrder)
        assertEquals("clock", state.selectedThemeId)
        state = complete(state, 30f)
        assertEquals(setOf("radio", "lamp", "clock"), state.completedThemeIds)
        assertEquals(3, state.completedCount())
        assertFalse(state.isCatalogComplete())
        state = complete(apply(state, RepairAction.StartNextOrder), 40f)
        state = complete(apply(state, RepairAction.StartNextOrder), 60f)
        assertTrue(state.isCatalogComplete())
        assertEquals(state, apply(state, RepairAction.Test))
        state = apply(state, RepairAction.StartNextOrder)
        assertEquals("radio", state.selectedThemeId)
        assertTrue(state.currentProgress.isComplete)
        assertEquals(5, state.completedCount())
    }

    @Test
    fun `early actions cannot bypass diagnosis sorting installation or testing phases`() {
        val diagnostic = RepairWorkshopProgress()
        val examined = RepairThemes.radio.probes.fold(diagnostic) { state, probe -> apply(state, RepairAction.Probe(probe)) }
        val sorted = apply(examined, RepairAction.CompleteDiagnosis)
        val installing = apply(sorted, RepairAction.SortParts)
        val completed = complete(diagnostic, 50f)
        val cases = listOf(
            diagnostic to listOf(RepairAction.SortParts, RepairAction.InstallPart, RepairAction.Test),
            sorted to listOf(RepairAction.CompleteDiagnosis, RepairAction.InstallPart, RepairAction.Test),
            installing to listOf(RepairAction.CompleteDiagnosis, RepairAction.SortParts, RepairAction.Test),
            completed to listOf(RepairAction.CompleteDiagnosis, RepairAction.SortParts, RepairAction.InstallPart, RepairAction.Test),
        )
        for ((state, actions) in cases) {
            for (action in actions + listOf(RepairAction.SetTuning(50f), RepairAction.AdvanceTuningDwell(800L))) {
                assertEquals("${state.currentProgress.phase}: $action", state, apply(state, action))
            }
        }
    }

    @Test
    fun `test rejects on-target calibration before 800ms and accepts exactly 800ms`() {
        var state = apply(reachTuning(RepairWorkshopProgress()), RepairAction.SetTuning(50f))
        state = apply(state, RepairAction.AdvanceTuningDwell(799L))
        val rejected = apply(state, RepairAction.Test)
        assertEquals(RepairPhase.Tuning, rejected.currentProgress.phase)
        assertEquals(1, rejected.currentProgress.errorCount)
        assertEquals(799L, rejected.currentProgress.stableTuningMillis)
        assertTrue(rejected.completedThemeIds.isEmpty())
        val stable = apply(rejected, RepairAction.AdvanceTuningDwell(1L))
        val tested = apply(stable, RepairAction.Test)
        assertTrue(tested.currentProgress.isComplete)
        assertEquals(1, tested.currentProgress.errorCount)
    }

    @Test
    fun `coarse elapsed updates support stability without a timing deadline`() {
        val initial = apply(reachTuning(RepairWorkshopProgress()), RepairAction.SetTuning(50f))
        val coarse = apply(initial, RepairAction.AdvanceTuningDwell(10_000L))
        assertEquals(800L, coarse.currentProgress.stableTuningMillis)
        assertTrue(apply(coarse, RepairAction.Test).currentProgress.isComplete)
        var accumulated = initial
        for (elapsed in listOf(125L, 275L, 400L)) {
            accumulated = apply(accumulated, RepairAction.AdvanceTuningDwell(elapsed))
        }
        assertEquals(coarse, accumulated)
    }

    @Test
    fun `wrong calibration cannot accumulate dwell or complete any theme`() {
        for ((id, wrongValue) in listOf("radio" to 30f, "lamp" to 50f, "clock" to 70f)) {
            val initial = apply(RepairWorkshopProgress(), RepairAction.SelectTheme(id))
            var state = apply(reachTuning(initial), RepairAction.SetTuning(wrongValue))
            assertFalse(id, state.currentProgress.isTuningOnTarget())
            assertEquals(state, apply(state, RepairAction.AdvanceTuningDwell(10_000L)))
            repeat(2) { state = apply(state, RepairAction.Test) }
            assertEquals(id, RepairPhase.Tuning, state.currentProgress.phase)
            assertEquals(id, 2, state.currentProgress.errorCount)
            assertEquals(id, 0L, state.currentProgress.stableTuningMillis)
            assertTrue(id, state.completedThemeIds.isEmpty())
        }
    }

    @Test
    fun `inclusive target boundaries work for all themes after dwell`() {
        for ((id, bounds) in listOf("radio" to listOf(45f, 55f), "lamp" to listOf(65f, 75f), "clock" to listOf(25f, 35f))) {
            for (value in bounds) {
                val initial = apply(RepairWorkshopProgress(), RepairAction.SelectTheme(id))
                assertTrue("$id at $value", complete(initial, value).currentProgress.isComplete)
            }
        }
    }

    @Test
    fun `moving calibration inside or outside target restarts continuous dwell`() {
        val tuned = apply(reachTuning(RepairWorkshopProgress()), RepairAction.SetTuning(50f))
        val stable = apply(tuned, RepairAction.AdvanceTuningDwell(800L))
        assertEquals(stable, apply(stable, RepairAction.SetTuning(50f)))
        val movedInside = apply(stable, RepairAction.SetTuning(51f))
        assertEquals(0L, movedInside.currentProgress.stableTuningMillis)
        assertFalse(apply(movedInside, RepairAction.Test).currentProgress.isComplete)
        val movedOutside = apply(stable, RepairAction.SetTuning(80f))
        assertEquals(0L, movedOutside.currentProgress.stableTuningMillis)
        assertEquals(movedOutside, apply(movedOutside, RepairAction.AdvanceTuningDwell(800L)))
        val backInside = apply(movedOutside, RepairAction.SetTuning(50f))
        assertFalse(backInside.currentProgress.isCalibrationStable)
    }

    @Test
    fun `pause reset clears dwell while preserving repair and completed themes`() {
        val radioDone = complete(RepairWorkshopProgress(), 50f)
        val lamp = reachTuning(apply(radioDone, RepairAction.SelectTheme("lamp")))
        val stable = apply(apply(lamp, RepairAction.SetTuning(70f)), RepairAction.AdvanceTuningDwell(800L))
        val paused = apply(stable, RepairAction.ResetTuningDwell)
        assertEquals(stable.currentProgress.copy(stableTuningMillis = 0L), paused.currentProgress)
        assertEquals(setOf("radio"), paused.completedThemeIds)
        assertFalse(apply(paused, RepairAction.Test).currentProgress.isComplete)
    }

    @Test
    fun `selection resumes each repair but never transfers dwell between themes`() {
        val radio = apply(apply(reachTuning(RepairWorkshopProgress()), RepairAction.SetTuning(50f)), RepairAction.AdvanceTuningDwell(300L))
        val lamp = apply(apply(radio, RepairAction.SelectOrder(1)), RepairAction.CompleteDiagnosis)
        val back = apply(lamp, RepairAction.SelectTheme("radio"))
        assertEquals(radio.currentProgress.copy(stableTuningMillis = 0L), back.currentProgress)
        val lampAgain = apply(back, RepairAction.SelectTheme("lamp"))
        assertEquals(RepairPhase.PartsSorted, lampAgain.currentProgress.phase)
        assertEquals(65f..75f, lampAgain.currentProgress.targetBand)
        assertTrue(lampAgain.completedThemeIds.isEmpty())
    }

    @Test
    fun `next refuses unfinished workshop while explicit selection remains available`() {
        val tuning = reachTuning(RepairWorkshopProgress())
        assertEquals(tuning, apply(tuning, RepairAction.StartNextOrder))
        val selected = apply(tuning, RepairAction.SelectOrder(1))
        assertEquals("lamp", selected.selectedThemeId)
        assertEquals(RepairPhase.Tuning, selected.progressByTheme.getValue("radio").phase)
    }

    @Test
    fun `invalid selection cannot change or erase saved repairs`() {
        val state = reachTuning(RepairWorkshopProgress())
        for (action in listOf(RepairAction.SelectOrder(-1), RepairAction.SelectOrder(Int.MAX_VALUE),
            RepairAction.SelectTheme("missing"), RepairAction.SelectTheme("radio"))) {
            assertEquals(state, apply(state, action))
        }
    }

    @Test
    fun `reset clears only active run and persists historical completion through restart`() {
        var state = complete(RepairWorkshopProgress(), 50f)
        state = apply(state, RepairAction.SelectTheme("lamp"))
        state = apply(state, RepairAction.CompleteDiagnosis)
        val lampBefore = state.currentProgress
        state = apply(state, RepairAction.SelectTheme("radio"))
        state = apply(state, RepairAction.Reset)
        assertEquals(RepairThemes.radio.freshProgress(0), state.currentProgress)
        assertEquals(lampBefore, state.progressByTheme.getValue("lamp"))
        assertEquals(setOf("radio"), state.completedThemeIds)
        val restored = repairWorkshopFromPreference(state.toPreferenceValue())
        assertEquals(state, restored)
        assertEquals(restored, apply(restored, RepairAction.StartNextOrder))
        val replayed = complete(restored, 50f)
        assertEquals(1, replayed.completedCount())
    }

    @Test
    fun `process restart restores selection values errors and ledger but resets dwell`() {
        val radioDone = complete(RepairWorkshopProgress(), 50f)
        var state = reachTuning(apply(radioDone, RepairAction.SelectTheme("clock")))
        state = apply(apply(state, RepairAction.SetTuning(80f)), RepairAction.Test)
        state = apply(apply(state, RepairAction.SetTuning(30f)), RepairAction.AdvanceTuningDwell(800L))
        val restored = repairWorkshopFromPreference(state.toPreferenceValue())
        assertEquals("clock", restored.selectedThemeId)
        for ((id, saved) in state.progressByTheme) {
            assertEquals(id, saved.copy(stableTuningMillis = 0L), restored.progressByTheme.getValue(id))
        }
        assertEquals(setOf("radio"), restored.completedThemeIds)
        assertEquals(1, restored.currentProgress.errorCount)
        assertFalse(apply(restored, RepairAction.Test).currentProgress.isComplete)
    }

    @Test
    fun `legacy completed and incomplete saves migrate to their theme recipes`() {
        val complete = repairWorkshopFromPreference("0:1")
        assertEquals("radio", complete.selectedThemeId)
        assertTrue(complete.currentProgress.isComplete)
        assertEquals(setOf("radio"), complete.completedThemeIds)
        val pending = repairWorkshopFromPreference("2:0")
        assertEquals("clock", pending.selectedThemeId)
        assertEquals(RepairThemes.clock.freshProgress(2), pending.currentProgress)
        assertTrue(pending.completedThemeIds.isEmpty())
    }

    @Test
    fun `v2 and v3 migration restore durable fields using catalog calibration policy`() {
        for (raw in listOf("v2:1:3:70:45:55:4", "v3:1:3:70:45:55:4:0")) {
            val migrated = repairWorkshopFromPreference(raw)
            assertEquals("lamp", migrated.selectedThemeId)
            assertEquals(RepairPhase.Tuning, migrated.currentProgress.phase)
            assertEquals(70f, migrated.currentProgress.tuningValue)
            assertEquals(65f..75f, migrated.currentProgress.targetBand)
            assertEquals(4, migrated.currentProgress.errorCount)
            assertEquals(800L, migrated.currentProgress.requiredStableMillis)
            assertEquals(0L, migrated.currentProgress.stableTuningMillis)
            assertFalse(apply(migrated, RepairAction.Test).currentProgress.isComplete)
        }
        val completed = repairWorkshopFromPreference("v2:2:4:30:25:35:1")
        assertEquals(setOf("clock"), completed.completedThemeIds)
        assertTrue(completed.currentProgress.isComplete)
    }

    @Test
    fun `single-order v3 codec restores dwell requirement without stale observation`() {
        val original = RepairOrderProgress(orderIndex = 1, phase = RepairPhase.Tuning,
            tuningValue = 70f, targetBand = 65f..75f, errorCount = 3,
            requiredStableMillis = 800L, stableTuningMillis = 800L)
        val restored = repairOrderFromPreference(original.toPreferenceValue(), 3)
        assertEquals(original.copy(stableTuningMillis = 0L), restored)
        assertFalse(reduceRepairOrder(restored, RepairAction.Test, 3).isComplete)
    }

    @Test
    fun `blank garbage and unknown versions cannot fabricate workshop completion`() {
        for (raw in listOf(null, "", "   ", "garbage:1", "v99:0:4:50:45:55:0",
            "workshop-v99|radio|radio", "workshop-v1", "v2:0", "v3:0:4:50:45:55:0:overflow")) {
            assertEquals(raw, RepairWorkshopProgress(), repairWorkshopFromPreference(raw))
        }
    }

    @Test
    fun `damaged records recover independently without clamping a malformed phase to completion`() {
        val raw = "workshop-v1|clock||radio=v2:0:999:50:45:55:0|lamp=v3:1:3:70:65:75:2:800|clock=v2:2:4:30:35:25:0"
        val restored = repairWorkshopFromPreference(raw)
        assertEquals("clock", restored.selectedThemeId)
        assertEquals(RepairThemes.radio.freshProgress(), restored.progressByTheme.getValue("radio"))
        assertEquals(RepairThemes.clock.freshProgress(2), restored.currentProgress)
        assertEquals(RepairPhase.Tuning, restored.progressByTheme.getValue("lamp").phase)
        assertEquals(70f, restored.progressByTheme.getValue("lamp").tuningValue)
        assertEquals(2, restored.progressByTheme.getValue("lamp").errorCount)
        assertTrue(restored.completedThemeIds.isEmpty())
    }

    @Test
    fun `nonfinite and overflow fields in saved records never award completion`() {
        val invalidRecords = listOf(
            "v2:0:4:NaN:45:55:0", "v2:0:4:Infinity:45:55:0", "v2:0:4:-Infinity:45:55:0",
            "v2:0:4:50:NaN:55:0", "v2:0:4:50:45:Infinity:0", "v2:0:4:50:-Infinity:55:0",
            "v2:0:2147483648:50:45:55:0", "v2:0:4:50:45:55:2147483648",
            "v2:0:4:50:45:55:-1", "v3:0:4:50:45:55:0:9223372036854775808",
        )
        for (record in invalidRecords) {
            val restored = repairWorkshopFromPreference("workshop-v1|radio||radio=$record")
            assertEquals(record, RepairThemes.radio.freshProgress(), restored.currentProgress)
            assertEquals(record, 0, restored.completedCount())
        }
    }

    @Test
    fun `legacy migration rejects out of catalog index rather than completing another theme`() {
        for (index in listOf(3, 4, 99, Int.MAX_VALUE)) {
            val restored = repairWorkshopFromPreference("v2:$index:4:30:25:35:0")
            assertEquals("Invalid legacy index $index", RepairWorkshopProgress(), restored)
        }
    }

    @Test
    fun `nonfinite tuning input stays finite and cannot bypass calibration`() {
        val before = RepairThemes.radio.freshProgress().copy(phase = RepairPhase.Tuning, tuningValue = 50f)
        assertEquals(before, reduceRepairOrder(before, RepairAction.SetTuning(Float.NaN), 3))
        for ((input, expected) in listOf(Float.POSITIVE_INFINITY to 100f, Float.NEGATIVE_INFINITY to 0f)) {
            val after = reduceRepairOrder(before, RepairAction.SetTuning(input), 3)
            assertEquals(expected, after.tuningValue)
            assertFalse(reduceRepairOrder(after, RepairAction.Test, 3).isComplete)
        }
        val corrupt = repairOrderFromPreference("v2:0:3:NaN:Infinity:Infinity:0", 3)
        assertEquals(0f, corrupt.tuningValue)
        assertEquals(45f..55f, corrupt.targetBand)
    }

    @Test
    fun `dwell and failure counters saturate without numeric overflow`() {
        var state = apply(reachTuning(RepairWorkshopProgress()), RepairAction.SetTuning(50f))
        for (elapsed in listOf(0L, -1L, Long.MIN_VALUE)) {
            assertEquals(state, apply(state, RepairAction.AdvanceTuningDwell(elapsed)))
        }
        state = apply(state, RepairAction.AdvanceTuningDwell(Long.MAX_VALUE))
        assertEquals(800L, state.currentProgress.stableTuningMillis)
        assertEquals(state, apply(state, RepairAction.AdvanceTuningDwell(Long.MAX_VALUE)))
        assertTrue(apply(state, RepairAction.Test).currentProgress.isComplete)
        val maxErrors = RepairThemes.radio.freshProgress().copy(phase = RepairPhase.Tuning, errorCount = Int.MAX_VALUE)
        val failed = reduceRepairOrder(maxErrors, RepairAction.Test, 3)
        assertEquals(Int.MAX_VALUE, failed.errorCount)
        assertFalse(failed.isComplete)
        assertEquals(RepairPhase.Tuning, failed.phase)
    }

    @Test
    fun `catalog reorder and temporary removal preserve repair identity and history`() {
        val radioDone = complete(RepairWorkshopProgress(), 50f)
        val clockDone = complete(apply(radioDone, RepairAction.SelectTheme("clock")), 30f)
        val reordered = repairWorkshopFromPreference(clockDone.toPreferenceValue(), RepairThemes.all.reversed())
        assertEquals("clock", reordered.selectedThemeId)
        assertEquals(RepairThemes.all.reversed().indexOf(RepairThemes.clock), reordered.currentProgress.orderIndex)
        assertEquals(25f..35f, reordered.currentProgress.targetBand)
        assertEquals(setOf("radio", "clock"), reordered.completedThemeIds)
        val onlyRadio = repairWorkshopFromPreference(clockDone.toPreferenceValue(), listOf(RepairThemes.radio))
        assertEquals("radio", onlyRadio.selectedThemeId)
        assertEquals(1, onlyRadio.completedCount(listOf(RepairThemes.radio)))
        val reintroduced = repairWorkshopFromPreference(onlyRadio.toPreferenceValue())
        assertTrue(reintroduced.progressByTheme.getValue("clock").isComplete)
        assertEquals(setOf("radio", "clock"), reintroduced.completedThemeIds)
    }

    @Test
    fun `fourth theme completes and restores with its own band and dwell without reducer changes`() {
        val fourth = RepairThemes.clock.copy(id = "metronome", title = "Metronome",
            targetBand = 10f..20f, stableDwellMillis = 1_200L)
        val catalog = RepairThemes.all + fourth
        val initial = apply(RepairWorkshopProgress(), RepairAction.SelectTheme("metronome"), catalog)
        assertEquals(10f..20f, initial.currentProgress.targetBand)
        assertEquals(1_200L, initial.currentProgress.requiredStableMillis)
        var tuning = apply(reachTuning(initial, catalog), RepairAction.SetTuning(15f), catalog)
        tuning = apply(tuning, RepairAction.AdvanceTuningDwell(800L), catalog)
        assertFalse(apply(tuning, RepairAction.Test, catalog).currentProgress.isComplete)
        tuning = apply(tuning, RepairAction.AdvanceTuningDwell(400L), catalog)
        val done = apply(tuning, RepairAction.Test, catalog)
        assertTrue(done.currentProgress.isComplete)
        assertEquals(setOf("metronome"), done.completedThemeIds)
        assertEquals(1, done.completedCount(catalog))
        assertFalse(done.isCatalogComplete(catalog))
        val restored = repairWorkshopFromPreference(done.toPreferenceValue(), catalog)
        assertEquals("metronome", restored.selectedThemeId)
        assertTrue(restored.currentProgress.isComplete)
        assertEquals(10f..20f, restored.currentProgress.targetBand)
        assertEquals(1_200L, restored.currentProgress.requiredStableMillis)
    }

    @Test
    fun `empty or duplicate catalogs reject ambiguous persistence identity`() {
        assertThrows(IllegalArgumentException::class.java) {
            reduceRepairWorkshop(RepairWorkshopProgress(), RepairAction.Test, emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            repairWorkshopFromPreference(null, listOf(RepairThemes.radio, RepairThemes.radio))
        }
    }

    @Test
    fun `selectable catalog rejects a recipe without an authored asset binding`() {
        val missingAsset = RepairThemes.radio.copy(id = "missing-asset", asset = null)
        assertThrows(IllegalArgumentException::class.java) {
            RepairThemes.validatePlayableCatalog(RepairThemes.all + missingAsset)
        }
        val boundFourth = RepairThemes.clock.copy(id = "metronome")
        RepairThemes.validatePlayableCatalog(RepairThemes.all + boundFourth)
        assertEquals(RepairThemes.clock.asset, boundFourth.asset)
    }
}
