package com.example.spatialrepairworkshop.content

enum class RepairMechanism(val audioKey: String) { Radio("radio"), Lamp("lamp"), Clock("clock"), Reel("reel") }

enum class RepairProbe(val label: String) {
    PressCover("压住后盖"), SweepDial("转动调谐钮"), FreeSpin("空摇手柄"), PullLine("挂载拉线")
}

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
    /** Both observations form the differential diagnosis. Order is up to the player. */
    val observations: Map<RepairProbe, String> = emptyMap(),
    val acceptanceProbe: RepairProbe? = null,
    val wrongPartEvidence: List<String> = emptyList(),
) {
    init {
        require(id.matches(Regex("[a-z][a-z0-9_-]*"))) { "Theme ID must be a stable lowercase key" }
        require(targetBand.start.isFinite() && targetBand.endInclusive.isFinite() &&
            targetBand.start >= 0f && targetBand.endInclusive <= 100f &&
            targetBand.start <= targetBand.endInclusive) { "Target band must be within 0..100" }
        require(stableDwellMillis in 0L..60_000L)
    }

    val probes get() = observations.keys.toList()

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
        id = "radio", title = "红线那一台", itemLabel = "老式收音机",
        instruction = "岚姐把旋钮转到那道褪色的红线。报潮员刚开口，声音又糊成一片。",
        partLabel = "调频旋钮", wrongPartLabels = listOf("电池簧片", "扬声器端子"),
        socketLabel = "调频轴插槽", calibrationLabel = "频率", targetBand = 45f..55f,
        diagnosisInstruction = "指向桌上的后盖或调谐钮，扣扳机或捏合。比较灯和声音，再按台上的试机开关。",
        sortingInstruction = "哪件零件能解释指针没动、灯却一直亮着？",
        installationInstruction = "将调频旋钮放入调频轴插槽。",
        calibrationInstruction = "慢慢扫过刻度，听节目声从杂音中浮出来。回到红线附近最清楚的位置，松手，再按试机开关。",
        testLabel = "测试信号", result = "红线对准刻度。“今日满潮，六点四十分。”岚姐一字不落地听完了。",
        wrongPartEvidence = listOf("压紧后盖时电源灯没有变化。再想想转动旋钮时指针停在哪里。",
            "扬声器能完整放出红线处的报潮声。转动旋钮时，哪两个部件应该一起动？"),
        observations = mapOf(
            RepairProbe.PressCover to "压紧、松开，电源灯始终亮着。报潮声还是夹着杂音。",
            RepairProbe.SweepDial to "旋钮经过红线时空转了一截，指针没动。轻轻捏紧轴套，播报又清楚了。",
        ),
        asset = RepairThemeAsset("repair-workshop", "Scenes/Hi", "radio_tuning_knob", "radio_slot", "radio_body", RepairMechanism.Radio),
    )
    val lamp = RepairTheme(
        id = "lamp", title = "暖灯重亮", itemLabel = "复古台灯",
        instruction = "更换灯座接点，校准接触与亮度，让台灯稳定发光。",
        partLabel = "灯座接点", wrongPartLabels = listOf("调频旋钮", "时钟校时齿轮"),
        socketLabel = "灯座接点插槽", calibrationLabel = "亮度 / 接触校准", targetBand = 65f..75f,
        diagnosisInstruction = "按台上的试机开关，看看灯座通电时有什么反应。",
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
        diagnosisInstruction = "按台上的试机开关，听听节拍，看看机芯。",
        sortingInstruction = "从零件盘中挑出时钟校时齿轮。",
        installationInstruction = "将校时齿轮放入机芯插槽。",
        calibrationInstruction = "把走时校准值调到 25–35，保持稳定 0.8 秒，再测试节拍。",
        testLabel = "测试走时", result = "节拍稳定，时钟重新准确走时。",
        asset = RepairThemeAsset("clock-workshop", "Scenes/Clock", "clock_gear", "clock_gear_slot", "clock_case_back", RepairMechanism.Clock, hand = "clock_hands"),
    )
    val radioContact = RepairTheme(
        id = "radio_contact", title = "松手就静音", itemLabel = "鱼摊收音机",
        instruction = "岚姐平常用一只手压住后盖收听报潮。今天她要腾出这只手给鱼过秤。",
        partLabel = "电池簧片", wrongPartLabels = listOf("调频旋钮", "扬声器端子"),
        socketLabel = "电池槽触点", calibrationLabel = "簧片预紧力", targetBand = 35f..45f,
        diagnosisInstruction = "点后盖试压，再点调谐钮试转。留意声音消失时电源灯的变化。",
        sortingInstruction = "松开后盖时灯和声音一起消失。哪件零件能解释这两个现象？",
        installationInstruction = "把铜簧片的弯头对准电池槽触点，推到底。",
        calibrationInstruction = "把簧片预紧力调到 35–45，保持 0.8 秒，再松手试机。",
        testLabel = "松手试机", result = "后盖松开，报潮声仍在。岚姐腾出双手，把鱼筐端上了秤。",
        wrongPartEvidence = listOf("指针能顺着旋钮走到红线；留意松手时跟着声音一起消失的电源灯。",
            "单独的扬声器故障不会让电源灯熄灭。试着回忆手压住后盖时的变化。"),
        observations = mapOf(
            RepairProbe.PressCover to "压住后盖，电源灯和报潮声一起回来。手一松，灯灭了，声音也断了。",
            RepairProbe.SweepDial to "指针顺着刻度移动；拧到红线也没声音。电源灯一直没亮。",
        ),
        asset = RepairThemeAsset("repair-workshop", "Scenes/Hi", "radio_contact_spring", "radio_contact_socket", "radio_body", RepairMechanism.Radio),
    )
    val reel = RepairTheme(
        id = "reel", title = "吃力才打滑", itemLabel = "旧式卷线器",
        instruction = "岚姐说，昨晚那条鱼往外海一窜，手柄还在转，线却一寸没收回来。",
        partLabel = "泄力垫片", wrongPartLabels = listOf("手柄轴套", "过线环"),
        socketLabel = "线杯主轴", calibrationLabel = "泄力预紧力", targetBand = 55f..65f,
        diagnosisInstruction = "先空摇手柄，再拖动桌边的握柄。轻拉一次、重拉一次，每次松手，观察表针和线杯。",
        sortingInstruction = "无负载时传动正常，受力时线杯倒转。挑出控制线杯摩擦力的部件。",
        installationInstruction = "把新的泄力垫片套上线杯主轴。",
        calibrationInstruction = "调整泄力后回放两笔原样载荷：轻拉须咬合，重拉须平顺让线。",
        testLabel = "回放原样载荷", result = "轻拉咬合，重拉平顺让线。岚姐在手柄上绕好钓线：“今晚再碰到它，能收回来了。”",
        wrongPartEvidence = listOf("空摇时手柄和线杯传动正常，只有加上负载后线杯才倒转。",
            "拉力计已经测到线上的拉力；倒转的是线杯。找一找提供摩擦力的部件。"),
        observations = mapOf(
            RepairProbe.FreeSpin to "空摇三圈，线杯每圈都跟得上。手柄轴没有卡顿。",
            RepairProbe.PullLine to "挂上拉力计，指针刚升起就跌回。手柄仍在转，线杯却向后滑。",
        ),
        acceptanceProbe = RepairProbe.PullLine,
        asset = RepairThemeAsset("clock-workshop", "Scenes/Clock", "reel_drag_washer", "reel_spindle", "reel_chassis", RepairMechanism.Reel),
    )
    val all: List<RepairTheme> = listOf(radio, lamp, clock, radioContact, reel).also { validatePlayableCatalog(it) }
    fun validatePlayableCatalog(themes: List<RepairTheme>) {
        require(themes.isNotEmpty() && themes.map { it.id }.distinct().size == themes.size)
        require(themes.all { it.asset != null }) { "Every selectable repair needs an authored asset binding" }
    }
    fun byId(id: String): RepairTheme? = all.firstOrNull { it.id == id }
}
