package com.example.spatialrepairworkshop.content

import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BlendShapeControllerComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.event.SceneEvents
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.sin

/** Lan stays on the far side of the MR workbench, with her collection bag in reach. */
internal class HarborCustomer private constructor(private val actor: Entity) : AutoCloseable {
    private val face = Driver.bind(actor, "LanFace", "Blink", "Speak", "Smile", "Round", "Inspect", "Nod")
    private val body = Driver.bind(actor, "LanBody", "Contact", "Carry", "Breath")
    private val bag = requireNotNull(actor.findEntity("ClaimBag")?.components?.get(TransformComponent::class.java))
    private var updates: Cancellable? = null
    private var delivered: Boolean? = null
    private var elapsed = 0f
    private var idleTime = 0f
    private var lastFrame = 0L
    private var foreground = true
    private var closed = false
    private var inspecting = false
    private var attention = 0f
    private var speech = floatArrayOf()
    private var speechTime = 0f

    // A single batch touches the mesh only when a visible weight actually changed.
    private class Driver(private val component: BlendShapeControllerComponent, private val indices: List<Int>) {
        private var prior: List<Float>? = null
        fun apply(vararg desired: Float) {
            val next = indices.map { desired[it] }
            if (prior?.let { old -> next.indices.all { abs(next[it] - old[it]) < .002f } } == true) return
            component.setBlendShapeWeights(next)
            prior = next
        }

        companion object {
            fun bind(actor: Entity, nodeName: String, vararg channels: String): Driver {
                fun locate(node: Entity): Driver? {
                    val names = node.components[ModelComponent::class.java]?.mesh?.getBlendShapeNames()?.toList().orEmpty()
                    if (names.size == channels.size && channels.all { it in names }) {
                        val component = node.components[BlendShapeControllerComponent::class.java] ?:
                            BlendShapeControllerComponent().also { node.components.set(it) }
                        return Driver(component, names.map { channels.indexOf(it) })
                    }
                    return node.getChildren().firstNotNullOfOrNull(::locate)
                }
                val node = requireNotNull(actor.findEntity(nodeName)) { "Missing actor node $nodeName" }
                return requireNotNull(locate(node)) { "Missing actor channels for $nodeName" }
            }
        }
    }

    companion object {
        suspend fun load(content: SpatialViewContent): HarborCustomer {
            val actor = Entity.loadSuspend("asset://lan-customer.glb")
            try {
                val pose = requireNotNull(actor.components[TransformComponent::class.java])
                pose.position = Vector3(.56f, 0f, -1.36f)
                pose.quaternion = Quat(Vector3(0f, 1f, 0f), -.46f)
                content.addEntity(actor)
                val customer = HarborCustomer(actor)
                customer.pose()
                customer.updates = content.subscribe(SceneEvents.Update::class.java) { customer.tick() }
                android.util.Log.i("RepairWorkshop", "Lan toon ready: 6 face and 3 body channels")
                return customer
            } catch (error: Throwable) {
                if (actor.valid) actor.destroy()
                throw error
            }
        }
    }

    fun setInspecting(value: Boolean) { inspecting = value }

    /** Only her own commission or reply supplies a normalised 20 Hz voice envelope. */
    fun speak(envelope: FloatArray) {
        speech = envelope
        speechTime = 0f
    }

    fun stopSpeaking() {
        speech = floatArrayOf()
        speechTime = 0f
        if (!closed && actor.valid) pose()
    }

    fun setDelivered(value: Boolean) {
        if (closed || delivered == value) return
        elapsed = if (delivered == null && value) 3f else 0f
        delivered = value
        pose()
    }

    fun setForeground(value: Boolean) {
        if (value == foreground) return
        foreground = value
        lastFrame = 0L
    }

    private fun tick() {
        if (closed || !foreground || !actor.valid) return
        val now = System.nanoTime()
        if (lastFrame != 0L) {
            val delta = ((now - lastFrame) / 1e9f).coerceIn(0f, .08f)
            elapsed += delta
            idleTime += delta
            speechTime += delta
            val target = if (inspecting && delivered != true && !speaking()) 1f else 0f
            attention += (target - attention) * (delta * 3.6f).coerceAtMost(1f)
        }
        lastFrame = now
        pose()
    }

    private fun ease(start: Float, end: Float): Float {
        val t = ((elapsed - start) / (end - start)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun speaking() = speechTime * 20f < speech.size

    private fun mouth(): Float {
        if (!speaking()) return 0f
        val sample = speechTime * 20f
        val i = sample.toInt()
        val a = speech[i]
        return (a + (speech.getOrElse(i + 1) { 0f } - a) * (sample - i)).coerceIn(0f, 1f)
    }

    private fun pose() {
        val pickup = delivered == true
        val reach = ease(.10f, .94f)
        val withdraw = ease(1.10f, 2.03f)
        val contact = reach - withdraw
        val carry = if (pickup) withdraw else 1f - reach
        val breathing = .5f + .5f * sin(idleTime * 1.53f)
        body.apply(contact, carry, breathing)

        // The hand and bag were measured at both authored poses. She releases the
        // handle on contact at shelf height, then lifts just the arm until collection.
        val bagCarry = if (pickup) withdraw else 1f - reach
        bag.position = Vector3(-.14436f - .03538f * bagCarry,
            1.06807f + .11439f * bagCarry, .24008f + .00158f * bagCarry)
        val phase = idleTime % 8.71f
        val t = if (phase < 4.2f) phase - 2.8f else phase - 6.84f
        val blink = when (t) {
            in 0f..0.066f -> t / .066f
            in .066f.. .113f -> 1f
            in .113f.. .24f -> 1f - (t - .113f) / .127f
            else -> 0f
        }
        val jaw = mouth()
        val smile = if (pickup) .58f * ease(1.54f, 2.38f) else .06f
        val nod = if (pickup) ease(1.86f, 2.22f) - ease(2.22f, 2.70f) else .035f * breathing
        face.apply(blink, jaw, smile, jaw * (.23f + .14f * sin(speechTime * 16f)),
            maxOf(attention, .88f * contact), nod)
    }

    override fun close() {
        if (closed) return
        closed = true
        updates?.cancel()
        updates = null
        if (actor.valid) actor.destroy()
    }
}
