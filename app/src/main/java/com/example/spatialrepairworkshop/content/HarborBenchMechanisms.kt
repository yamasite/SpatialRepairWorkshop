package com.example.spatialrepairworkshop.content

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.sin
import kotlin.math.sqrt

internal val Entity.pose: TransformComponent
    get() = components[TransformComponent::class.java] ?: error("Missing pose on " + getName())

/** The same sampled spring tension drives the line, dial and drum during drawing and replay. */
internal class ReelBench(
    val crank: Entity,
    val grip: Entity,
    val dial: Entity,
    private val piston: Entity,
    private val spool: Entity,
    private val needle: Entity,
    private val slipMarker: Entity,
    private val thread: List<Entity>,
) {
    private var spinStart = -1L
    private var initialCrank = 0f
    private var initialSpool = 0f
    private var crankAngle = 0f
    private var spoolAngle = 0f
    private var previousTime = -1L
    private var previousLoad = -1f
    private var lastMark = false
    private var auditionStarted = -1L
    private var audition = emptyList<Int>()
    private val drumExit = Vector3(-.048f, 1.030f, -1.077f)
    private val restGrip = grip.pose.position

    fun start(probe: RepairProbe, now: Long) {
        if (probe != RepairProbe.FreeSpin) return
        auditionStarted = -1L
        spinStart = now
        initialCrank = crankAngle
        initialSpool = spoolAngle
    }

    fun showRecordedPull(trace: List<Int>, now: Long) {
        val samples = trace.dropLast(1).takeLastWhile { it > 0 }
        if (samples.isEmpty()) return
        audition = listOf(0) + samples + 0
        auditionStarted = now
        spinStart = -1L
    }

    fun stop() {
        spinStart = -1L
        auditionStarted = -1L
        previousTime = -1L
        previousLoad = -1f
    }

    fun animate(now: Long, state: RepairOrderProgress, input: Float, lineSlip: Float, sampling: Boolean) {
        if (sampling || state.phase == RepairPhase.Tested) auditionStarted = -1L
        val auditioning = auditionStarted >= 0L
        var load = input
        var slip = lineSlip
        if (auditioning) {
            // Accessible presets commit atomically. Animate that recorded stroke at the same
            // 105 ms sample interval used by the controller's later acceptance trial.
            val position = (now - auditionStarted).coerceAtLeast(0L) / 105f
            val i = position.toInt()
            if (i >= audition.lastIndex) {
                auditionStarted = -1L
            } else {
                load = (audition[i] + (audition[i + 1] - audition[i]) * (position - i)) / 10f
                slip = reelSlip(load, REEL_WORN_THRESHOLD)
            }
        }
        val working = sampling || auditioning
        val dt = if (previousTime < 0L) 0f else (now - previousTime).coerceIn(0L,80L) / 1000f
        previousTime = now
        val memorized = state.loadTrace.any { it / 10f >= REEL_WORN_THRESHOLD } ||
            (state.phase == RepairPhase.Diagnostic && working && load >= REEL_WORN_THRESHOLD)
        if (previousLoad < 0f || lastMark != memorized) {
            slipMarker.enabled = memorized
            lastMark = memorized
        }
        if (!working && spinStart < 0L && previousLoad == load) return
        val gained = if (previousLoad < 0f) 0f else (load - previousLoad).coerceAtLeast(0f)
        if (working) {
            spinStart = -1L
            // The clutch holds during a light test. Once slipping, the spring draws line
            // against the winding direction. Playback consumes exactly the same load/slip inputs.
            crankAngle += 2.8f * gained
            spoolAngle += 2.8f * gained * (1f - slip) - 7.6f * dt * slip
        } else if (spinStart >= 0L) {
            val t = ((now - spinStart) / 1700f).coerceIn(0f,1f)
            crankAngle = initialCrank + 6f * PI.toFloat() * smooth(t)
            spoolAngle = initialSpool + 8f * PI.toFloat() * smooth(t)
            if (t >= 1f) spinStart = -1L
        }
        previousLoad = load
        crank.pose.quaternion = Quat(Z, crankAngle)
        spool.pose.quaternion = SPOOL_FRAME * Quat(X, spoolAngle)
        // Needle shows sustained tension; the retained thin brass pointer records pre-repair slip onset.
        val tension = load * (1f - slip)
        needle.pose.quaternion = Quat(Z, (126f - 252f * tension) * DEG)
        val stroke = .026f * tension
        val eye = Vector3(.222f - stroke, .908f, -1.065f)
        piston.pose.position = Vector3(.272f - stroke, .908f, -1.065f)
        val handlePosition = restGrip + Vector3(0f,0f,LOAD_TRAVEL * load)
        grip.pose.position = handlePosition
        val midpoint = (drumExit + eye) * .5f + Vector3(0f,-.015f * (1f-load),0f)
        strand(thread[0], drumExit, midpoint)
        strand(thread[1], midpoint, eye)
        strand(thread[2], eye, handlePosition)
    }

    companion object {
        const val LOAD_TRAVEL = .12f
    }

    // Mesh is a unit-height cylinder. Connect the spring eye without scaling its thickness.
    private fun strand(entity: Entity, a: Vector3, b: Vector3) {
        val d = b - a
        val length = sqrt(d.x*d.x + d.y*d.y + d.z*d.z)
        val planar = sqrt(d.z*d.z + d.x*d.x)
        entity.pose.position = (a + b) * .5f
        entity.pose.scaleVector = Vector3(1f, length, 1f)
        entity.pose.quaternion = Quat(Vector3(d.z / planar, 0f, -d.x / planar), acos((d.y / length).coerceIn(-1f,1f)))
    }
}

internal class RadioBench(
    val cover: Entity,
    val dial: Entity,
    private val dialPointer: Entity,
    private val pilot: PhysicallyBasedMaterial,
    private val contactOrder: Boolean,
) {
    private var probe: RepairProbe? = null
    private var start = -1L
    private var settled = false
    private var lastPhase: RepairPhase? = null
    private var lastTuning = Float.NaN
    private val coverRest = cover.pose.position
    private val cursorRest = dialPointer.pose.position

    fun start(action: RepairProbe, now: Long) {
        probe = action
        start = now
        settled = false
    }

    fun stop() { probe = null; start = -1L; settled = false }

    fun animate(now: Long, current: RepairOrderProgress) {
        if (settled && lastPhase == current.phase && lastTuning == current.tuningValue) return
        lastPhase = current.phase
        lastTuning = current.tuningValue
        val t = if (start < 0) 1f else ((now-start)/1550f).coerceIn(0f,1f)
        val press = if (probe == RepairProbe.PressCover)
            smooth(t / .17f) * (1f - smooth((t - .70f) / .25f)) else 0f
        val turn = if (probe == RepairProbe.SweepDial) sin(2.0 * PI * t).toFloat() else 0f
        cover.pose.position = coverRest + Vector3(0f,0f,-.007f*press)
        dial.pose.quaternion = Quat(Z, -.82f*turn)
        val travel = if (!contactOrder && current.phase == RepairPhase.Diagnostic) {
            // The drive sleeve slips as the handle crosses the red station mark.
            (turn - turn.coerceIn(-.62f,.62f)) * 1.7f
        } else turn
        val tuned = if (current.phase.ordinal >= RepairPhase.Tuning.ordinal) current.tuningValue / 100f - .5f else 0f
        dialPointer.pose.position = cursorRest + Vector3(.033f*travel + .075f*tuned,0f,0f)
        val powered = !contactOrder || current.phase.ordinal >= RepairPhase.Tuning.ordinal || press > .4f
        val color = if (powered) Color4(1f,.48f,.075f,1f) else Color4(.11f,.045f,.018f,1f)
        pilot.setBaseColor(color)
        pilot.setEmissiveColor(if (powered) Color4(.85f,.31f,.035f,1f) else Color4(0f,0f,0f,1f))
        settled = t >= 1f
    }
}

private fun smooth(value: Float): Float {
    val x = value.coerceIn(0f,1f)
    return x*x*(3f-2f*x)
}
private val X = Vector3(1f,0f,0f)
private val SPOOL_FRAME = Quat(Vector3(0f,1f,0f), (-PI / 2).toFloat())
private val Z = Vector3(0f,0f,1f)
private const val DEG = (PI / 180.0).toFloat()
