package com.example.spatialrepairworkshop.content

import android.content.Context
import android.media.MediaPlayer
import com.pico.spatial.repairworkshop.R
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialRotateGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay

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
    RepairStageContent(controller)
}

@Composable
private fun RepairStageContent(controller: RepairController) {
    val context = LocalContext.current
    var scene by remember { mutableStateOf<RepairScene?>(null) }
    var customer by remember { mutableStateOf<HarborCustomer?>(null) }
    var stage by remember { mutableStateOf<SpatialViewContent?>(null) }
    var orders by remember { mutableStateOf<HarborOrders?>(null) }
    var journal by remember { mutableStateOf<BenchJournal?>(null) }

    LaunchedEffect(stage, controller.theme.id) {
        val content = stage ?: return@LaunchedEffect
        var active: RepairScene? = null
        try {
            active = RepairScene.load(context, content, controller)
            scene = active
            controller.attach(active)
            awaitCancellation()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            controller.loadingFailed("维修台加载失败：" + (error.message ?: "资源不可读"))
        } finally {
            if (scene === active) scene = null
            active?.close()
        }
    }
    LaunchedEffect(stage) {
        val content = stage ?: return@LaunchedEffect
        val rack = HarborOrders.load(content, controller)
        orders = rack
        try { awaitCancellation() } finally { orders = null; rack.close() }
    }
    LaunchedEffect(stage, controller) {
        val content = stage ?: return@LaunchedEffect
        val sheet = BenchJournal.create(content, controller)
        journal = sheet
        try { awaitCancellation() } finally { journal = null; sheet.close() }
    }
    LaunchedEffect(stage) {
        val content = stage ?: return@LaunchedEffect
        val actor = try {
            HarborCustomer.load(content)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            android.util.Log.e("RepairWorkshop", "Customer asset could not be loaded", error)
            return@LaunchedEffect
        }
        customer = actor
        try { awaitCancellation() } finally { customer = null; actor.close() }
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
    // The customer speaks only her own commission. The radio's bulletin comes from the prop.
    val orderId = controller.theme.id
    DisposableEffect(customer, scene, orderId, lifecycle) {
        val actor = customer
        val greeting = when (orderId) {
            "radio", "radio_contact" -> R.raw.lan_radio to LanVoiceCues.radioEnvelope
            "reel" -> R.raw.lan_reel to LanVoiceCues.reelEnvelope
            else -> null
        }
        val player = if (actor != null && scene != null && controller.scene === scene && greeting != null &&
            controller.progress.phase == RepairPhase.Diagnostic && controller.progress.observedProbes.isEmpty())
            MediaPlayer.create(context, greeting.first) else null
        var finished = false
        fun welcome() {
            if (finished || player == null || greeting == null || player.isPlaying) return
            val envelope = greeting.second
            val sample = (player.currentPosition / 50).coerceIn(0, envelope.size)
            actor?.speak(if (sample == 0) envelope else envelope.copyOfRange(sample, envelope.size))
            player.setVolume(.76f, .76f)
            player.start()
        }
        player?.setOnCompletionListener {
            finished = true
            actor?.stopSpeaking()
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) welcome()
            if (event == Lifecycle.Event.ON_PAUSE && player?.isPlaying == true) {
                player.pause()
                actor?.stopSpeaking()
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) welcome()
        onDispose {
            lifecycle.removeObserver(observer)
            player?.release()
            actor?.stopSpeaking()
        }
    }
    val progress = controller.progress
    val physicalLength = LocalPhysicalLengthConverter.current
    val hostWidth = physicalLength.lengthToDp(1.8f, LengthUnit.Meters)
    val hostHeight = physicalLength.lengthToDp(3.2f, LengthUnit.Meters)
    SpatialView(
        modifier = Modifier
            // The host supplies meter-space bounds for tracked input on scene entities.
            .requiredSize(width = hostWidth, height = hostHeight)
            .pointerInput(orders, journal, scene, progress.phase) {
                val rack = orders
                val sheet = journal
                val current = scene
                detectSpatialTapGesture(context, targetedToEntity = TargetEntity.any { entity ->
                    rack?.themeFor(entity) != null || sheet?.owns(entity) == true ||
                        current?.isTestControl(entity) == true || current?.isSocket(entity) == true ||
                        (progress.phase == RepairPhase.PartsSorted && current?.candidateOf(entity) != null)
                }) { tap ->
                    val entity = tap.targetEntity
                    when {
                        rack?.themeFor(entity) != null -> rack.select(entity)
                        sheet?.owns(entity) == true -> sheet.toggleReading()
                        current?.isTestControl(entity) == true -> controller.test()
                        current?.isSocket(entity) == true && progress.phase == RepairPhase.PartInstalled -> current.installCurrent()
                        progress.phase == RepairPhase.PartsSorted -> current?.candidateOf(entity)?.let(controller::pick)
                    }
                }
            }
            .pointerInput(scene, progress.phase) {
                val current = scene ?: return@pointerInput
                detectSpatialTapGesture(context, targetedToEntity = TargetEntity.any { current.probeFor(it) != null }) { tap ->
                    current.probeFor(tap.targetEntity)?.let(controller::probe)
                }
            }
            .pointerInput(scene, progress.canRecordLoad) {
                val current = scene ?: return@pointerInput
                if (controller.theme.id == "reel" && progress.canRecordLoad) {
                    detectSpatialDragGesture(context,
                        targetedToEntity = TargetEntity.any { current.probeFor(it) == RepairProbe.PullLine },
                        onDragStart = { _, _ -> current.startLoadPull() },
                        onDrag = { value -> current.dragLoadPixels(value.dragAmount.x, value.dragAmount.y, value.dragAmount.z) },
                        onDragEnd = { current.endLoadPull() },
                        onDragCancel = { current.endLoadPull(cancelled = true) })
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
        initial = { content, _ -> stage = content },
        update = { _, _ ->
            orders?.sync(controller.theme.id, controller.workshop.completedThemeIds)
            journal?.refresh()
            customer?.setInspecting(controller.progress.observedProbes.isNotEmpty() && !controller.progress.isComplete)
            customer?.setDelivered(controller.progress.isComplete)
        })
}
