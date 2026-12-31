package com.example.spatialrepairworkshop.content

import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ParticleComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.ecs.particle.ParticleBlendingMode
import com.pico.spatial.core.ecs.particle.ParticleMaterialType
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.sin

/** Reuses the three authored effect owners; all resources belong to RepairScene. */
internal class RepairVisualEffects(
    content: SpatialViewContent,
    private val halo: Entity,
    private val completion: Entity,
    private val sparks: Entity,
    resources: MutableList<AutoCloseable>,
    private val mechanicalLoadTest: Boolean = false,
) {
    private val particle = sparks.components[ParticleComponent::class.java]
        ?: error("Missing authored ParticleComponent: repair_fx_sparks")
    private val haloTransform = halo.effectTransform()
    private val completionTransform = completion.effectTransform()
    private val haloScale = haloTransform.scaleVector
    private val completionPosition = completionTransform.position
    private val completionRotation = completionTransform.quaternion
    private val haloMaterial = additiveMaterial(TEAL, resources)
    private val glintMaterial = additiveMaterial(Color4(0.48f, 1f, 0.78f, 1f), resources)
    // Immutable SDK math values are sampled once, rather than allocated in the frame loop.
    private val pulseScales = Array(SAMPLES) { i ->
        haloScale * (1f + 0.035f * sin(i * Math.PI * 2.0 / SAMPLES).toFloat())
    }
    private val expansionScales = Array(SAMPLES) { i -> haloScale * (1f + 0.28f * i / (SAMPLES - 1)) }
    private val risePositions: Array<Vector3>
    private val glintRotations = Array(SAMPLES) { i ->
        completionRotation * Quat(Vector3(0f, 1f, 0f), 0.3f * i / (SAMPLES - 1))
    }
    private var previous: RepairOrderProgress? = null
    private var progress: RepairOrderProgress? = null
    private var completionStarted = -1L
    private var sparkEmitUntil = -1L
    private var sparkVisibleUntil = -1L
    private var emitting = false
    private var hidden = true
    private var closed = false

    init {
        particle.isEmitting = false
        particle.isLoop = true
        particle.isSubSimulationEnabled = false
        particle.mainSimulation.maxParticleCount = 24
        // Keep the authored size, speed range, lifetime, emitter and continuous-loop timing.
        particle.mainSimulation.material.apply {
            materialType = ParticleMaterialType.DEFAULT_UNLIT
            blendingMode = ParticleBlendingMode.ADDITIVE
            baseColor = AMBER
            emissive = AMBER
        }
        replaceEffectMaterials(halo, haloMaterial)
        replaceEffectMaterials(completion, glintMaterial)
        val parent = completion.getParent() ?: error("Missing completion owner scope")
        val view = content.convertPosition(completionPosition, parent, ViewCoordinateSpace.Global)
        val stage = content.convertPosition(view, ViewCoordinateSpace.Global, content.localSpatialCoordinateSpace)
        val raisedView = content.convertPosition(Vector3(stage.x, stage.y + 0.08f, stage.z),
            content.localSpatialCoordinateSpace, ViewCoordinateSpace.Global)
        val raised = content.convertPosition(raisedView, ViewCoordinateSpace.Global, parent)
        risePositions = Array(SAMPLES) { i -> completionPosition + (raised - completionPosition) * (i.toFloat() / (SAMPLES - 1)) }
        halo.enabled = false
        completion.enabled = false
        sparks.enabled = false
    }

    fun render(next: RepairOrderProgress, foreground: Boolean, now: Long) {
        if (closed) return
        val old = previous
        previous = next
        progress = next
        if (!foreground) { hide(); return }
        if (old != null) {
            if (next.phase.ordinal < old.phase.ordinal) cancelTransient()
            val installed = old.phase == RepairPhase.PartInstalled && next.phase == RepairPhase.Tuning
            val failedTest = old.phase == RepairPhase.Tuning && next.phase == RepairPhase.Tuning && next.errorCount > old.errorCount
            val completed = old.phase == RepairPhase.Tuning && next.phase == RepairPhase.Tested
            if (completed) completionStarted = now
            if (!mechanicalLoadTest && (installed || failedTest || completed)) sparkPulse(now)
        }
        haloMaterial.setBaseColor(if (next.phase == RepairPhase.Tuning && !next.isTuningOnTarget()) AMBER else TEAL)
        update(now)
    }

    private fun sparkPulse(now: Long) {
        // Repeated failures during a pulse cannot extend its 200 ms emission window.
        if (now < sparkEmitUntil) return
        sparkEmitUntil = now + 200L
        sparkVisibleUntil = sparkEmitUntil + 400L // Authored maximum lifetime, not a clear operation.
    }

    fun update(now: Long) {
        if (closed) return
        val state = progress ?: return
        hidden = false
        val completionAge = if (completionStarted < 0L) Long.MAX_VALUE else now - completionStarted
        val expanding = completionAge in 0L until 450L
        val guiding = state.phase == RepairPhase.PartsSorted || state.phase == RepairPhase.PartInstalled ||
            (!mechanicalLoadTest && state.phase == RepairPhase.Tuning)
        halo.enabled = guiding || expanding
        if (expanding) {
            haloTransform.scaleVector = expansionScales[sample(completionAge, 450L)]
            haloMaterial.setOpacity(0.7f * (1f - completionAge / 450f))
        } else if (guiding) {
            val index = ((now % 2400L) * SAMPLES / 2400L).toInt()
            haloTransform.scaleVector = pulseScales[index]
            haloMaterial.setOpacity(0.42f + 0.1f * sin(index * Math.PI * 2.0 / SAMPLES).toFloat())
        }
        completion.enabled = completionAge in 0L until 1200L
        if (completion.enabled) {
            val index = sample(completionAge, 1200L)
            completionTransform.position = risePositions[index]
            completionTransform.quaternion = glintRotations[index]
            glintMaterial.setOpacity(0.85f * (1f - completionAge / 1200f))
        }
        if (completionAge >= 1200L) completionStarted = -1L
        val shouldEmit = now < sparkEmitUntil
        if (emitting != shouldEmit) {
            particle.isEmitting = shouldEmit
            emitting = shouldEmit
        }
        sparks.enabled = now < sparkVisibleUntil
    }

    /** Stops births and hides surviving particles; isEmitting=false does not clear them. */
    fun hide() {
        if (closed || hidden) return
        cancelTransient()
        halo.enabled = false
        completion.enabled = false
        sparks.enabled = false
        hidden = true
    }

    private fun cancelTransient() {
        particle.isEmitting = false
        emitting = false
        sparkEmitUntil = -1L
        sparkVisibleUntil = -1L
        completionStarted = -1L
        completionTransform.position = completionPosition
        completionTransform.quaternion = completionRotation
        haloTransform.scaleVector = haloScale
    }

    fun close() {
        if (closed) return
        // The scene destroys both authored and code-owned entities before closing resources.
        hidden = false
        hide()
        closed = true
    }

    private fun sample(age: Long, duration: Long): Int =
        (age * (SAMPLES - 1) / duration).toInt().coerceIn(0, SAMPLES - 1)

    companion object {
        private const val SAMPLES = 96
        private val TEAL = Color4(0.18f, 0.88f, 0.62f, 1f)
        private val AMBER = Color4(1f, 0.58f, 0.12f, 1f)

        fun additiveMaterial(color: Color4, resources: MutableList<AutoCloseable>): UnlitMaterial =
            UnlitMaterial.create(BlendingMode.ADD).also { material ->
                resources += material
                material.setBaseColor(color)
                material.setOpacity(0.5f)
                material.setDepthWrite(false)
                material.setApplyToneMapping(false)
            }

        /** Visit only authored geometry, including group roots, never generated/imported bodies. */
        fun visitAuthored(root: Entity, visit: (Entity) -> Unit) {
            val name = root.getName().lowercase()
            if (name.contains("generated_body") || name.contains("imported") || name.startsWith("generated_")) return
            visit(root)
            root.getChildren().forEach { visitAuthored(it, visit) }
        }

        fun enhanceAuthoredMaterials(scope: Entity) {
            visitAuthored(scope) { owner ->
                val name = owner.getName()
                val finish = when {
                    name in setOf("radio_body", "radio_face", "clock_case_back", "clock_case_arch", "clock_plinth") -> 0.48f to 0.08f
                    name in setOf("lamp_base", "lamp_base_left", "lamp_base_right", "lamp_stem", "lamp_arm", "lamp_shade", "lamp_shade_rim", "lamp_hinge", "clock_dial_bezel", "clock_pendulum_bob") -> 0.29f to 0.65f
                    name in setOf("lamp_contact_left", "lamp_contact_right", "lamp_fuse_cap_left", "lamp_fuse_cap_right", "clock_gear_disc", "clock_gear_hub", "clock_gear_axle") || name.startsWith("clock_gear_tooth_") -> 0.25f to 0.72f
                    else -> null
                }
                if (finish != null) owner.components[ModelComponent::class.java]?.let { model ->
                    for (index in 0 until model.materials.size) {
                        (model.materials[index] as? PhysicallyBasedMaterial)?.apply {
                            // Modify scalar factors on the existing resource: every texture binding survives.
                            setRoughness(finish.first)
                            setMetallic(finish.second)
                        }
                    }
                }
            }
        }

        private fun replaceEffectMaterials(owner: Entity, material: UnlitMaterial) {
            visitAuthored(owner) { entity ->
                entity.components[ModelComponent::class.java]?.let { model ->
                    for (index in 0 until model.materials.size) model.materials[index] = material
                }
            }
        }
    }
}

private fun Entity.effectTransform(): TransformComponent =
    components[TransformComponent::class.java] ?: error("Missing effect transform: ${getName()}")
