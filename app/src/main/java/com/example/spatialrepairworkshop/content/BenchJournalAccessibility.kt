package com.example.spatialrepairworkshop.content

import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.AccessibilityComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.ui.foundation.content.setAccessibilityActions

internal fun publishJournalAccessibility(
    content: SpatialViewContent,
    journal: Entity,
    raised: Boolean,
    toggle: () -> Boolean,
) {
    if (journal.components[AccessibilityComponent::class.java] == null) {
        journal.components.set(AccessibilityComponent(label = "桌边维修工单", value = "领取中").apply {
            isAccessibilityElement = true
        })
    }
    content.setAccessibilityActions(entity = journal, semanticId = "repair.journal") {
        if (raised) onClick(label = "放回桌上") { toggle() }
        else onClick(label = "拿近阅读") { toggle() }
    }
}
