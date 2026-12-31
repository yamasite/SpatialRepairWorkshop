package com.example.spatialrepairworkshop.content

import android.content.Context
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pico.spatial.core.ecs.AccessibilityComponent
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.ui.foundation.content.setAccessibilityActions
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialRotateGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private const val ORDER_PANEL_ID = "repair-order-panel"

@Composable
fun HomeStage() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val audio = remember { RepairAudio(context.applicationContext) }
    val controller = remember {
        RepairController(context.getSharedPreferences("repair_progress", Context.MODE_PRIVATE), audio,
            trace = { android.util.Log.d("RepairWorkshop", it) })
    }
    DisposableEffect(controller, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) controller.setForeground(false)
            if (event == Lifecycle.Event.ON_RESUME) controller.setForeground(true)
        }
        lifecycle.addObserver(observer)
        controller.setForeground(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        onDispose { lifecycle.removeObserver(observer); audio.close() }
    }
    LaunchedEffect(controller) {
        while (true) { delay(50L); controller.tick() }
    }
    key(controller.theme.id) { RepairStageContent(controller) }
}

@Composable
private fun RepairStageContent(controller: RepairController) {
    val context = LocalContext.current
    var scene by remember { mutableStateOf<RepairScene?>(null) }
    var customer by remember { mutableStateOf<HarborCustomer?>(null) }
    var panel by remember { mutableStateOf<Entity?>(null) }
    DisposableEffect(controller.theme.id) {
        onDispose {
            customer?.close()
            scene?.close()
            panel?.let { if (it.valid) it.destroy() }
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(customer, lifecycle) {
        val actor = customer
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) actor?.setForeground(true)
            if (event == Lifecycle.Event.ON_PAUSE) actor?.setForeground(false)
        }
        lifecycle.addObserver(observer)
        actor?.setForeground(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        onDispose { lifecycle.removeObserver(observer) }
    }
    val progress = controller.progress
    val size = panelSize(640.dp, Dp.Unspecified)
    val physicalLength = LocalPhysicalLengthConverter.current
    val hostWidth = physicalLength.lengthToDp(1.8f, LengthUnit.Meters)
    val hostHeight = physicalLength.lengthToDp(3.2f, LengthUnit.Meters)
    SpatialView(
        modifier = Modifier
            // The native host needs real layout bounds for spatial input and accessibility projection.
            // Attachment panels have independent hosts and do not size this AndroidView.
            // SDK accessibility projects Root-local meter bounds into this host rectangle.
            // The host covers the foot-origin scene and the left-side order panel.
            .requiredSize(width = hostWidth, height = hostHeight)
            .pointerInput(scene) {
                val current = scene ?: return@pointerInput
                detectSpatialTapGesture(context, targetedToEntity = TargetEntity.hit(current.testControl)) { controller.test() }
            }
            .pointerInput(scene, progress.phase) {
                val current = scene ?: return@pointerInput
                detectSpatialTapGesture(context, targetedToEntity = TargetEntity.any { current.probeFor(it) != null }) { tap ->
                    current.probeFor(tap.targetEntity)?.let(controller::probe)
                }
            }
            .pointerInput(scene, progress.phase) {
                val current = scene ?: return@pointerInput
                if (progress.phase in listOf(RepairPhase.PartsSorted, RepairPhase.PartInstalled)) {
                    detectSpatialDragGesture(context,
                        targetedToEntity = TargetEntity.any { current.candidateOf(it) != null },
                        onDragStart = { _, value -> current.startDrag(value.targetEntity) },
                        onDrag = { value -> current.dragPixels(value.dragAmount.x, value.dragAmount.y, value.dragAmount.z) },
                        onDragEnd = { current.endDrag() },
                        onDragCancel = { current.endDrag(cancelled = true) })
                }
            }
            .pointerInput(scene, progress.phase) {
                val current = scene ?: return@pointerInput
                if (progress.phase == RepairPhase.Tuning) {
                    detectSpatialDragGesture(context,
                        targetedToEntity = TargetEntity.any { it.id == current.calibrationControl.id || current.candidateOf(it) == 0 },
                        onDragStart = { _, _ -> controller.beginManipulation() },
                        onDrag = { value -> current.adjustDragPixels(value.dragAmount.x) },
                        onDragEnd = { controller.endManipulation() },
                        onDragCancel = { controller.endManipulation() })
                }
            }
            .pointerInput(scene, progress.phase) {
                val current = scene ?: return@pointerInput
                if (progress.phase == RepairPhase.Tuning) {
                    detectSpatialRotateGesture(context,
                        targetedToEntity = TargetEntity.any { it.id == current.calibrationControl.id || current.candidateOf(it) == 0 },
                        onRotateStart = { controller.beginManipulation() },
                        onRotateEnd = { controller.endManipulation() },
                        onRotateCancel = { controller.endManipulation() },
                        onRotate = { current.rotatePointer(it.rotation, it.targetEntity) })
                }
            },
        attachments = {
            AttachmentPanel(id = ORDER_PANEL_ID, size = size,
                alignment = AttachmentPanelComponent.Alignment.CENTER) {
                RepairOrderPanel(controller, scene)
            }
        },
        initial = { content, attachments ->
            attachments.entity(ORDER_PANEL_ID)?.let { owner ->
                panel = owner
                owner.components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(-.50f, 1.32f, -.95f))
                    quaternion = Quat(Vector3(0f, 1f, 0f), .40f) * Quat(Vector3(1f, 0f, 0f), -.16f)
                }
                owner.components.set(AccessibilityComponent(label = "维修订单面板", value = controller.theme.title).apply { isAccessibilityElement = true })
                content.addEntity(owner)
                content.setAccessibilityActions(entity = owner, semanticId = "repair.order_panel") { }
            }
            try {
                val loaded = RepairScene.load(context, content, controller)
                scene = loaded
                controller.attach(loaded)
                if (controller.theme.id in setOf("radio", "radio_contact", "reel")) {
                    try {
                        customer = HarborCustomer.load(content)
                        customer?.setDelivered(controller.progress.isComplete)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        android.util.Log.e("RepairWorkshop", "Customer could not enter workshop", error)
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { controller.loadingFailed("维修台加载失败：${error.message ?: "资源不可读"}") }
        },
        update = { _, _ ->
            customer?.setDelivered(controller.progress.isComplete)
            panel?.components?.get(AccessibilityComponent::class.java)?.value =
                controller.theme.title + "，" + phaseLabel(controller.progress.phase)
        })
}

private fun phaseLabel(phase: RepairPhase): String = when (phase) {
    RepairPhase.Diagnostic -> "诊断故障"
    RepairPhase.PartsSorted -> "挑选零件"
    RepairPhase.PartInstalled -> "安装零件"
    RepairPhase.Tuning -> "校准与测试"
    RepairPhase.Tested -> "维修完成"
}
