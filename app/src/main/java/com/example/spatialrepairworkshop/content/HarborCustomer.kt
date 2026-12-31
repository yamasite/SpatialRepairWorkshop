package com.example.spatialrepairworkshop.content

import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.event.SceneEvents
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.cos
import kotlin.math.sin

/** Lan leaves her collection bag at the right rear of the repair bench and takes it on delivery. */
internal class HarborCustomer private constructor(private val actor: Entity) : AutoCloseable {
    private val head = joint("Head")
    private val bagArm = joint("BagArm")
    private val otherArm = joint("FreeArm")
    private val bag = joint("ClaimBag")
    private val pitch = Vector3(1f, 0f, 0f)
    private val roll = Vector3(0f, 0f, 1f)
    private val yaw = Vector3(0f, 1f, 0f)
    private var updates: Cancellable? = null
    private var delivered: Boolean? = null
    private var elapsed = 0f
    private var lastFrame = 0L
    private var foreground = true
    private var closed = false

    private fun joint(name: String): TransformComponent {
        val node = requireNotNull(actor.findEntity(name)) { "Lan is missing the $name node" }
        return requireNotNull(node.components[TransformComponent::class.java])
    }

    companion object {
        suspend fun load(content: SpatialViewContent): HarborCustomer {
            val actor = Entity.loadSuspend("asset://lan-customer.glb")
            try {
                val customer = HarborCustomer(actor)
                val pose = requireNotNull(actor.components[TransformComponent::class.java])
                pose.setPosition(Vector3(.56f, 0f, -1.36f))
                pose.quaternion = Quat(customer.yaw, -.62f)
                customer.pose()
                content.addEntity(actor)
                customer.updates = content.subscribe(SceneEvents.Update::class.java) { customer.tick() }
                return customer
            } catch (failure: Throwable) {
                if (actor.valid) actor.destroy()
                throw failure
            }
        }
    }

    fun setDelivered(value: Boolean) {
        if (closed || value == delivered) return
        // Restoring a delivered order should open on the held bag instead of replaying a handover.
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
        if (lastFrame != 0L) elapsed += ((now - lastFrame) / 1e9f).coerceIn(0f, .08f)
        lastFrame = now
        pose()
    }

    private fun ease(start: Float, end: Float): Float {
        val t = ((elapsed - start) / (end - start)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun pose() {
        val pickup = delivered == true
        val reach = if (pickup) ease(0f, .72f) else ease(.16f, .97f)
        val withdraw = if (pickup) ease(.98f, 1.94f) else ease(1.17f, 1.94f)
        val heldAngle = -.12f
        val contactAngle = .32f
        val restAngle = -.19f
        val start = if (pickup) restAngle else heldAngle
        val finish = if (pickup) heldAngle else restAngle
        val armAngle = start + (contactAngle - start) * reach + (finish - contactAngle) * withdraw
        val bagAngle = if (pickup) contactAngle + (heldAngle - contactAngle) * withdraw
            else heldAngle + (contactAngle - heldAngle) * reach

        bagArm.quaternion = Quat(pitch, armAngle)
        val breathing = sin(elapsed * 1.65f)
        otherArm.quaternion = Quat(roll, -.16f) * Quat(pitch, 1.04f - .10f * (reach - withdraw) + .014f * breathing)
        val nod = if (pickup) .12f * (ease(1.94f, 2.28f) - ease(2.28f, 2.77f)) else 0f
        head.quaternion = Quat(yaw, -.10f * (reach - withdraw) + .016f * sin(elapsed * .85f)) *
            Quat(pitch, .15f * (reach - withdraw) + nod + .012f * breathing)

        // The bag stays upright under gravity. Use the same forearm pivot and grip offset
        // as the rig. Once it is resting on the table it stays there while her hand lifts away.
        val gripY = .079f
        val gripZ = .244f
        bag.position = Vector3(-.17f,
            1.066f + gripY * cos(bagAngle) - gripZ * sin(bagAngle),
            .066f + gripY * sin(bagAngle) + gripZ * cos(bagAngle))
    }

    override fun close() {
        if (closed) return
        closed = true
        updates?.cancel()
        updates = null
        if (actor.valid) actor.destroy()
    }
}
