package com.example.spatialrepairworkshop.content

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.event.SceneEvents
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3

/** A paper job ticket clipped to the left edge of the bench. A tap lifts that same object to read. */
internal class BenchJournal private constructor(
    private val content: SpatialViewContent,
    private val controller: RepairController,
) : AutoCloseable {
    lateinit var owner: Entity
        private set
    private lateinit var ink: UnlitMaterial
    private val resources = mutableListOf<AutoCloseable>()
    private var texture: TextureResource? = null
    private var last: Ticket? = null
    private var closed = false
    private var raised = false
    private var lift = 0f
    private var startLift = 0f
    private var movingSince: Long? = null
    private var motion: Cancellable? = null

    companion object {
        fun create(content: SpatialViewContent, controller: RepairController): BenchJournal {
            val journal = BenchJournal(content, controller)
            try {
                journal.build()
                return journal
            } catch (e: Throwable) {
                journal.close()
                throw e
            }
        }
    }

    private fun <T : AutoCloseable> own(value: T): T = value.also { resources.add(it) }

    private fun material(r: Float, g: Float, b: Float, metal: Float) =
        own(PhysicallyBasedMaterial.create()).apply {
            setBaseColor(Color4(r, g, b, 1f))
            setRoughness(if (metal > 0f) .36f else .82f)
            setMetallic(metal)
        }

    private fun part(mesh: MeshResource, material: Material, x: Float, y: Float, z: Float): Entity {
        val child = ModelEntity(own(mesh), material)
        if (!owner.addChild(child)) {
            child.destroy()
            error("Cannot mount the job ticket")
        }
        child.components[TransformComponent::class.java]!!.position = Vector3(x, y, z)
        return child
    }

    private fun build() {
        val wood = material(.22f, .12f, .052f, 0f)
        val paper = material(.90f, .83f, .66f, 0f)
        val brass = material(.55f, .37f, .14f, .8f)
        owner = ModelEntity(own(MeshResource.createBox(Vector3(.255f, .330f, .009f), .004f)), wood)
        owner.setName("bench_job_ticket")
        content.addEntity(owner)
        pose()
        part(MeshResource.createBox(Vector3(.244f, .312f, .003f), .0014f), paper, 0f, -.001f, .006f)
        ink = own(UnlitMaterial.create()).apply { setBaseColor(Color4(1f, 1f, 1f, 1f)) }
        part(MeshResource.createPlane(.241f, .309f), ink, 0f, -.001f, .0082f)
        part(MeshResource.createBox(Vector3(.065f, .018f, .007f), .003f), brass, 0f, .149f, .011f)
        for (x in listOf(-.024f, .024f)) {
            part(MeshResource.createSphere(radius = .0028f), brass, x, .153f, .0144f)
        }
        repairInteraction(owner, own(ShapeResource.createBox(Vector3(.255f, .330f, .025f))), own(PhysicsMaterialResource()))
        publishClick()
        refresh()
        motion = content.subscribe(SceneEvents.Update::class.java) { updatePose() }
    }

    fun owns(entity: Entity?): Boolean =
        !closed && entity != null && (entity.id == owner.id || owner.isChild(entity))

    fun toggleReading(): Boolean {
        if (closed) return false
        startLift = lift
        raised = !raised
        movingSince = SystemClock.uptimeMillis()
        publishClick()
        return true
    }

    private fun updatePose() {
        val start = movingSince ?: return
        val t = ((SystemClock.uptimeMillis() - start) / 360f).coerceIn(0f, 1f)
        val blend = t * t * (3f - 2f * t)
        lift = startLift + ((if (raised) 1f else 0f) - startLift) * blend
        pose()
        if (t == 1f) movingSince = null
    }

    private fun pose() {
        val transform = owner.components[TransformComponent::class.java]!!
        transform.position = Vector3(-.298f + lift * .158f, .956f + lift * .264f, -1.09f + lift * .45f)
        transform.quaternion = Quat(Vector3(0f, 1f, 0f), .13f) *
            Quat(Vector3(1f, 0f, 0f), -.82f + lift * .40f)
    }

    private fun publishClick() {
        publishJournalAccessibility(content, owner, raised, ::toggleReading)
    }

    fun refresh() {
        if (closed) return
        val theme = controller.theme
        val state = controller.progress
        val next = Ticket(theme, state.phase, state.observedProbes, controller.feedback,
            controller.workshop.completedCount(), state.isCalibrationStable, state.loadTrace)
        if (last == next) return
        val bitmap = drawTicket(next)
        val replacement = try { TextureResource.create(bitmap) } finally { bitmap.recycle() }
        try { ink.setBaseColorTexture(replacement) } catch (e: Throwable) { replacement.close(); throw e }
        val previous = texture
        texture = replacement
        previous?.close()
        val note = next.closingNote?.let { " 岚姐留字：$it" }.orEmpty()
        owner.describe("${theme.title}，${next.stage}，已交付 ${next.completed}/${RepairThemes.all.size}，${next.feedback}$note")
        last = next
    }

    override fun close() {
        if (closed) return
        closed = true
        motion?.cancel()
        motion = null
        if (::owner.isInitialized && owner.valid) owner.destroy()
        resources.asReversed().forEach { it.close() }
        resources.clear()
        texture?.close()
        texture = null
    }
}

private data class Ticket(
    val theme: RepairTheme, val phase: RepairPhase, val evidence: Set<RepairProbe>,
    val feedback: String, val completed: Int, val stable: Boolean, val loadTrace: List<Int>,
) {
    val closingNote get() = if (phase == RepairPhase.Tested && completed == RepairThemes.all.size)
        "今早听着潮讯开的摊。给你留了条鱼。——岚" else null

    val stage get() = when (phase) {
        RepairPhase.Diagnostic -> "诊断"
        RepairPhase.PartsSorted -> "选件"
        RepairPhase.PartInstalled -> "安装"
        RepairPhase.Tuning -> "校准"
        RepairPhase.Tested -> "已交付"
    }
}

private val blackInk = Color.rgb(38, 44, 41)
private val blueInk = Color.rgb(29, 76, 87)
private val oxblood = Color.rgb(151, 48, 36)

/** Original printed layout. All glyphs come from Android's installed CJK fonts. */
private fun drawTicket(ticket: Ticket): Bitmap {
    val bitmap = Bitmap.createBitmap(800, 1024, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(Color.rgb(247, 240, 219))
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val serif = Typeface.create("serif", Typeface.NORMAL)
    val text = Typeface.create("sans-serif", Typeface.NORMAL)
    fun write(value: String, x: Float, y: Float, size: Float, color: Int = blackInk, face: Typeface = text) {
        paint.color = color
        paint.typeface = face
        paint.textSize = size
        paint.style = Paint.Style.FILL
        canvas.drawText(value, x, y, paint)
    }
    fun rule(y: Float) {
        paint.color = Color.rgb(165, 153, 126)
        paint.strokeWidth = 2f
        canvas.drawLine(48f, y, 752f, y, paint)
    }
    fun paragraph(value: String, y: Float, size: Float, maxLines: Int, color: Int = blackInk) {
        var rest = value
        var baseline = y
        repeat(maxLines) { index ->
            if (rest.isEmpty()) return
            paint.typeface = serif
            paint.textSize = size
            val count = paint.breakText(rest, true, 704f, null).coerceAtLeast(1)
            val line = if (index == maxLines - 1 && count < rest.length)
                rest.take((count - 1).coerceAtLeast(0)) + "…" else rest.take(count)
            write(line, 48f, baseline, size, color, serif)
            rest = rest.drop(count)
            baseline += size * 1.34f
        }
    }
    val theme = ticket.theme
    val owner = when (theme.asset?.mechanism) {
        RepairMechanism.Radio, RepairMechanism.Reel -> "鱼市 · 岚姐"
        RepairMechanism.Lamp -> "街坊 · 夜班读者"
        else -> "街坊 · 钟表店"
    }
    write("港 口 修 理 铺", 48f, 82f, 29f, blueInk, serif)
    write("送 修 联", 626f, 82f, 29f, oxblood, serif)
    rule(99f)
    write(theme.title, 48f, 181f, 67f, blackInk, Typeface.create(serif, Typeface.BOLD))
    write("物主   $owner", 48f, 232f, 31f, blueInk)
    rule(257f)
    write("送来时", 48f, 305f, 33f, blueInk)
    val complaint = when (theme.id) {
        "radio" -> "“转到红线这儿，话又糊了。”"
        "radio_contact" -> "“一松开后盖，我就听不见报潮。”"
        "reel" -> "“空摇没事，吃上劲儿就收不回来。”"
        "lamp" -> "“刚亮一会儿，灯就闪。”"
        else -> "“才对过表，隔一阵又慢了。”"
    }
    paragraph(complaint, 359f, 40f, 2)
    rule(438f)
    write("经手记录　/　${ticket.stage}", 48f, 490f, 33f, blueInk)
    val comparison = if (theme.probes.isEmpty()) null else theme.probes.joinToString("    ") {
        (if (it in ticket.evidence) "已查 " else "待查 ") + it.label
    }
    val next = when (ticket.phase) {
        RepairPhase.Diagnostic -> if (theme.asset?.mechanism == RepairMechanism.Reel && !ticket.evidence.containsAll(theme.probes))
            "空摇。拉动桌夹录下轻拉与重拉，两笔各松手一次。"
            else if (comparison == null) "轻按桌上的试机键。"
            else if (ticket.evidence.containsAll(theme.probes)) "证据齐了。按下试机键，领取零件。"
            else "碰一碰对应部位，对照两次检查。"
        RepairPhase.PartsSorted -> "从零件盒拿起与现象相符的那一件。"
        RepairPhase.PartInstalled -> "把手上的零件放进机身标出的插槽。"
        RepairPhase.Tuning -> if (ticket.stable) "已稳定。现在可以${theme.testLabel}。" else theme.calibrationInstruction
        RepairPhase.Tested -> ticket.closingNote ?: "物主已收件。下一张委托在桌边。"
    }
    paragraph(next, 549f, 41f, if (ticket.loadTrace.isEmpty()) 3 else 2)
    if (ticket.loadTrace.isNotEmpty()) {
        paint.color = blueInk
        paint.strokeWidth = 3f
        val points = ticket.loadTrace
        val bottom = 691f
        val dx = 360f / (points.size - 1).coerceAtLeast(1)
        for (index in 1 until points.size) {
            canvas.drawLine(50f + (index - 1) * dx, bottom - points[index - 1] * 3.6f,
                50f + index * dx, bottom - points[index] * 3.6f, paint)
        }
        write("负载原始记录", 490f, 687f, 32f, blueInk)
    } else if (comparison != null) write(comparison, 48f, 690f, 32f, blueInk)
    rule(712f)
    write("复看 / 结论", 48f, 758f, 31f, blueInk)
    paragraph(ticket.feedback, 809f, 38f, 3)
    rule(940f)
    write("已交付 ${ticket.completed}/${RepairThemes.all.size}", 48f, 992f, 32f, blueInk)
    if (ticket.phase == RepairPhase.Tested) {
        canvas.save()
        canvas.rotate(-7f, 644f, 966f)
        paint.style = Paint.Style.STROKE
        paint.color = oxblood
        paint.strokeWidth = 5f
        canvas.drawRoundRect(RectF(565f, 934f, 735f, 997f), 6f, 6f, paint)
        write(if (ticket.closingNote != null) "港口开市" else "已 交 付", 584f, 979f, 32f, oxblood, serif)
        canvas.restore()
    } else {
        write("轻触拿近 · 再触放回", 460f, 992f, 29f, blueInk)
    }
    return bitmap
}
