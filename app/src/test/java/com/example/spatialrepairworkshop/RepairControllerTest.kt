package com.example.spatialrepairworkshop

import android.content.SharedPreferences
import com.example.spatialrepairworkshop.content.RepairAudioOutput
import com.example.spatialrepairworkshop.content.RepairController
import com.example.spatialrepairworkshop.content.RepairOrderProgress
import com.example.spatialrepairworkshop.content.RepairProbe
import com.example.spatialrepairworkshop.content.RepairPhase
import com.example.spatialrepairworkshop.content.RepairSceneOutput
import org.junit.Assert.*
import org.junit.Test

class RepairControllerTest {
    private class Clock { var now = 0L }
    private class Audio : RepairAudioOutput {
        var stops = 0
        var pauses = 0
        val deliveries = mutableListOf<String>()
        override fun signal(theme: String, ready: Boolean, value: Float) {}
        override fun failure() {}
        override fun success() {}
        override fun deliver(themeId: String) { deliveries += themeId }
        override fun stopSignal() { stops++ }
        override fun pause() { pauses++ }
    }
    private class Scene : RepairSceneOutput {
        override fun render(progress: RepairOrderProgress) {}
        override fun animate(now: Long) {}
    }
    private fun advance(controller: RepairController, clock: Clock, millis: Long) {
        repeat((millis / 50).toInt()) { clock.now += 50; controller.tick() }
    }
    private fun stableController(clock: Clock, audio: Audio): RepairController {
        val controller = RepairController(Preferences(), audio, clock = { clock.now })
        controller.attach(Scene())
        controller.theme.probes.forEach { assertTrue(controller.probe(it)) }
        assertTrue(controller.test())
        assertTrue(controller.pick(0))
        assertTrue(controller.place(0, true))
        assertTrue(controller.adjust(50f))
        advance(controller, clock, 800)
        assertTrue(controller.progress.isCalibrationStable)
        return controller
    }

    @Test fun radioBulletinPlaysOnceOnSuccessfulHandover() {
        val audio = Audio()
        val controller = stableController(Clock(), audio)
        assertTrue(audio.deliveries.isEmpty())
        assertTrue(controller.test())
        assertTrue(controller.progress.isComplete)
        controller.test()
        controller.setForeground(false)
        controller.setForeground(true)
        assertEquals(listOf("radio"), audio.deliveries)
    }

    @Test
    fun `applied transform with unchanged tuning resets dwell before an immediate test`() {
        val clock = Clock()
        val controller = stableController(clock, Audio())
        assertTrue(controller.adjustAfterAppliedTransform(50f))
        assertEquals(0L, controller.progress.stableTuningMillis)
        controller.test()
        assertEquals(RepairPhase.Tuning, controller.progress.phase)
        assertEquals(1, controller.progress.errorCount)
        advance(controller, clock, 800)
        controller.test()
        assertTrue(controller.progress.isComplete)
    }

    @Test
    fun `late obsolete scene cleanup cannot stop replacement audio`() {
        val audio = Audio()
        val controller = RepairController(Preferences(), audio, clock = { 0L })
        val old = Scene()
        val replacement = Scene()
        controller.attach(old)
        controller.attach(replacement)
        controller.detach(old)
        assertSame(replacement, controller.scene)
        assertEquals(0, audio.stops)
        controller.detach(replacement)
        controller.detach(replacement)
        assertNull(controller.scene)
        assertEquals(1, audio.stops)
    }

    @Test
    fun `paused time cannot satisfy calibration dwell after resume`() {
        val clock = Clock()
        val audio = Audio()
        val controller = stableController(clock, audio)
        controller.setForeground(false)
        advance(controller, clock, 1_000)
        assertEquals(0L, controller.progress.stableTuningMillis)
        assertEquals(1, audio.pauses)
        controller.setForeground(true)
        controller.test()
        assertEquals(RepairPhase.Tuning, controller.progress.phase)
        assertEquals(0L, controller.progress.stableTuningMillis)
    }

    @Test
    fun `shared radio probes distinguish faults and wrong parts give counterevidence`() {
        val clock = Clock()
        val c = RepairController(Preferences(), Audio(), clock = { clock.now })
        val observations = mutableListOf<String>()
        for (id in listOf("radio", "radio_contact")) {
            c.selectTheme(id)
            c.attach(Scene())
            c.test()
            assertEquals(RepairPhase.Diagnostic, c.progress.phase)
            assertFalse(c.probe(RepairProbe.FreeSpin))
            assertTrue(c.probe(RepairProbe.PressCover))
            observations.add(c.feedback)
            assertTrue(c.probe(RepairProbe.SweepDial))
            c.test()
            c.pick(1)
            assertEquals(RepairPhase.PartsSorted, c.progress.phase)
            assertEquals(c.theme.wrongPartEvidence.first(), c.feedback)
            assertEquals(1, c.progress.errorCount)
        }
        assertNotEquals(observations[0], observations[1])
    }

    @Test
    fun `reel handoff and replay keep delivery history across relaunch`() {
        val prefs = Preferences()
        val clock = Clock()
        val c = RepairController(prefs, Audio(), clock = { clock.now })
        c.selectTheme("reel")
        c.attach(Scene())
        c.probe(RepairProbe.FreeSpin)
        assertTrue(c.beginPull())
        c.samplePull(.8f)
        c.cancelPull()
        assertTrue(c.progress.loadTrace.isEmpty())
        assertTrue(c.pullPreset(false))
        assertTrue(c.pullPreset(true))
        c.test()
        c.pick(0)
        c.place(0, true)
        c.adjust(60f)
        advance(c, clock, 800)
        c.test()
        assertEquals(RepairPhase.Tuning, c.progress.phase)
        assertTrue(c.probe(RepairProbe.PullLine))
        assertFalse(c.progress.isComplete)
        advance(c, clock, 300)
        assertFalse(c.adjust(75f))
        c.setForeground(false)
        assertFalse(c.replayRunning)
        assertEquals(0, c.progress.replayIndex)
        c.setForeground(true)
        assertTrue(c.replayLoad())
        advance(c, clock, 5000)
        assertTrue(c.progress.isComplete)
        assertEquals(setOf("reel"), c.workshop.completedThemeIds)
        val relaunched = RepairController(prefs, Audio(), clock = { clock.now })
        relaunched.attach(Scene())
        assertTrue(relaunched.progress.isComplete)
        relaunched.restart()
        assertEquals(setOf("reel"), relaunched.workshop.completedThemeIds)
        assertTrue(relaunched.progress.observedProbes.isEmpty())
    }

    /** In-memory implementation of the Android persistence interface; no Android clock/native calls. */
    private class Preferences : SharedPreferences {
        private val values = mutableMapOf<String, Any?>()
        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = values[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit(): SharedPreferences.Editor = Editor()
        private inner class Editor : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var clearAll = false
            private fun put(key: String?, value: Any?): SharedPreferences.Editor {
                if (key != null) pending[key] = value
                return this
            }
            override fun putString(key: String?, value: String?) = put(key, value)
            override fun putStringSet(key: String?, values: MutableSet<String>?) = put(key, values)
            override fun putInt(key: String?, value: Int) = put(key, value)
            override fun putLong(key: String?, value: Long) = put(key, value)
            override fun putFloat(key: String?, value: Float) = put(key, value)
            override fun putBoolean(key: String?, value: Boolean) = put(key, value)
            override fun remove(key: String?) = put(key, null)
            override fun clear(): SharedPreferences.Editor { clearAll = true; return this }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clearAll) values.clear()
                pending.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
                pending.clear()
            }
        }
    }
}
