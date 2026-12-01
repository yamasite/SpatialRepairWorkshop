package com.example.spatialrepairworkshop.content

enum class RepairMechanism(val audioKey: String) { Radio("radio"), Lamp("lamp"), Clock("clock") }

/** Register the authored asset and its behavior beside the recipe, never by a second ID switch. */
data class RepairThemeAsset(
    val bundle: String,
    val scene: String,
    val part: String,
    val slot: String,
    val item: String,
    val mechanism: RepairMechanism,
    val light: String? = null,
    val hand: String? = null,
) {
    init {
        require(bundle.matches(Regex("[a-zA-Z0-9_-]+")))
        require(scene.startsWith("Scenes/") && ".." !in scene)
        require(listOf(part, slot, item).all { it.isNotBlank() })
        require(listOf(part, slot, item).distinct().size == 3)
    }
}

/** Data-only repair recipe. Stable IDs are persistence keys; append themes without reducer changes. */
data class RepairTheme(
    val id: String,
    val title: String,
    val instruction: String,
    val itemLabel: String,
    val partLabel: String,
    val wrongPartLabels: List<String>,
    val socketLabel: String,
    val calibrationLabel: String,
    val targetBand: ClosedFloatingPointRange<Float>,
    val diagnosisInstruction: String,
    val sortingInstruction: String,
    val installationInstruction: String,
    val calibrationInstruction: String,
    val testLabel: String,
    val result: String,
    val stableDwellMillis: Long = 800L,
    val asset: RepairThemeAsset? = null,
) {
    init {
        require(id.matches(Regex("[a-z][a-z0-9_-]*"))) { "Theme ID must be a stable lowercase key" }
        require(targetBand.start.isFinite() && targetBand.endInclusive.isFinite() &&
            targetBand.start >= 0f && targetBand.endInclusive <= 100f &&
            targetBand.start <= targetBand.endInclusive) { "Target band must be within 0..100" }
        require(stableDwellMillis in 0L..60_000L)
    }

    val order: RepairOrder get() = RepairOrder(id, title, instruction)

    fun instructionFor(phase: RepairPhase): String = when (phase) {
        RepairPhase.Diagnostic -> diagnosisInstruction
        RepairPhase.PartsSorted -> sortingInstruction
        RepairPhase.PartInstalled -> installationInstruction
        RepairPhase.Tuning -> calibrationInstruction
        RepairPhase.Tested -> result
    }

    fun freshProgress(orderIndex: Int = 0): RepairOrderProgress = RepairOrderProgress(
        orderIndex = orderIndex,
        targetBand = targetBand,
        requiredStableMillis = stableDwellMillis,
    )
}

/** Catalog order is presentation only; saved repairs are keyed by [RepairTheme.id]. */
object RepairThemes {
    val radio = RepairTheme(
        id = "radio", title = "调频复活", itemLabel = "老式收音机",
        instruction = "装回调频旋钮，校准频率，让收音机重新收到清晰信号。",
        partLabel = "调频旋钮", wrongPartLabels = listOf("灯座接点", "时钟校时齿轮"),
        socketLabel = "调频轴插槽", calibrationLabel = "频率", targetBand = 45f..55f,
        diagnosisInstruction = "按下诊断按钮，检查收音机缺失的调频旋钮。",
        sortingInstruction = "从零件盘中挑出调频旋钮。",
        installationInstruction = "将调频旋钮放入调频轴插槽。",
        calibrationInstruction = "把频率调到 45–55，保持旋钮稳定 0.8 秒，再测试信号。",
        testLabel = "测试信号", result = "信号清晰，收音机维修完成。",
        asset = RepairThemeAsset("repair-workshop", "Scenes/Hi", "radio_tuning_knob", "radio_slot", "radio_body", RepairMechanism.Radio),
    )
    val lamp = RepairTheme(
        id = "lamp", title = "暖灯重亮", itemLabel = "复古台灯",
        instruction = "更换灯座接点，校准接触与亮度，让台灯稳定发光。",
        partLabel = "灯座接点", wrongPartLabels = listOf("调频旋钮", "时钟校时齿轮"),
        socketLabel = "灯座接点插槽", calibrationLabel = "亮度 / 接触校准", targetBand = 65f..75f,
        diagnosisInstruction = "按下诊断按钮，检查台灯松脱的灯座接点。",
        sortingInstruction = "从零件盘中挑出灯座接点。",
        installationInstruction = "将灯座接点装回灯座插槽。",
        calibrationInstruction = "把亮度与接触校准值调到 65–75，保持稳定 0.8 秒，再测试灯光。",
        testLabel = "测试灯光", result = "接触稳定，台灯恢复温暖灯光。",
        asset = RepairThemeAsset("lamp-workshop", "Scenes/Lamp", "lamp_fuse", "lamp_fuse_slot", "lamp_base", RepairMechanism.Lamp, light = "lamp_bulb"),
    )
    val clock = RepairTheme(
        id = "clock", title = "滴答归时", itemLabel = "桌面时钟",
        instruction = "装回校时齿轮，校准走时，让时钟恢复稳定节拍。",
        partLabel = "时钟校时齿轮", wrongPartLabels = listOf("调频旋钮", "灯座接点"),
        socketLabel = "校时齿轮插槽", calibrationLabel = "走时校准", targetBand = 25f..35f,
        diagnosisInstruction = "按下诊断按钮，检查时钟缺失的校时齿轮。",
        sortingInstruction = "从零件盘中挑出时钟校时齿轮。",
        installationInstruction = "将校时齿轮放入机芯插槽。",
        calibrationInstruction = "把走时校准值调到 25–35，保持稳定 0.8 秒，再测试节拍。",
        testLabel = "测试走时", result = "节拍稳定，时钟重新准确走时。",
        asset = RepairThemeAsset("clock-workshop", "Scenes/Clock", "clock_gear", "clock_gear_slot", "clock_case_back", RepairMechanism.Clock, hand = "clock_hands"),
    )
    val all: List<RepairTheme> = listOf(radio, lamp, clock).also { validatePlayableCatalog(it) }
    fun validatePlayableCatalog(themes: List<RepairTheme>) {
        require(themes.isNotEmpty() && themes.map { it.id }.distinct().size == themes.size)
        require(themes.all { it.asset != null }) { "Every selectable repair needs an authored asset binding" }
    }
    fun byId(id: String): RepairTheme? = all.firstOrNull { it.id == id }
}
