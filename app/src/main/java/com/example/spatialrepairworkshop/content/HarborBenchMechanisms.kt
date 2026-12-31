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

/** The engraved dial and piston use the same load. The crank can freewheel while the line pays out. */
internal class ReelBench(
    val crank: Entity,
    val piston: Entity,
    val dial: Entity,
    private val spool: Entity,
    private val needle: Entity,
    private val thread: List<Entity>,
) {
    private var start = -1L
    private var lastAction: RepairProbe? = null
    private var restAngle = 0f
    private var angle = 0f
    private var spoolAngle = 0f
    private var restSpoolAngle = 0f
    private var settled = false
    private val drumExit = Vector3(-0.048f, 1.030f, -1.077f)

    fun start(probe: RepairProbe, now: Long) {
        restAngle = angle
        restSpoolAngle = spoolAngle
        lastAction = probe
        start = now
        settled = false
    }

    fun stop() {
        start = -1
        lastAction = null
        settled = false
    }

    fun animate(now: Long, state: RepairOrderProgress) {
        if (settled) return
        val t = if (start < 0L) 1f else ((now - start) / 1700f).coerceIn(0f, 1f)
        val winding = lastAction == RepairProbe.FreeSpin
        val pulling = lastAction == RepairProbe.PullLine
        val held = if (pulling) smooth(t / .26f) * (1f - smooth((t - .72f) / .28f)) else 0f
        val slip = if (state.phase.ordinal < RepairPhase.Tuning.ordinal) 1f
            else (1f - state.tuningValue / state.targetBand.start).coerceIn(0f, 1f)
        val fraction = if (state.phase.ordinal < RepairPhase.Tuning.ordinal) .25f
            else (state.tuningValue / 100f).coerceIn(.08f, .98f)
        val load = held * fraction * (1f - slip * .47f * smooth((t - .32f) / .12f))
        angle = restAngle + when {
            winding -> 6f * PI.toFloat() * smooth(t)
            pulling -> 3.1f * smooth(t)
            else -> 0f
        }
        spoolAngle = restSpoolAngle + when {
            winding -> 8f * PI.toFloat() * smooth(t)
            pulling -> 2.8f * (1f - slip) * smooth(t) - 4.2f * slip * smooth((t - .26f) / .42f)
            else -> 0f
        }
        crank.pose.quaternion = Quat(Z, angle)
        spool.pose.quaternion = SPOOL_FRAME * Quat(X, spoolAngle)
        needle.pose.quaternion = Quat(Z, (126f - 252f * load) * DEG)
        val compression = held * (.018f + .010f * fraction)
        val eye = Vector3(.222f - compression, .908f, -1.065f)
        piston.pose.position = Vector3(.272f - compression, .908f, -1.065f)
        val mid = (drumExit + eye) * .5f + Vector3(0f, -.015f * (1f - held), 0f)
        strand(thread[0], drumExit, mid)
        strand(thread[1], mid, eye)
        settled = t >= 1f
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
