package com.example.spatialrepairworkshop.content

import androidx.compose.ui.semantics.CustomAccessibilityAction
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.AccessibilityComponent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.ui.foundation.content.setAccessibilityActions

/** A single public semantic contract for the currently loaded repair scene. */
internal fun publishRepairAccessibility(
    content: SpatialViewContent,
    controller: RepairController,
    scene: RepairScene,
    current: RepairOrderProgress,
    correct: Entity,
    wrongA: Entity,
    wrongB: Entity,
    slot: Entity,
    testControl: Entity,
    calibrationControl: Entity,
    gauge: Entity,
    preview: Entity,
    item: Entity,
) {
    correct.components.set(AccessibilityComponent(label = controller.theme.partLabel, value = "等待维修").apply { isAccessibilityElement = true })
    wrongA.components.set(AccessibilityComponent(label = controller.theme.wrongPartLabels[0], value = "等待维修").apply { isAccessibilityElement = true })
    wrongB.components.set(AccessibilityComponent(label = controller.theme.wrongPartLabels[1], value = "等待维修").apply { isAccessibilityElement = true })
    slot.components.set(AccessibilityComponent(label = "维修插槽", value = "等待维修").apply { isAccessibilityElement = true })
    testControl.components.set(AccessibilityComponent(label = "诊断与测试按钮", value = "等待维修").apply { isAccessibilityElement = true })
    calibrationControl.components.set(AccessibilityComponent(label = "校准控件", value = "等待维修").apply { isAccessibilityElement = true })
    gauge.components.set(AccessibilityComponent(label = "校准仪表", value = "等待维修").apply { isAccessibilityElement = true })
    preview.components.set(AccessibilityComponent(label = "安装吸附预览", value = "等待维修").apply { isAccessibilityElement = true })
    item.components.set(AccessibilityComponent(label = "维修物品", value = "等待维修").apply { isAccessibilityElement = true })

        content.setAccessibilityActions(entity = correct, semanticId = "repair.part.correct") {
            if (current.phase == RepairPhase.PartsSorted) onClick(label = "挑选零件") { controller.pick(0) }
            if (current.phase in listOf(RepairPhase.PartsSorted, RepairPhase.PartInstalled)) {
                move { scene.placed(0) }
                if (current.phase == RepairPhase.PartInstalled) customActions = listOf(CustomAccessibilityAction("装入当前插槽") { scene.installCurrent() })
            }
            if (current.phase == RepairPhase.Tuning) {
                if (controller.theme.asset?.mechanism != RepairMechanism.Lamp) rotate { rotation -> scene.rotationChanged(correct, rotation) }
                if (controller.theme.asset?.mechanism != RepairMechanism.Reel) customActions = listOf(CustomAccessibilityAction("向目标调整一步") { scene.adjustTowardTarget() })
            }
        }
        content.setAccessibilityActions(entity = wrongA, semanticId = "repair.part.wrong_a") {
            if (current.phase == RepairPhase.PartsSorted) onClick(label = "挑选零件") { controller.pick(1) }
            if (current.phase in listOf(RepairPhase.PartsSorted, RepairPhase.PartInstalled)) move { scene.placed(1) }
        }
        content.setAccessibilityActions(entity = wrongB, semanticId = "repair.part.wrong_b") {
            if (current.phase == RepairPhase.PartsSorted) onClick(label = "挑选零件") { controller.pick(2) }
            if (current.phase in listOf(RepairPhase.PartsSorted, RepairPhase.PartInstalled)) move { scene.placed(2) }
        }
        content.setAccessibilityActions(entity = slot, semanticId = "repair.socket") {
            if (current.phase == RepairPhase.PartInstalled) {
                customActions = listOf(CustomAccessibilityAction("安装当前正确零件") { scene.installCurrent() })
            }
        }
        content.setAccessibilityActions(entity = testControl, semanticId = "repair.test") {
            if (current.phase in listOf(RepairPhase.Diagnostic, RepairPhase.Tuning)) {
                onClick(label = "诊断或测试") { controller.test() }
            }
        }
        content.setAccessibilityActions(entity = calibrationControl, semanticId = "repair.calibration") {
            if (current.phase == RepairPhase.Tuning) {
                rotate { rotation -> scene.rotationChanged(calibrationControl, rotation) }
                customActions = listOfNotNull(
                    if (controller.theme.asset?.mechanism == RepairMechanism.Reel) null else
                        CustomAccessibilityAction("向目标调整一步") { scene.adjustTowardTarget() },
                    CustomAccessibilityAction("增加校准值") { controller.adjust(controller.progress.tuningValue + 5f) },
                    CustomAccessibilityAction("减少校准值") { controller.adjust(controller.progress.tuningValue - 5f) })
            }
        }
        content.setAccessibilityActions(entity = gauge, semanticId = "repair.gauge") { }
        content.setAccessibilityActions(entity = preview, semanticId = "repair.snap_preview") { }
        content.setAccessibilityActions(entity = item, semanticId = "repair.item") { }
    
}

internal fun publishProbeAccessibility(content: SpatialViewContent, controller: RepairController, scene: RepairScene) {
    val progress = controller.progress
    scene.probeTargets.forEach { (probe, entity) ->
        entity.components.set(AccessibilityComponent(label = probe.label,
            value = if (probe in progress.observedProbes) "已检查" else "待检查").apply { isAccessibilityElement = true })
        when (probe) {
            RepairProbe.PressCover -> content.setAccessibilityActions(entity = entity, semanticId = "repair.probe.cover") {
                if (progress.phase == RepairPhase.Diagnostic) onClick(label = "压住后盖") { controller.probe(probe) }
            }
            RepairProbe.SweepDial -> content.setAccessibilityActions(entity = entity, semanticId = "repair.probe.dial") {
                if (progress.phase == RepairPhase.Diagnostic) onClick(label = "转动调谐钮") { controller.probe(probe) }
            }
            RepairProbe.FreeSpin -> content.setAccessibilityActions(entity = entity, semanticId = "repair.probe.handle") {
                if (progress.phase == RepairPhase.Diagnostic) onClick(label = "空摇手柄") { controller.probe(probe) }
            }
            RepairProbe.PullLine -> content.setAccessibilityActions(entity = entity, semanticId = "repair.probe.load") {
                if (progress.canRecordLoad) {
                    onClick(label = "挂载拉线") { controller.probe(probe) }
                    customActions = listOf(
                        CustomAccessibilityAction("记录轻拉") { controller.pullPreset(false) },
                        CustomAccessibilityAction("记录重拉") { controller.pullPreset(true) })
                } else if (progress.phase == RepairPhase.Tuning) {
                    onClick(label = "重放试拉") { controller.replayLoad() }
                }
            }
        }
    }
}

internal fun repairInteraction(entity: Entity, shape: ShapeResource, physics: PhysicsMaterialResource) {
    entity.components.set(CollisionComponent(collisionShape = listOf(shape), physicsMaterial = physics))
    entity.components.set(InteractableComponent())
    entity.components.set(HoverEffectComponent())
}

internal fun Entity.describe(value: String) {
    components[AccessibilityComponent::class.java]?.value = value
}
