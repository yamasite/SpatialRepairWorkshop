package com.example.spatialrepairworkshop

import com.example.spatialrepairworkshop.content.RepairAction
import com.example.spatialrepairworkshop.content.RepairOrderProgress
import com.example.spatialrepairworkshop.content.RepairPhase
import com.example.spatialrepairworkshop.content.reduceRepairOrder
import com.example.spatialrepairworkshop.content.repairOrderFromPreference
import com.example.spatialrepairworkshop.content.toPreferenceValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    // ---------- Full happy path ----------

    @Test
    fun `full path completes through all five phases in order`() {
        var p = RepairOrderProgress()
        assertEquals(RepairPhase.Diagnostic, p.phase)

        p = reduceRepairOrder(p, RepairAction.CompleteDiagnosis, orderCount = 3)
        assertEquals(RepairPhase.PartsSorted, p.phase)

        p = reduceRepairOrder(p, RepairAction.SortParts, orderCount = 3)
        assertEquals(RepairPhase.PartInstalled, p.phase)

        p = reduceRepairOrder(p, RepairAction.InstallPart, orderCount = 3)
        assertEquals(RepairPhase.Tuning, p.phase)

        // Nudge tuning into band (default band is 45f..55f).
        p = reduceRepairOrder(p, RepairAction.SetTuning(50f), orderCount = 3)
        assertEquals(50f, p.tuningValue)
        assertEquals(RepairPhase.Tuning, p.phase) // SetTuning alone never leaves Tuning.

        p = reduceRepairOrder(p, RepairAction.Test, orderCount = 3)
        assertEquals(RepairPhase.Tested, p.phase)
        assertTrue(p.isComplete)
    }

    @Test
    fun `tuning on boundary is considered on target`() {
        var p = RepairOrderProgress(phase = RepairPhase.Tuning)
        p = reduceRepairOrder(p, RepairAction.SetTuning(45f), orderCount = 1)
        p = reduceRepairOrder(p, RepairAction.Test, orderCount = 1)
        assertEquals(RepairPhase.Tested, p.phase)

        p = RepairOrderProgress(phase = RepairPhase.Tuning)
        p = reduceRepairOrder(p, RepairAction.SetTuning(55f), orderCount = 1)
        p = reduceRepairOrder(p, RepairAction.Test, orderCount = 1)
        assertEquals(RepairPhase.Tested, p.phase)
    }

    // ---------- Skip rejection ----------

    @Test
    fun `cannot skip from Diagnostic straight to Tested`() {
        val before = RepairOrderProgress()
        val after = reduceRepairOrder(before, RepairAction.Test, orderCount = 2)
        assertEquals(before, after)
        assertEquals(RepairPhase.Diagnostic, after.phase)
    }

    @Test
    fun `cannot skip from Diagnostic to Tuning`() {
        val before = RepairOrderProgress()
        val after = reduceRepairOrder(before, RepairAction.InstallPart, orderCount = 1)
        assertEquals(before, after)
    }

    @Test
    fun `tuning updates rejected outside Tuning phase`() {
        val diag = RepairOrderProgress()
        // SetTuning at Diagnostic: state must not change.
        assertEquals(diag, reduceRepairOrder(diag, RepairAction.SetTuning(80f), orderCount = 1))

        // Also rejected after Tested.
        val tested = RepairOrderProgress(phase = RepairPhase.Tested)
        assertEquals(tested, reduceRepairOrder(tested, RepairAction.SetTuning(30f), orderCount = 1))
    }

    @Test
    fun `Test action rejected outside Tuning phase`() {
        val diag = RepairOrderProgress()
        assertEquals(diag, reduceRepairOrder(diag, RepairAction.Test, orderCount = 1))

        val tested = RepairOrderProgress(phase = RepairPhase.Tested)
        assertEquals(tested, reduceRepairOrder(tested, RepairAction.Test, orderCount = 1))
    }

    // ---------- Failed test behaviour ----------

    @Test
    fun `wrong frequency test increments errorCount but does not complete order`() {
        var p = RepairOrderProgress(phase = RepairPhase.Tuning, targetBand = 45f..55f)
        p = reduceRepairOrder(p, RepairAction.SetTuning(10f), orderCount = 1)
        p = reduceRepairOrder(p, RepairAction.Test, orderCount = 1)

        assertEquals(RepairPhase.Tuning, p.phase)
        assertFalse(p.isComplete)
        assertEquals(1, p.errorCount)
    }

    @Test
    fun `multiple wrong tests accumulate errorCount, then a correct test completes`() {
        var p = RepairOrderProgress(phase = RepairPhase.Tuning, targetBand = 45f..55f)
        p = reduceRepairOrder(p, RepairAction.SetTuning(10f), orderCount = 1)
        p = reduceRepairOrder(p, RepairAction.Test, orderCount = 1)
        p = reduceRepairOrder(p, RepairAction.SetTuning(90f), orderCount = 1)
        p = reduceRepairOrder(p, RepairAction.Test, orderCount = 1)

        assertEquals(2, p.errorCount)
        assertEquals(RepairPhase.Tuning, p.phase)

        // Now dial it in.
        p = reduceRepairOrder(p, RepairAction.SetTuning(50f), orderCount = 1)
        p = reduceRepairOrder(p, RepairAction.Test, orderCount = 1)
        assertEquals(RepairPhase.Tested, p.phase)
        assertEquals(2, p.errorCount) // errors preserved on success
    }

    @Test
    fun `tuning value is clamped to zero to 100 even before test`() {
        var p = RepairOrderProgress(phase = RepairPhase.Tuning)
        p = reduceRepairOrder(p, RepairAction.SetTuning(-200f), orderCount = 1)
        assertEquals(0f, p.tuningValue)
        p = reduceRepairOrder(p, RepairAction.SetTuning(10_000f), orderCount = 1)
        assertEquals(100f, p.tuningValue)
    }

    // ---------- Reset ----------

    @Test
    fun `Reset returns order to fresh Diagnostic state`() {
        var p = RepairOrderProgress(
            orderIndex = 1,
            phase = RepairPhase.Tested,
            tuningValue = 70f,
            targetBand = 30f..40f,
            errorCount = 5,
        )
        p = reduceRepairOrder(p, RepairAction.Reset, orderCount = 3)
        assertEquals(RepairOrderProgress(orderIndex = 1), p)
        assertEquals(RepairPhase.Diagnostic, p.phase)
        assertEquals(0, p.errorCount)
        assertEquals(0f, p.tuningValue)
    }

    @Test
    fun `Reset with custom target band uses new band`() {
        val p = reduceRepairOrder(
            RepairOrderProgress(phase = RepairPhase.Tested),
            RepairAction.Reset,
            orderCount = 1,
            newTargetBand = 10f..20f,
        )
        assertEquals(10f..20f, p.targetBand)
    }

    // ---------- StartNextOrder ----------

    @Test
    fun `StartNextOrder advances orderIndex and resets run-local state`() {
        val before = RepairOrderProgress(
            orderIndex = 2,
            phase = RepairPhase.Tested,
            tuningValue = 60f,
            errorCount = 3,
        )
        val after = reduceRepairOrder(before, RepairAction.StartNextOrder, orderCount = 3)
        assertEquals(0, after.orderIndex) // wrap
        assertEquals(RepairPhase.Diagnostic, after.phase)
        assertEquals(0, after.errorCount)
        assertEquals(0f, after.tuningValue)
    }

    @Test
    fun `StartNextOrder preserves unfinished order including errors and tuning`() {
        for (phase in RepairPhase.entries.filter { it != RepairPhase.Tested }) {
            val before = RepairOrderProgress(
                orderIndex = 1,
                phase = phase,
                tuningValue = 72f,
                targetBand = 65f..75f,
                errorCount = 2,
                requiredStableMillis = 800L,
                stableTuningMillis = 300L,
            )
            assertEquals(phase.name, before,
                reduceRepairOrder(before, RepairAction.StartNextOrder, orderCount = 4))
        }
    }

    // ---------- SharedPreferences codec ----------

    @Test
    fun `v2 round trip preserves every field`() {
        val original = RepairOrderProgress(
            orderIndex = 1,
            phase = RepairPhase.Tuning,
            tuningValue = 73.5f,
            targetBand = 40f..50f,
            errorCount = 4,
        )
        val encoded = original.toPreferenceValue()
        val decoded = repairOrderFromPreference(encoded, orderCount = 3)
        assertEquals(original, decoded)
    }

    @Test
    fun `null or blank preference returns fresh default`() {
        assertEquals(RepairOrderProgress(), repairOrderFromPreference(null, 1))
        assertEquals(RepairOrderProgress(), repairOrderFromPreference("", 1))
        assertEquals(RepairOrderProgress(), repairOrderFromPreference("   ", 1))
    }

    @Test
    fun `malformed v2 prefix falls back gracefully`() {
        // Correct v2 prefix, but missing fields → defaults filled in.
        val short = repairOrderFromPreference("v2:0", 1)
        assertEquals(0, short.orderIndex)
        assertEquals(RepairPhase.Diagnostic, short.phase)
        assertEquals(0f, short.tuningValue)
        assertEquals(0, short.errorCount)

        // Non-numeric junk.
        val garbage = repairOrderFromPreference("v2:abc:def:ghi:jkl:mno:pqr", 1)
        assertEquals(RepairOrderProgress(), garbage)
    }

    @Test
    fun `v2 band with min greater than max falls back to default band`() {
        val p = repairOrderFromPreference("v2:0:0:0:99:10:0", 1)
        assertEquals(45f..55f, p.targetBand)
    }

    @Test
    fun `v2 phase ordinal out of range clamps to last phase`() {
        // phase ordinal 999 coerces to the max ordinal (4 → Tested).
        val p = repairOrderFromPreference("v2:0:999:0:45:55:0", 1)
        assertEquals(RepairPhase.Tested, p.phase)
    }

    @Test
    fun `orderIndex outside 0 until orderCount clamps`() {
        val high = repairOrderFromPreference("v2:50:0:0:45:55:0", 2)
        assertEquals(1, high.orderIndex)
        val low = repairOrderFromPreference("v2:-7:0:0:45:55:0", 2)
        assertEquals(0, low.orderIndex)
    }

    @Test
    fun `zero or negative orderCount returns default progress`() {
        assertEquals(RepairOrderProgress(), repairOrderFromPreference("v2:0:0:0:45:55:0", 0))
        assertEquals(RepairOrderProgress(), repairOrderFromPreference("v2:0:0:0:45:55:0", -3))
    }

    // ---------- Legacy v1 migration ----------

    @Test
    fun `legacy v1 completed progress migrates to Tested phase`() {
        val p = repairOrderFromPreference("0:1", orderCount = 3)
        assertEquals(0, p.orderIndex)
        assertEquals(RepairPhase.Tested, p.phase)
        assertEquals(true, p.isComplete)
        // Tuning/band/errorCount are defaults — legacy v1 didn't track them.
        assertEquals(0f, p.tuningValue)
        assertEquals(0, p.errorCount)
    }

    @Test
    fun `legacy v1 not-completed progress migrates to Diagnostic phase`() {
        val p = repairOrderFromPreference("2:0", orderCount = 3)
        assertEquals(2, p.orderIndex)
        assertEquals(RepairPhase.Diagnostic, p.phase)
        assertFalse(p.isComplete)
    }

    @Test
    fun `legacy v1 without second token also migrates to Diagnostic`() {
        val p = repairOrderFromPreference("1", orderCount = 2)
        assertEquals(1, p.orderIndex)
        assertEquals(RepairPhase.Diagnostic, p.phase)
    }

    @Test
    fun `legacy v1 garbage orderIndex falls back to zero`() {
        val p = repairOrderFromPreference("not-a-number:1", 3)
        assertEquals(0, p.orderIndex) // bad orderIndex → 0
        assertEquals(RepairPhase.Tested, p.phase) // second token is "1" → completed
    }

    // ---------- Reducer is idempotent at every legal call ----------

    @Test
    fun `calling the same completing action twice is a no-op`() {
        var p = RepairOrderProgress()
        p = reduceRepairOrder(p, RepairAction.CompleteDiagnosis, 1)
        val again = reduceRepairOrder(p, RepairAction.CompleteDiagnosis, 1)
        assertEquals(p, again)
        assertEquals(RepairPhase.PartsSorted, again.phase)
    }

    @Test
    fun `Test on already Tested phase is a no-op`() {
        val tested = RepairOrderProgress(phase = RepairPhase.Tested, errorCount = 2)
        assertEquals(tested, reduceRepairOrder(tested, RepairAction.Test, 1))
    }
}
