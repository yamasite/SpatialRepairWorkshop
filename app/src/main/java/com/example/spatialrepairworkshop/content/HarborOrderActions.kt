package com.example.spatialrepairworkshop.content

import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.AccessibilityComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.ui.foundation.content.setAccessibilityActions

internal fun publishOrderActions(
    content: SpatialViewContent,
    radio: Entity,
    contact: Entity,
    reel: Entity,
    lamp: Entity,
    clock: Entity,
    selectById: (String) -> Boolean,
) {
    radio.components.set(AccessibilityComponent(label = "红线那一台，带天线的收音机", value = "待接单").apply { isAccessibilityElement = true })
    contact.components.set(AccessibilityComponent(label = "松手就静音，露出电池的收音机", value = "待接单").apply { isAccessibilityElement = true })
    reel.components.set(AccessibilityComponent(label = "吃力才打滑，卷线器", value = "待接单").apply { isAccessibilityElement = true })
    lamp.components.set(AccessibilityComponent(label = "暖灯重亮，弯臂台灯", value = "待接单").apply { isAccessibilityElement = true })
    clock.components.set(AccessibilityComponent(label = "滴答归时，圆面座钟", value = "待接单").apply { isAccessibilityElement = true })
    // Keep literal identities for CLI inventory and screen-reader invocation on each prop.
    content.setAccessibilityActions(entity = radio, semanticId = "repair.order.radio") {
        onClick(label = "接下或重做调台委托") { selectById("radio") }
    }
    content.setAccessibilityActions(entity = contact, semanticId = "repair.order.radio_contact") {
        onClick(label = "接下或重做供电委托") { selectById("radio_contact") }
    }
    content.setAccessibilityActions(entity = reel, semanticId = "repair.order.reel") {
        onClick(label = "接下或重做卷线器委托") { selectById("reel") }
    }
    content.setAccessibilityActions(entity = lamp, semanticId = "repair.order.lamp") {
        onClick(label = "接下或重做台灯委托") { selectById("lamp") }
    }
    content.setAccessibilityActions(entity = clock, semanticId = "repair.order.clock") {
        onClick(label = "接下或重做座钟委托") { selectById("clock") }
    }
}
