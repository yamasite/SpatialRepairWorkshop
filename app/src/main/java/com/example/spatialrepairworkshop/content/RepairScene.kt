package com.example.spatialrepairworkshop.content

import android.content.Context
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelFormat
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.event.SceneEvents
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.geometry.AxisRanges
import com.pico.spatial.ui.foundation.geometry.Rotation3D
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class RepairScene private constructor(
    private val content: SpatialViewContent,
    private val controller: RepairController,
    private val asset: RepairThemeAsset,
) : RepairSceneOutput, AutoCloseable {
    private var bundle: AssetBundle? = null
    private var root: Entity? = null
    private val ownedEntities = mutableListOf<Entity>()
    private val ownedResources = mutableListOf<AutoCloseable>()
    private var closed = false
    private lateinit var correct: Entity
    private lateinit var slot: Entity
    private lateinit var item: Entity
    private lateinit var wrongA: Entity
    private lateinit var wrongB: Entity
    lateinit var testControl: Entity
        private set
    lateinit var calibrationControl: Entity
        private set
    private lateinit var preview: Entity
    private lateinit var gauge: Entity
    private var pointer: Entity? = null
    private var reel: ReelBench? = null
    private var pullTravel = 0f
    private var dragPulling = false
    private var releasedByHand = -1
    private var radio: RadioBench? = null
    private var seenProbe = controller.probeSequence
    private val mutableProbeTargets = mutableMapOf<RepairProbe, Entity>()
    val probeTargets: Map<RepairProbe, Entity> get() = mutableProbeTargets

    fun isTestControl(hit: Entity?) = !closed && hit != null && (testControl.id == hit.id || testControl.isChild(hit))
    fun isSocket(hit: Entity?) = !closed && hit != null && (slot.id == hit.id || slot.isChild(hit))

    fun probeFor(entity: Entity?): RepairProbe? {
        if (closed || entity == null) return null
        return probeTargets.entries.firstOrNull { (_, owner) ->
            entity.id == owner.id || owner.isChild(entity)
        }?.key
    }
    private lateinit var previewMaterial: UnlitMaterial
    private val homes = mutableMapOf<Entity, Vector3>()
    private var correctRotation: Quat? = null
    private var visualLight: Entity? = null
    private var visualHand: Entity? = null
    private var handRotation: Quat? = null
    private var phase: RepairPhase? = null
    private var lastValue = Float.NaN
    private var current = RepairOrderProgress()
    private var dragCandidate: Int? = null
    private var clockAngle = 0f
    private var animationTick = 0L
    private var updates: Cancellable? = null
    private var effects: RepairVisualEffects? = null
    private val bulbMaterials = mutableListOf<PhysicallyBasedMaterial>()
    private val bulbEmissions = mutableListOf<Color4>()
    private var bulbLight: PointLightComponent? = null

    val candidates get() = listOf(correct, wrongA, wrongB)
    fun candidateOf(entity: Entity?): Int? {
        if (closed) return null
        return candidates.indexOfFirst { target ->
            entity != null && (entity.id == target.id || target.isChild(entity))
        }.takeIf { it >= 0 }
    }

    companion object {
        suspend fun load(context: Context, content: SpatialViewContent, controller: RepairController): RepairScene {
            val scene = RepairScene(content, controller, controller.theme.asset ?: error("Missing repair asset binding"))
            try { scene.initialize(context); return scene }
            catch (error: Throwable) { scene.close(); throw error }
        }
    }

    private suspend fun initialize(context: Context) {
        val manifest = withContext(Dispatchers.IO) {
            context.assets.open("${asset.bundle}.scenes.json").bufferedReader().use { JSONObject(it.readText()) }
        }
        val scenes = manifest.getJSONArray("scenes")
        require(scenes.length() == 1) { "Theme handoff must select exactly one scene" }
        val records = scenes.getJSONObject(0).getJSONArray("entities")
        // Prove the complete top-level manifest scope before resolving names. No basename fallback.
        val topNames = (0 until records.length()).map { records.getJSONObject(it) }
            .filter { it.optString("parentPath") == "Root" }.map { it.getString("name") }
        require(topNames.isNotEmpty() && topNames.distinct().size == topNames.size) { "Unresolved scene scope" }
        bundle = withContext(Dispatchers.IO) { AssetBundle.load("asset://${asset.bundle}.bundle") }
        val loaded = Entity.loadSuspend(asset.scene, bundle!!)
        root = loaded
        val possibleScopes = listOf(loaded) + loaded.getChildren().toList()
        val scope = possibleScopes.singleOrNull { candidate ->
            candidate.getChildren().map { it.getName() }.sorted() == topNames.sorted()
        } ?: error("Runtime hierarchy does not match the Editor handoff")
        fun resolve(name: String): Entity = scope.getChildren().singleOrNull { it.getName() == name }
            ?: error("Missing or ambiguous authored entity: $name")
        content.addEntity(loaded)
        when (asset.mechanism) {
            RepairMechanism.Reel -> {
                // Keep the authored wooden table and effects. Its clock belongs to the clock order.
                scope.getChildren().filter { it.getName().startsWith("clock_") }.forEach { it.enabled = false }
                makeReel(context, scope)
            }
            RepairMechanism.Radio -> {
                item = resolve(asset.item)
                val contact = controller.theme.id == "radio_contact"
                if (contact) {
                    correct = harborModel(context, asset.part, scope, Vector3(0f, 0f, 0f))
                } else {
                    correct = resolve(asset.part)
                    slot = resolve(asset.slot)
                }
                makeRadio(scope, contact)
                if (contact) {
                    val knob = resolve("radio_tuning_knob")
                    val tuningSocket = resolve("radio_slot")
                    knob.pose.position = tuningSocket.pose.position
                }
            }
            else -> {
                correct = resolve(asset.part)
                slot = resolve(asset.slot)
                item = resolve(asset.item)
            }
        }
        visualLight = asset.light?.let(::resolve)
        visualHand = asset.hand?.let(::resolve)
        handRotation = visualHand?.transform()?.quaternion
        // The guide follows the active order's actual socket (including runtime service tools).
        val halo = resolve("repair_fx_halo")
        val sparks = resolve("repair_fx_sparks")
        if (reel != null || controller.theme.id == "radio_contact") {
            val at = toStage(slot)
            halo.pose.position = fromStage(at + Vector3(0f, 0f, .016f), halo)
            sparks.pose.position = fromStage(at, sparks)
        }
        effects = RepairVisualEffects(content, halo,
            resolve("repair_fx_completion"), sparks, ownedResources, mechanicalLoadTest = reel != null)
        RepairVisualEffects.enhanceAuthoredMaterials(scope)
        val workbenchTexture = withContext(Dispatchers.IO) {
            TextureResource.load("workbench-walnut.png").also { ownedResources += it }
        }
        val workbenchMaterial = pbrMaterial(Color4(1f, 1f, 1f, 1f), 0.68f, 0f).apply {
            setBaseColorTexture(workbenchTexture)
        }
        RepairVisualEffects.visitAuthored(resolve("repair_workbench_top")) { owner ->
            owner.components[ModelComponent::class.java]?.let { model ->
                for (index in 0 until model.materials.size) model.materials[index] = workbenchMaterial
            }
        }
        visualLight?.let { bulb ->
            RepairVisualEffects.visitAuthored(bulb) { owner ->
                owner.components[ModelComponent::class.java]?.let { model ->
                    for (index in 0 until model.materials.size) {
                        val existing = model.materials[index]
                        val warm = when (existing) {
                            is PhysicallyBasedMaterial -> existing
                            is UnlitMaterial -> PhysicallyBasedMaterial.create().also {
                                ownedResources += it
                                it.setBaseColor(existing.getBaseColor())
                                it.setOpacity(existing.getOpacity())
                                val texture = existing.getBaseColorTexture()
                                if (texture.valid) it.setBaseColorTexture(texture)
                                it.setBaseColorTextureParameter(existing.getBaseColorTextureParameter())
                                it.setRoughness(0.24f)
                                it.setMetallic(0f)
                                model.materials[index] = it
                            }
                            else -> null
                        }
                        if (warm != null && bulbMaterials.none { it === warm }) {
                            bulbMaterials += warm
                            bulbEmissions += warm.getEmissiveColor()
                        }
                    }
                }
            }
            val light = bulb.components[PointLightComponent::class.java]
                ?: PointLightComponent(Color4(1f, 0.76f, 0.35f, 1f), 0f, 0.55f).also { bulb.components.set(it) }
            bulbLight = light
        }
        correctRotation = correct.transform().quaternion
        // Keep the reel test grip's full 12 cm stroke clear of the parts tray.
        val partsZ = if (reel == null) -.89f else -.847f
        val pickupHeight = if (reel == null) .90f else .883f
        val looseHeight = if (reel == null) .90f else .858f
        homes[correct] = fromStage(Vector3(.15f, pickupHeight, partsZ), correct)
        correct.transform().position = homes.getValue(correct)
        interactive(correct, 0.07f)

        wrongA = makeCandidate(context, scope, 1, Vector3(.25f, looseHeight, partsZ))
        wrongB = makeCandidate(context, scope, 2, Vector3(.35f, looseHeight, partsZ))
        val charcoal = pbrMaterial(Color4(0.055f, 0.065f, 0.07f, 1f), 0.48f, 0.25f)
        val brass = pbrMaterial(Color4(0.58f, 0.4f, 0.18f, 1f), 0.3f, 0.85f)
        val cream = pbrMaterial(Color4(0.82f, 0.78f, 0.65f, 1f), 0.55f, 0f)
        val teal = pbrMaterial(Color4(0.12f, 0.48f, 0.4f, 1f), 0.28f, 0f)
        testControl = primitive(MeshResource.createBox(Vector3(0.12f, 0.055f, 0.09f), cornerRadius = 0.012f),
            charcoal, Vector3(-0.30f, 0.91f, -0.80f))
        primitive(MeshResource.createBox(Vector3(0.078f, 0.004f, 0.058f), cornerRadius = 0.008f),
            brass, Vector3(0f, 0.0295f, 0f), testControl)
        primitive(MeshResource.createBox(Vector3(0.064f, 0.009f, 0.044f), cornerRadius = 0.006f),
            charcoal, Vector3(0f, 0.034f, 0f), testControl)
        primitive(MeshResource.createBox(Vector3(0.018f, 0.002f, 0.006f)),
            teal, Vector3(0f, 0.0395f, 0f), testControl)
        val screwMesh = MeshResource.createCylinder(radius = 0.003f, height = 0.002f)
        for (x in listOf(-0.048f, 0.048f)) {
            primitive(screwMesh, brass, Vector3(x, 0.0285f, 0f), testControl)
        }
        interactive(testControl, 0.08f)
        calibrationControl = primitive(MeshResource.createCylinder(radius = 0.055f, height = 0.035f),
            charcoal, Vector3(-0.14f, 0.93f, -0.80f))
        primitive(MeshResource.createTorus(outerRingRadius = 0.05f, innerRingRadius = 0.045f),
            brass, Vector3(0f, 0.018f, 0f), calibrationControl)
        primitive(MeshResource.createCylinder(radius = 0.041f, height = 0.008f),
            charcoal, Vector3(0f, 0.0215f, 0f), calibrationControl)
        primitive(MeshResource.createBox(Vector3(0.004f, 0.001f, 0.02f)),
            cream, Vector3(0f, 0.026f, -0.023f), calibrationControl)
        primitive(MeshResource.createCylinder(radius = 0.005f, height = 0.001f),
            teal, Vector3(0f, 0.026f, 0f), calibrationControl)
        addRadialDetails(calibrationControl, 12, 0.052f, Vector3(0.006f, 0.018f, 0.004f), brass)
        interactive(calibrationControl, 0.07f)
        previewMaterial = RepairVisualEffects.additiveMaterial(Color4(0.28f, 0.6f, 0.72f, 1f), ownedResources)
        preview = primitive(MeshResource.createTorus(outerRingRadius = 0.052f, innerRingRadius = 0.048f), previewMaterial, toStage(slot))
        // SDK torus is XZ; face-mounted radio/clock sockets use XY.
        if (asset.mechanism != RepairMechanism.Lamp) {
            preview.transform().quaternion = Quat(Vector3(1f, 0f, 0f), (Math.PI / 2.0).toFloat())
        }
        preview.enabled = false
        val benchReel = reel
        if (benchReel != null) gauge = benchReel.dial
        else {
            gauge = primitive(MeshResource.createBox(Vector3(0.26f, 0.006f, 0.001f)),
                RepairVisualEffects.additiveMaterial(Color4(0.12f, 0.4f, 0.48f, 1f), ownedResources),
                Vector3(-0.08f, 1.13f, -0.93f))
            val band = controller.theme.targetBand
            primitive(MeshResource.createBox(Vector3((band.endInclusive - band.start) / 100f * 0.26f, 0.009f, 0.001f)),
                RepairVisualEffects.additiveMaterial(Color4(0.18f, 0.88f, 0.75f, 1f), ownedResources),
                Vector3(-0.21f + (band.start + band.endInclusive) / 200f * 0.26f, 1.13f, -0.93f))
            pointer = primitive(MeshResource.createBox(Vector3(0.003f, 0.018f, 0.001f)),
                RepairVisualEffects.additiveMaterial(Color4(0.78f, 0.96f, 1f, 1f), ownedResources),
                Vector3(-0.21f, 1.13f, -0.93f))
        }
        publishActions()
        updates = content.subscribe(SceneEvents.Update::class.java) {
            if (controller.isForeground) animate(android.os.SystemClock.elapsedRealtime())
            else hideEffects()
        }
    }

    private suspend fun harborModel(context: Context, name: String, scope: Entity, position: Vector3): Entity {
        val model = context.assets.open("harbor/$name.glb").use { Entity.loadSuspend(it, ModelFormat.GLTF) }
        ownedEntities += model
        model.setName(name)
        check(scope.addChild(model)) { "Could not attach $name to workbench" }
        model.pose.position = position
        return model
    }

    private fun registerProbe(probe: RepairProbe, owner: Entity, radius: Float) {
        interactive(owner, radius)
        mutableProbeTargets[probe] = owner
    }

    private suspend fun makeReel(context: Context, scope: Entity) {
        val metal = pbrMaterial(Color4(.50f, .55f, .53f, 1f), .29f, .79f)
        val lineMaterial = pbrMaterial(Color4(.48f, .70f, .62f, 1f), .42f, .15f)
        suspend fun model(name: String, x: Float, y: Float, z: Float) =
            harborModel(context, name, scope, Vector3(x,y,z))
        item = model(asset.item, -.12f, .84f, -1.085f)
        val spool = model("reel_spool", -.075f, 1.001f, -1.085f)
        val crank = model("reel_crank", -.12f, .93f, -1.017f)
        val dial = model("reel_load_gauge", .345f, .84f, -1.065f)
        val needle = model("reel_load_needle", .345f, .951f, -1.035f)
        val piston = model("reel_piston", .272f, .908f, -1.065f)
        correct = model(asset.part, 0f, 0f, 0f)
        // The front adjustment spindle sits above the crank, facing the player.
        slot = primitive(MeshResource.createCylinder(radius=.012f, height=.018f), metal,
            Vector3(-.075f, 1.001f, -1.033f), scope).also {
            it.setName(asset.slot)
            it.pose.quaternion = Quat(Vector3(1f,0f,0f), (Math.PI / 2).toFloat())
        }
        val gripWood = pbrMaterial(Color4(.34f,.123f,.047f,1f),.49f,.05f)
        val bronze = pbrMaterial(Color4(.74f,.44f,.15f,1f),.28f,.76f)
        val tray = primitive(MeshResource.createBox(Vector3(.29f,.008f,.08f),cornerRadius=.003f),
            gripWood,Vector3(.25f,.844f,-.847f),scope)
        for (x in listOf(-.142f,-.05f,.05f,.142f)) {
            primitive(MeshResource.createBox(Vector3(.003f,.009f,.078f),cornerRadius=.001f),
                bronze,Vector3(x,.006f,0f),tray)
        }
        // A fork on the bench supports the grip until the player draws it toward them.
        primitive(MeshResource.createBox(Vector3(.047f,.008f,.033f),cornerRadius=.003f),
            gripWood,Vector3(.23f,.844f,-1.017f),scope)
        for (x in listOf(.213f,.247f)) {
            primitive(MeshResource.createCylinder(radius=.003f,height=.056f),bronze,
                Vector3(x,.874f,-1.017f),scope)
        }
        val grip = primitive(MeshResource.createBox(Vector3(.072f,.022f,.022f), cornerRadius=.009f),
            gripWood, Vector3(.23f,.913f,-1.017f), scope)
        for (x in listOf(-.028f,.028f)) {
            primitive(MeshResource.createBox(Vector3(.005f,.023f,.023f),cornerRadius=.004f),
                bronze, Vector3(x,0f,0f),grip)
        }
        val slipMarker = primitive(MeshResource.createSphere(radius=.0023f),bronze,
            Vector3(.345f,.951f,-1.0362f),scope)
        primitive(MeshResource.createBox(Vector3(.0023f,.033f,.0017f),cornerRadius=.0006f),
            bronze,Vector3(0f,.019f,0f),slipMarker)
        slipMarker.pose.quaternion = Quat(Vector3(0f,0f,1f),
            Math.toRadians((126.0 - 252.0 * REEL_WORN_THRESHOLD)).toFloat())
        val strandMesh = MeshResource.createCylinder(radius=.0014f, height=1f)
        val strands = List(3) { primitive(strandMesh, lineMaterial, Vector3(0f,0f,0f), scope) }
        reel = ReelBench(crank, grip, dial, piston, spool, needle, slipMarker, strands).also {
            it.animate(android.os.SystemClock.elapsedRealtime(), controller.progress, 0f, 0f, false)
        }
        registerProbe(RepairProbe.FreeSpin, crank, .062f)
        registerProbe(RepairProbe.PullLine, grip, .046f)
    }

    fun startLoadPull(): Boolean {
        if (closed || reel == null || !controller.beginPull()) return false
        pullTravel = 0f
        dragPulling = true
        return true
    }

    fun dragLoadPixels(dx: Float, dy: Float, dz: Float) {
        if (!dragPulling || closed) return
        val grip = reel?.grip ?: return
        val parent = grip.getParent() ?: return
        val view = content.convertPosition(grip.pose.position, parent, ViewCoordinateSpace.Global)
        val origin = content.convertPosition(view, ViewCoordinateSpace.Global, content.localSpatialCoordinateSpace)
        val moved = content.convertPosition(view + Vector3(dx,dy,dz), ViewCoordinateSpace.Global, content.localSpatialCoordinateSpace)
        pullTravel = (pullTravel + moved.z - origin.z).coerceIn(0f, ReelBench.LOAD_TRAVEL)
        controller.samplePull(pullTravel / ReelBench.LOAD_TRAVEL)
    }

    fun endLoadPull(cancelled: Boolean = false): Boolean {
        if (!dragPulling || closed) return false
        dragPulling = false
        if (cancelled) {
            controller.cancelPull()
            return false
        }
        val saved = controller.endPull()
        releasedByHand = controller.probeSequence
        return saved
    }

    private fun makeRadio(scope: Entity, contact: Boolean) {
        val enamel = pbrMaterial(Color4(.057f,.115f,.095f,1f), .34f, .44f)
        val dark = pbrMaterial(Color4(.044f,.048f,.040f,1f), .53f, .10f)
        val metal = pbrMaterial(Color4(.57f,.43f,.18f,1f), .32f, .72f)
        val marker = pbrMaterial(Color4(.78f,.09f,.035f,1f), .39f, .08f)
        val pilot = pbrMaterial(Color4(.4f,.22f,.05f,1f), .24f, .04f)
        val cell = pbrMaterial(Color4(.31f,.37f,.35f,1f), .34f, .67f)
        fun box(w: Float, h: Float, d: Float, x: Float, y: Float, z: Float,
                mat: Material, parent: Entity = scope) =
            primitive(MeshResource.createBox(Vector3(w,h,d),cornerRadius = minOf(w,h,d)*.15f),
                mat, Vector3(x,y,z), parent)
        // A side-mounted battery bay exposes its cell and brass terminals to the seated player.
        val bay = box(.085f,.098f,.035f,.192f,.905f,-1.025f,enamel)
        box(.067f,.078f,.010f,0f,0f,.021f,dark,bay)
        val battery = primitive(MeshResource.createCylinder(radius=.012f, height=.055f), cell,
            Vector3(-.017f,0f,.031f),bay)
        primitive(MeshResource.createCylinder(radius=.005f, height=.004f),metal,Vector3(0f,.029f,0f),battery)
        val baySocket = box(.038f,.014f,.009f,.013f,.021f,.031f,metal,bay)
        if (contact) {
            baySocket.setName(asset.slot)
            slot = baySocket
        }
        // A ribbed sliding cover leaves a service opening next to the cell.
        val cover = box(.08f,.034f,.009f,0f,-.035f,.046f,enamel,bay)
        repeat(3) { box(.043f,.002f,.003f,0f,-.007f+it*.006f,.006f,dark,cover) }
        primitive(MeshResource.createSphere(radius=.0065f),pilot,Vector3(-.136f,1.039f,-.946f),scope)
        // The tuning strip is readable from the front even when the pickup is on the parts tray.
        val strip = box(.113f,.024f,.007f,-.036f,1.039f,-.945f,enamel)
        repeat(13) { i ->
            box(.0015f, if (i%3==0) .012f else .006f, .002f, -.05f+i*.0083f, 0f, .005f,
                if (i == 6) marker else metal, strip)
        }
        val dial = primitive(MeshResource.createCylinder(radius=.019f,height=.012f), metal,
            Vector3(-.128f, .898f, -.927f), scope)
        // Orient the cylinder once at its own pivot, rotating a separate XY-face indicator.
        val center = box(.004f,.004f,.004f,-.128f,.898f,-.919f,metal)
        dial.pose.quaternion = Quat(Vector3(1f,0f,0f), (Math.PI/2).toFloat())
        box(.003f,.014f,.004f,0f,.009f,.002f,marker,center)
        val cursor = box(.003f,.019f,.003f,-.036f,1.039f,-.936f,marker)
        radio = RadioBench(cover, center, cursor, pilot, contact)
        registerProbe(RepairProbe.PressCover, cover, .042f)
        registerProbe(RepairProbe.SweepDial, center, .043f)
    }

    private suspend fun makeCandidate(context: Context, scope: Entity, index: Int, home: Vector3): Entity {
        val label = controller.theme.wrongPartLabels[index - 1]
        val brass = pbrMaterial(Color4(0.58f, 0.4f, 0.18f, 1f), 0.3f, 0.85f)
        val cream = pbrMaterial(Color4(0.82f, 0.78f, 0.65f, 1f), 0.55f, 0f)
        val charcoal = pbrMaterial(Color4(0.055f, 0.065f, 0.07f, 1f), 0.48f, 0.25f)
        val entity = when {
            label.contains("簧片") -> harborModel(context, "radio_contact_spring", scope, home)
            label.contains("过线环") -> {
                primitive(MeshResource.createTorus(outerRingRadius=.032f,innerRingRadius=.025f),
                    charcoal, home).also { owner ->
                    primitive(MeshResource.createBox(Vector3(.008f,.004f,.025f)),
                        brass, Vector3(0f,0f,-.039f), owner)
                }
            }
            label.contains("轴套") -> {
                primitive(MeshResource.createTorus(outerRingRadius=.023f,innerRingRadius=.012f),
                    brass,home).also { owner ->
                    val ring = MeshResource.createTorus(outerRingRadius=.022f,innerRingRadius=.012f)
                    for (y in listOf(.006f,.012f,.018f)) primitive(ring,brass,Vector3(0f,y,0f),owner)
                }
            }
            label.contains("端子") -> {
                primitive(MeshResource.createBox(Vector3(.04f,.018f,.027f),cornerRadius=.003f),charcoal,home).also { owner ->
                    val tab = MeshResource.createBox(Vector3(.01f,.005f,.029f))
                    for (x in listOf(-.012f,.012f)) primitive(tab,brass,Vector3(x,0f,.021f),owner)
                }
            }
            label.contains("齿轮") -> {
                primitive(MeshResource.createCylinder(radius = 0.039f, height = 0.018f), brass, home).also { owner ->
                    addRadialDetails(owner, 12, 0.041f, Vector3(0.012f, 0.018f, 0.009f), brass)
                    primitive(MeshResource.createCylinder(radius = 0.013f, height = 0.008f),
                        brass, Vector3(0f, 0.013f, 0f), owner)
                    primitive(MeshResource.createCylinder(radius = 0.006f, height = 0.001f),
                        charcoal, Vector3(0f, 0.0175f, 0f), owner)
                }
            }
            label.contains("接点") -> {
                primitive(MeshResource.createBox(Vector3(0.06f, 0.018f, 0.042f), cornerRadius = 0.003f), cream, home).also { owner ->
                    val terminal = MeshResource.createBox(Vector3(0.012f, 0.005f, 0.044f))
                    val screw = MeshResource.createCylinder(radius = 0.004f, height = 0.004f)
                    for (x in listOf(-0.02f, 0.02f)) {
                        primitive(terminal, brass, Vector3(x, 0.0115f, 0f), owner)
                        primitive(screw, charcoal, Vector3(x, 0.016f, 0.009f), owner)
                    }
                }
            }
            label.contains("保险") || label.contains("熔断") -> {
                primitive(MeshResource.createCylinder(radius = 0.014f, height = 0.046f), cream, home).also { owner ->
                    val cap = MeshResource.createCylinder(radius = 0.016f, height = 0.009f)
                    for (y in listOf(-0.0275f, 0.0275f)) primitive(cap, brass, Vector3(0f, y, 0f), owner)
                }
            }
            else -> {
                primitive(MeshResource.createCylinder(radius = 0.032f, height = 0.035f), charcoal, home).also { owner ->
                    primitive(MeshResource.createTorus(outerRingRadius = 0.032f, innerRingRadius = 0.028f),
                        brass, Vector3(0f, 0.018f, 0f), owner)
                    primitive(MeshResource.createBox(Vector3(0.003f, 0.001f, 0.014f)),
                        cream, Vector3(0f, 0.0185f, -0.016f), owner)
                    addRadialDetails(owner, 8, 0.032f, Vector3(0.004f, 0.025f, 0.004f), charcoal)
                }
            }
        }
        interactive(entity, 0.055f)
        homes[entity] = home
        return entity
    }

    private fun addRadialDetails(owner: Entity, count: Int, radius: Float, size: Vector3, material: Material) {
        val mesh = MeshResource.createBox(size)
        repeat(count) { index ->
            val angle = (index * Math.PI * 2.0 / count).toFloat()
            val detail = primitive(mesh, material, Vector3(radius * cos(angle), 0f, radius * sin(angle)), owner)
            detail.transform().quaternion = Quat(Vector3(0f, 1f, 0f), -angle)
        }
    }

    private fun publishActions() {
        publishRepairAccessibility(content, controller, this, current, correct, wrongA, wrongB,
            slot, testControl, calibrationControl, gauge, preview, item)
        publishProbeAccessibility(content, controller, this)
    }

    override fun render(progress: RepairOrderProgress) {
        if (closed) return
        effects?.render(progress, controller.isForeground, android.os.SystemClock.elapsedRealtime())
        if (!controller.isForeground) hideEffects()
        val loadActionsChanged = current.canRecordLoad != progress.canRecordLoad
        current = progress
        if (phase != progress.phase) {
            if (progress.phase == RepairPhase.Diagnostic) {
                reel?.stop()
                radio?.stop()
            }
            when (progress.phase) {
                RepairPhase.Diagnostic -> { homes.forEach { (entity, home) -> entity.transform().position = home }; correctRotation?.let { correct.transform().quaternion = it } }
                RepairPhase.Tuning, RepairPhase.Tested -> correct.transform().position = socketInCorrectParent()
                else -> Unit
            }
            phase = progress.phase
            publishActions()
        } else if (loadActionsChanged) {
            publishProbeAccessibility(content, controller, this)
        }
        if (lastValue != progress.tuningValue) {
            lastValue = progress.tuningValue
            pointer?.pose?.position = Vector3(-0.21f + progress.tuningValue / 100f * 0.26f, 1.13f, -0.93f)
        }
        // Restore the canonical orientation even if a transform changed an unsupported axis.
        correct.transform().quaternion = partRotation(progress.tuningValue)
        calibrationControl.transform().quaternion = valueRotation(progress.tuningValue)
        preview.enabled = controller.isForeground && (progress.phase == RepairPhase.PartsSorted || progress.phase == RepairPhase.PartInstalled)
        item.describe("${controller.theme.itemLabel}，${controller.theme.instructionFor(progress.phase)}")
        mutableProbeTargets.forEach { (probe, entity) ->
            entity.describe(if (probe in progress.observedProbes) "已检查" else "待检查")
        }
        val partState = if (progress.phase.ordinal >= RepairPhase.Tuning.ordinal) "已安装，校准值 ${progress.tuningValue.toInt()}" else if (progress.phase == RepairPhase.PartInstalled) "已选中，等待装入插槽" else "在零件盘中"
        correct.describe("${controller.theme.partLabel}，$partState")
        wrongA.describe("${controller.theme.wrongPartLabels[0]}，候选零件，在零件盘中")
        wrongB.describe("${controller.theme.wrongPartLabels[1]}，候选零件，在零件盘中")
        val socketState = if (progress.phase.ordinal >= RepairPhase.Tuning.ordinal) "已安装${controller.theme.partLabel}" else "等待${controller.theme.partLabel}，吸附距离8厘米"
        slot.describe("${controller.theme.socketLabel}，$socketState")
        val testState = if (progress.phase == RepairPhase.Diagnostic) "诊断故障" else if (progress.isComplete) "订单完成" else controller.theme.testLabel
        testControl.describe("${controller.theme.itemLabel}，$testState")
        preview.describe("${controller.theme.socketLabel}，${if (progress.phase.ordinal >= RepairPhase.Tuning.ordinal) "安装完成" else "将${controller.theme.partLabel}移到插槽，8厘米内可吸附"}")
        val reading = "${controller.theme.itemLabel}，${controller.theme.calibrationLabel} ${progress.tuningValue.toInt()}，目标 ${progress.targetBand.start.toInt()}到${progress.targetBand.endInclusive.toInt()}，稳定 ${progress.stableTuningMillis} / ${controller.theme.stableDwellMillis}毫秒"
        if (reel == null) {
            calibrationControl.describe(reading)
            gauge.describe(reading)
        } else {
            calibrationControl.describe("泄力预紧力 ${progress.tuningValue.toInt()}，用原样载荷检验线杯")
            gauge.describe("桌边测力计，铜短针记录修前打滑点，长针显示当前张力")
        }
    }

    fun startDrag(entity: Entity?) {
        dragCandidate = candidateOf(entity)
        controller.beginManipulation()
    }

    /** Gesture deltas are global View pixels. Convert positions through SDK spaces, then subtract. */
    fun dragPixels(dx: Float, dy: Float, dz: Float) {
        val index = dragCandidate ?: return
        if (current.phase !in listOf(RepairPhase.PartsSorted, RepairPhase.PartInstalled)) return
        val entity = candidates[index]
        val parent = entity.getParent() ?: return
        val view = content.convertPosition(entity.transform().position, parent, ViewCoordinateSpace.Global)
        val next = content.convertPosition(Vector3(view.x + dx, view.y + dy, view.z + dz), ViewCoordinateSpace.Global, parent)
        entity.transform().position = next
        val near = index == 0 && distance(toStage(correct), toStage(slot)) <= 0.08f
        previewMaterial.setBaseColor(if (near) Color4(0.2f, 0.95f, 0.4f, 1f) else Color4(0.28f, 0.6f, 0.72f, 1f))
        preview.describe("${controller.theme.socketLabel}，${if (near) "已对齐，松手安装${controller.theme.partLabel}" else "尚未对齐插槽"}")
    }

    fun endDrag(cancelled: Boolean = false) {
        val index = dragCandidate
        dragCandidate = null
        // Modifier cancellation may arrive after the scene's disposal callback.
        if (closed) return
        controller.endManipulation()
        if (index == null) return
        if (cancelled) candidates[index].transform().position = homes.getValue(candidates[index]) else placed(index)
    }

    internal fun placed(index: Int) {
        if (closed) return
        val entity = candidates[index]
        val near = index == 0 && distance(toStage(entity), toStage(slot)) <= 0.08f
        controller.place(index, near)
        if (!near) entity.transform().position = homes.getValue(entity)
    }

    internal fun installCurrent(): Boolean {
        if (closed) return false
        if (current.phase != RepairPhase.PartInstalled) return false
        correct.transform().position = socketInCorrectParent()
        return controller.place(0, true)
    }

    fun adjustTowardTarget(): Boolean {
        if (closed) return false
        val target = (current.targetBand.start + current.targetBand.endInclusive) / 2f
        val delta = (target - current.tuningValue).coerceIn(-5f, 5f)
        if (delta == 0f) return false
        return controller.adjust(current.tuningValue + delta)
    }

    fun adjustDragPixels(dx: Float) {
        // A full 24 cm horizontal travel spans the value range; SDK handles pixel scaling.
        val origin = content.convertPosition(Vector3(0f, 0f, 0f), ViewCoordinateSpace.Global, content.localSpatialCoordinateSpace)
        val moved = content.convertPosition(Vector3(dx, 0f, 0f), ViewCoordinateSpace.Global, content.localSpatialCoordinateSpace)
        controller.adjust(current.tuningValue + (moved.x - origin.x) / 0.24f * 100f)
    }

    fun rotatePointer(rotation: Rotation3D, target: Entity?) {
        val axis = rotation.axis
        // Face-mounted part turns around local Y; tabletop control turns around Stage Y.
        val amount = if (candidateOf(target) == 0) axis.z else axis.y
        controller.adjust(current.tuningValue + rotation.degree * amount / 2.7f)
    }

    internal fun rotationChanged(entity: Entity, orientation: Quat) {
        if (current.phase != RepairPhase.Tuning) return
        // Any applied manipulation invalidates dwell, including an unsupported axis
        // whose projection leaves the tuning value unchanged.
        val previous = if (entity === correct) partRotation(current.tuningValue) else valueRotation(current.tuningValue)
        val angle = (previous.conjugate() * orientation).toAngleAxis()
        val axis = if (entity === correct && asset.mechanism in listOf(RepairMechanism.Clock, RepairMechanism.Reel)) angle.second.z else angle.second.y
        controller.adjustAfterAppliedTransform(current.tuningValue + angle.first * axis / 2.7f)
    }

    private fun valueRotation(value: Float): Quat = Quat(Vector3(0f, 1f, 0f), Math.toRadians((value * 2.7f).toDouble()).toFloat())

    private fun partRotation(value: Float): Quat {
        if (current.phase.ordinal < RepairPhase.Tuning.ordinal) return correctRotation!!
        return when (asset.mechanism) {
            // Clock pickup is -90° about X. Installation returns to the socket frame.
            RepairMechanism.Clock -> slot.transform().quaternion * Quat(Vector3(0f, 0f, 1f), Math.toRadians((value * 2.7f).toDouble()).toFloat())
            RepairMechanism.Reel -> Quat(Vector3(0f, 0f, 1f), Math.toRadians((value * 2.7f).toDouble()).toFloat())
            RepairMechanism.Lamp -> slot.transform().quaternion
            RepairMechanism.Radio -> if (controller.theme.id == "radio_contact") slot.pose.quaternion else correctRotation!! * valueRotation(value)
        }
    }

    override fun animate(now: Long) {
        if (closed) return
        if (!controller.isForeground) { hideEffects(); return }
        effects?.update(now)
        if (controller.probeSequence != seenProbe) {
            seenProbe = controller.probeSequence
            controller.lastProbe?.let { probe ->
                reel?.start(probe, now)
                if (probe == RepairProbe.PullLine && current.phase in listOf(RepairPhase.Diagnostic, RepairPhase.Tuning) &&
                    !controller.replayRunning && seenProbe != releasedByHand) {
                    reel?.showRecordedPull(current.loadTrace, now)
                }
                radio?.start(probe, now)
            }
        }
        reel?.animate(now, current, controller.loadLevel, controller.lineSlip, controller.pulling || controller.replayRunning)
        radio?.animate(now, current)
        preview.enabled = current.phase == RepairPhase.PartsSorted || current.phase == RepairPhase.PartInstalled
        val delta = if (animationTick == 0L) 0f else (now - animationTick).coerceIn(0L, 100L) / 1000f
        animationTick = now
        if (asset.mechanism == RepairMechanism.Clock && current.phase.ordinal >= RepairPhase.Tuning.ordinal) {
            val target = (current.targetBand.start + current.targetBand.endInclusive) / 2f
            val rate = if (current.isComplete) 1f else (0.45f + current.tuningValue / (target * 2f)).coerceIn(0.3f, 2f)
            clockAngle = (clockAngle + delta * 6f * rate) % 360f
            visualHand?.transform()?.quaternion = handRotation!! * Quat(Vector3(0f, 0f, 1f), Math.toRadians(-clockAngle.toDouble()).toFloat())
        }
        if (asset.mechanism == RepairMechanism.Lamp) {
            val live = current.phase.ordinal >= RepairPhase.Tuning.ordinal
            val level = if (current.isComplete) 0.85f else current.tuningValue / 100f
            val flicker = if (current.isTuningOnTarget()) 1f else if ((now / 160) % 2L == 0L) 0.35f else 1f
            val brightness = if (live) (0.12f + level * 0.88f) * flicker else 0.1f
            bulbMaterials.forEachIndexed { index, material ->
                val base = bulbEmissions[index]
                material.setEmissiveColor(Color4(base.red + brightness, base.green + brightness * 0.75f,
                    base.blue + brightness * 0.25f, base.alpha))
            }
            bulbLight?.intensity = if (live) brightness * 350f else 0f
        }
    }

    private fun hideEffects() {
        animationTick = 0L
        effects?.hide()
        radio?.stop()
        reel?.stop()
        if (::preview.isInitialized) preview.enabled = false
        bulbLight?.intensity = 0f
        bulbMaterials.forEachIndexed { index, material -> material.setEmissiveColor(bulbEmissions[index]) }
    }

    private fun socketInCorrectParent(): Vector3 {
        val view = content.convertPosition(slot.transform().position, slot.getParent()!!, ViewCoordinateSpace.Global)
        return content.convertPosition(view, ViewCoordinateSpace.Global, correct.getParent()!!)
    }
    private fun toStage(entity: Entity): Vector3 {
        val view = content.convertPosition(entity.transform().position, entity.getParent()!!, ViewCoordinateSpace.Global)
        return content.convertPosition(view, ViewCoordinateSpace.Global, content.localSpatialCoordinateSpace)
    }
    private fun fromStage(position: Vector3, entity: Entity): Vector3 {
        val view = content.convertPosition(position, content.localSpatialCoordinateSpace, ViewCoordinateSpace.Global)
        return content.convertPosition(view, ViewCoordinateSpace.Global, entity.getParent()!!)
    }
    private fun primitive(mesh: MeshResource, material: Material, position: Vector3, parent: Entity? = null): Entity {
        if (ownedResources.none { it === mesh }) ownedResources += mesh
        val entity = ModelEntity(mesh, material)
        ownedEntities += entity
        if (parent == null) content.addEntity(entity)
        else check(parent.addChild(entity)) { "Failed to attach repair detail to its interaction owner" }
        // Child positions are local to their owner; only owners enter the content root.
        entity.transform().position = position
        return entity
    }
    private fun pbrMaterial(color: Color4, roughness: Float, metallic: Float): PhysicallyBasedMaterial = PhysicallyBasedMaterial.create().apply {
        ownedResources += this
        setBaseColor(color)
        setRoughness(roughness)
        setMetallic(metallic)
    }
    private fun interactive(entity: Entity, radius: Float) {
        val scale = entity.transform().scaleVector
        val shape = ShapeResource.createBox(Vector3(radius * 2f / abs(scale.x).coerceAtLeast(0.001f), radius * 2f / abs(scale.y).coerceAtLeast(0.001f), radius * 2f / abs(scale.z).coerceAtLeast(0.001f)))
        val physics = PhysicsMaterialResource()
        ownedResources += shape
        ownedResources += physics
        repairInteraction(entity, shape, physics)
    }

    override fun close() {
        if (closed) return
        closed = true
        if (dragPulling) {
            dragPulling = false
            controller.cancelPull()
        }
        updates?.cancel()
        updates = null
        controller.detach(this)
        hideEffects()
        effects?.close()
        ownedEntities.asReversed().forEach { if (it.valid) it.destroy() }
        root?.let { if (it.valid) it.destroy() }
        ownedResources.asReversed().forEach { it.close() }
        bundle?.let { it.releaseModel(asset.scene); it.close() }
        ownedEntities.clear()
        ownedResources.clear()
        bulbMaterials.clear()
        bulbEmissions.clear()
        effects = null
        root = null
        bundle = null
    }
}

private fun Entity.transform(): TransformComponent = components[TransformComponent::class.java] ?: error("Missing transform")
private fun distance(a: Vector3, b: Vector3): Float = sqrt((a.x-b.x)*(a.x-b.x) + (a.y-b.y)*(a.y-b.y) + (a.z-b.z)*(a.z-b.z))
