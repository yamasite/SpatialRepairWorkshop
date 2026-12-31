package com.example.spatialrepairworkshop.content

import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3

/** Five real belongings on the two-tier docket shelf. A delivered slip gains its wax seal. */
internal class HarborOrders private constructor(
    private val rack: Entity,
    private val controller: RepairController,
) : AutoCloseable {
    private data class Item(
        val id: String,
        val owner: Entity,
        val seal: Entity,
        val rest: Vector3,
    )

    private val items = mutableListOf<Item>()
    private val resources = mutableListOf<AutoCloseable>()
    private var selected = ""
    private var delivered = emptySet<String>()
    private var closed = false

    companion object {
        suspend fun load(content: SpatialViewContent, controller: RepairController): HarborOrders {
            val rack = Entity.loadSuspend("asset://harbor/order_shelf.glb")
            val shelf = HarborOrders(rack, controller)
            try {
                rack.pose.position = Vector3(-.585f, .84f, -1.035f)
                rack.pose.quaternion = Quat(Vector3(0f,1f,0f), .34f)
                content.addEntity(rack)
                shelf.bind(content)
                shelf.sync(controller.theme.id, controller.workshop.completedThemeIds)
                return shelf
            } catch (failure: Throwable) {
                shelf.close()
                throw failure
            }
        }
    }

    private fun bind(content: SpatialViewContent) {
        val physics = PhysicsMaterialResource().also { resources += it }
        fun item(id: String, name: String, width: Float, height: Float, depth: Float): Entity {
            val owner = requireNotNull(rack.findEntity("Order$name"))
            val seal = requireNotNull(rack.findEntity("Seal$name"))
            val shape = ShapeResource.createBox(Vector3(width, height, depth)).also { resources += it }
            repairInteraction(owner, shape, physics)
            items += Item(id, owner, seal, owner.pose.position)
            return owner
        }
        val radio = item("radio", "Radio", .115f,.115f,.074f)
        val contact = item("radio_contact", "Contact", .112f,.094f,.074f)
        val reel = item("reel", "Reel", .108f,.094f,.075f)
        val lamp = item("lamp", "Lamp", .106f,.119f,.083f)
        val clock = item("clock", "Clock", .106f,.103f,.078f)
        publishOrderActions(content, radio, contact, reel, lamp, clock, ::selectById)
    }

    fun themeFor(hit: Entity?): String? {
        if (closed || hit == null) return null
        return items.firstOrNull { it.owner.id == hit.id || it.owner.isChild(hit) }?.id
    }

    fun select(hit: Entity?): Boolean = themeFor(hit)?.let(::selectById) ?: false

    private fun selectById(id: String): Boolean {
        if (closed || !controller.isForeground) return false
        if (controller.theme.id != id) return controller.selectTheme(id)
        return controller.progress.isComplete && controller.restart()
    }

    fun sync(selectedId: String, deliveredIds: Set<String>) {
        if (closed || selected == selectedId && delivered == deliveredIds) return
        selected = selectedId
        delivered = deliveredIds.toSet()
        for (item in items) {
            val active = item.id == selectedId
            val sealed = item.id in delivered
            // Pull the current piece to the front lip; the other four stay seated on their tiers.
            item.owner.pose.position = if (active) item.rest + Vector3(0f, 0f, .019f) else item.rest
            item.seal.enabled = sealed
            item.owner.describe(when {
                active && sealed -> "当前委托，已有交付印，完工后再取可重做"
                active -> "当前委托，已从架上向前取出"
                sealed -> "已交付，纸签上有红印"
                else -> "待修，捏取物件接单"
            })
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        if (rack.valid) rack.destroy()
        resources.asReversed().forEach { it.close() }
        resources.clear()
        items.clear()
    }
}
