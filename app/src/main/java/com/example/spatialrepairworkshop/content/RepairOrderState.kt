package com.example.spatialrepairworkshop.content

/**
 * Reusable phase-driven repair order state machine shared by all repair recipes.
 *
 * Legal phase progression is strictly:
 *   Diagnostic → PartsSorted → PartInstalled → Tuning → Tested
 *
 * The reducer refuses any action that would skip a phase or move backward (except
 * [RepairAction.Reset]). See [reduceRepairOrder] for details.
 */

data class RepairOrder(
    val id: String,
    val title: String,
    val instruction: String,
)

/** Ordered repair phases. Do not reorder — [RepairOrderProgress.phase] uses ordinal. */
enum class RepairPhase { Diagnostic, PartsSorted, PartInstalled, Tuning, Tested }

private val PHASE_ORDER = RepairPhase.entries

private fun RepairPhase.next(): RepairPhase? =
    PHASE_ORDER.getOrNull(ordinal + 1)

private fun RepairPhase.isBefore(other: RepairPhase): Boolean = ordinal < other.ordinal

private const val DEFAULT_TARGET_BAND_MIN = 45f
private const val DEFAULT_TARGET_BAND_MAX = 55f
private const val DEFAULT_TUNING_VALUE = 0f
private const val TUNING_MIN = 0f
private const val TUNING_MAX = 100f

/** Full progress snapshot for one repair order. */
data class RepairOrderProgress(
    val orderIndex: Int = 0,
    val phase: RepairPhase = RepairPhase.Diagnostic,
    /** Current tuning knob value, clamped to [0, 100]. */
    val tuningValue: Float = DEFAULT_TUNING_VALUE,
    /** Inclusive target band that [tuningValue] must fall within for a successful test. */
    val targetBand: ClosedFloatingPointRange<Float> =
        DEFAULT_TARGET_BAND_MIN..DEFAULT_TARGET_BAND_MAX,
    /** Cumulative wrong-pick, wrong-position or failed-test count for scoring. */
    val errorCount: Int = 0,
    /** Zero keeps the original button-test API; theme recipes opt into an 800 ms dwell. */
    val requiredStableMillis: Long = 0L,
    /** Run-local observation; never restored from disk or carried across theme switches. */
    val stableTuningMillis: Long = 0L,
    val observedProbes: Set<RepairProbe> = emptySet(),
) {
    val isComplete: Boolean get() = phase == RepairPhase.Tested

    val isCalibrationStable: Boolean get() = isTuningOnTarget() &&
        stableTuningMillis >= requiredStableMillis.coerceAtLeast(0L)

    /** Returns true iff [tuningValue] lies inside [targetBand]. */
    fun isTuningOnTarget(): Boolean =
        tuningValue in targetBand

    /** Returns [tuningValue] clamped to the legal knob range. */
    private fun clampTuning(v: Float): Float =
        if (v.isNaN()) tuningValue else v.coerceIn(TUNING_MIN, TUNING_MAX)

    /**
     * Returns a new copy with [tuningValue] set to [v] (clamped), plus [targetBand]
     * and [errorCount] preserved. Other phases may call this too (it's just a value
     * clamp) but [RepairAction.SetTuning] only applies at [RepairPhase.Tuning].
     */
    fun copyTuning(v: Float): RepairOrderProgress {
        val next = clampTuning(v)
        return copy(tuningValue = next,
            stableTuningMillis = if (next == tuningValue) stableTuningMillis else 0L)
    }
}

/**
 * All actions the reducer understands. Only [RepairAction.Reset] can jump phases;
 * every other action is phase-gated in [reduceRepairOrder].
 */
sealed interface RepairAction {
    /** Complete the diagnostic step. Legal from [RepairPhase.Diagnostic]. */
    data object CompleteDiagnosis : RepairAction
    data class Probe(val probe: RepairProbe) : RepairAction

    /** Confirm correct parts are sorted/picked. Legal from [RepairPhase.PartsSorted]. */
    data object SortParts : RepairAction

    /** Confirm the correct part has been installed on the socket. Legal from [RepairPhase.PartInstalled]. */
    data object InstallPart : RepairAction

    /** Update the tuning knob value. Legal from [RepairPhase.Tuning]. Clamped internally. */
    data class SetTuning(val value: Float) : RepairAction

    /** Caller supplies elapsed monotonic time while continuously on target. No real-time deadline. */
    data class AdvanceTuningDwell(val elapsedMillis: Long) : RepairAction

    /** Clear stability observation when the app pauses or continuous observation is interrupted. */
    data object ResetTuningDwell : RepairAction

    /** Explicit selection is independent of completion; workshop state resumes the selected repair. */
    data class SelectOrder(val orderIndex: Int) : RepairAction
    data class SelectTheme(val themeId: String) : RepairAction

    /**
     * Execute the "test" button. Legal from [RepairPhase.Tuning].
     * If [RepairOrderProgress.isCalibrationStable] the phase advances to
     * [RepairPhase.Tested]; otherwise [errorCount] increments and the phase
     * does NOT change.
     */
    data object Test : RepairAction

    /** Move to the next order (or wrap) only after completing the current repair. */
    data object StartNextOrder : RepairAction

    /** Reset the active repair; workshop completion history survives replay. */
    data object Reset : RepairAction
}

/**
 * Pure reducer for repair order state transitions.
 *
 * Invariants enforced here:
 *   - Phase advances by at most one step per call; skipping is rejected (state returned unchanged).
 *   - Tuning is only writable while in [RepairPhase.Tuning].
 *   - A [RepairAction.Test] call only succeeds when the current [RepairOrderProgress.tuningValue]
 *     lies inside [RepairOrderProgress.targetBand] with the required dwell; otherwise errorCount increments but no phase
 *     change happens.
 *   - [RepairAction.Reset] returns the canonical starting state for the current order.
 *
 * @param progress  Current progress.
 * @param action    The action to apply.
 * @param orderCount Total number of orders, used by [RepairAction.StartNextOrder] for wrap.
 * @param newTargetBand Optional target band to set when [RepairAction.StartNextOrder] advances to
 *                      the next order. Null keeps the default band.
 */
fun reduceRepairOrder(
    progress: RepairOrderProgress,
    action: RepairAction,
    orderCount: Int,
    newTargetBand: ClosedFloatingPointRange<Float>? = null,
    theme: RepairTheme? = null,
): RepairOrderProgress {
    require(orderCount > 0) { "orderCount must be positive" }
    return when (action) {
        RepairAction.Reset ->
            RepairOrderProgress(
                orderIndex = progress.orderIndex.coerceIn(0, orderCount - 1),
                phase = RepairPhase.Diagnostic,
                tuningValue = DEFAULT_TUNING_VALUE,
                targetBand = newTargetBand ?: DEFAULT_TARGET_BAND_MIN..DEFAULT_TARGET_BAND_MAX,
                errorCount = 0,
                requiredStableMillis = progress.requiredStableMillis,
            )

        RepairAction.StartNextOrder -> {
            if (!progress.isComplete) return progress
            val nextIndex = (progress.orderIndex + 1) % orderCount
            RepairOrderProgress(
                orderIndex = nextIndex,
                phase = RepairPhase.Diagnostic,
                tuningValue = DEFAULT_TUNING_VALUE,
                targetBand = newTargetBand ?: DEFAULT_TARGET_BAND_MIN..DEFAULT_TARGET_BAND_MAX,
                errorCount = 0,
                requiredStableMillis = progress.requiredStableMillis,
            )
        }

        is RepairAction.SelectOrder ->
            if (action.orderIndex in 0 until orderCount && action.orderIndex != progress.orderIndex) {
                RepairOrderProgress(orderIndex = action.orderIndex,
                    targetBand = newTargetBand ?: DEFAULT_TARGET_BAND_MIN..DEFAULT_TARGET_BAND_MAX,
                    requiredStableMillis = progress.requiredStableMillis)
            } else progress

        is RepairAction.SelectTheme -> progress // Stable ID selection belongs to the workshop reducer.

        RepairAction.ResetTuningDwell -> progress.copy(stableTuningMillis = 0L)

        is RepairAction.AdvanceTuningDwell ->
            if (progress.phase == RepairPhase.Tuning && progress.isTuningOnTarget() &&
                action.elapsedMillis > 0L) {
                val required = progress.requiredStableMillis.coerceAtLeast(0L)
                val stable = progress.stableTuningMillis.coerceIn(0L, required)
                progress.copy(stableTuningMillis = stable + action.elapsedMillis.coerceAtMost(required - stable))
            } else progress

        is RepairAction.Probe -> when {
            theme == null || action.probe !in theme.observations -> progress
            progress.phase == RepairPhase.Diagnostic ->
                progress.copy(observedProbes = progress.observedProbes + action.probe)
            progress.phase == RepairPhase.Tuning && action.probe == theme.acceptanceProbe ->
                progress.testCalibration()
            else -> progress
        }

        RepairAction.CompleteDiagnosis ->
            if (progress.phase == RepairPhase.Diagnostic &&
                progress.observedProbes.containsAll(theme?.probes.orEmpty())) {
                progress.copy(phase = RepairPhase.PartsSorted)
            } else {
                progress
            }

        RepairAction.SortParts ->
            if (progress.phase == RepairPhase.PartsSorted) {
                progress.copy(phase = RepairPhase.PartInstalled)
            } else {
                progress
            }

        RepairAction.InstallPart ->
            if (progress.phase == RepairPhase.PartInstalled) {
                progress.copy(phase = RepairPhase.Tuning)
            } else {
                progress
            }

        is RepairAction.SetTuning ->
            if (progress.phase == RepairPhase.Tuning) {
                progress.copyTuning(action.value)
            } else {
                progress
            }

        RepairAction.Test ->
            if (progress.phase == RepairPhase.Tuning && theme?.acceptanceProbe == null)
                progress.testCalibration() else progress
    }
}

private fun RepairOrderProgress.testCalibration(): RepairOrderProgress =
    if (isCalibrationStable) copy(phase = RepairPhase.Tested)
    else copy(errorCount = if (errorCount == Int.MAX_VALUE) Int.MAX_VALUE else errorCount + 1)

// ---------- SharedPreferences codec with graceful migration ----------

private const val PREF_VERSION = 2
private const val PREF_SEP = ':'

/** v2 preserves the original six fields; v3 appends required dwell, omitting transient observation. */
fun RepairOrderProgress.toPreferenceValue(): String {
    val phaseOrd = phase.ordinal
    val bandMin = targetBand.start
    val bandMax = targetBand.endInclusive
    return buildString {
        append("v")
        append(if (observedProbes.isNotEmpty()) 4 else if (requiredStableMillis > 0L) 3 else PREF_VERSION)
        append(PREF_SEP)
        append(orderIndex)
        append(PREF_SEP)
        append(phaseOrd)
        append(PREF_SEP)
        append(tuningValue)
        append(PREF_SEP)
        append(bandMin)
        append(PREF_SEP)
        append(bandMax)
        append(PREF_SEP)
        append(errorCount)
        if (requiredStableMillis > 0L || observedProbes.isNotEmpty()) {
            append(PREF_SEP)
            append(requiredStableMillis.coerceIn(0L, 60_000L))
        }
        if (observedProbes.isNotEmpty()) {
            append(PREF_SEP)
            append(observedProbes.map { it.name }.sorted().joinToString(","))
        }
    }
}

/**
 * Parse a persisted preference value back to [RepairOrderProgress].
 *
 * Tolerates all of the following:
 *   - Null / blank → returns fresh default.
 *   - v2 format → full recovery; v3 also restores the dwell requirement, with observation reset.
 *   - v1 format (legacy "orderIndex:completed") → [RepairPhase.Tested] iff completed,
 *     otherwise [RepairPhase.Diagnostic], with default tuning/target/error values.
 *   - Garbage / partially-malformed → defaults for bad fields, only persists what we can read.
 */
fun repairOrderFromPreference(
    value: String?,
    orderCount: Int,
): RepairOrderProgress {
    if (value.isNullOrBlank() || orderCount <= 0) return RepairOrderProgress()

    val trimmed = value.trim()
    if (trimmed.startsWith("v3$PREF_SEP") || trimmed.startsWith("v4$PREF_SEP")) {
        val parts = trimmed.split(PREF_SEP)
        return parseV2("v2:" + parts.drop(1).take(6).joinToString(":"), orderCount)
            .copy(requiredStableMillis = parts.getOrNull(7)?.toLongOrNull()?.coerceIn(0L, 60_000L) ?: 0L,
                observedProbes = if (parts.first() == "v4") parseProbes(parts.getOrNull(8)) else emptySet())
    }
    if (trimmed.startsWith("v${PREF_VERSION}$PREF_SEP")) {
        return parseV2(trimmed, orderCount)
    }
    if (trimmed.startsWith("v") || trimmed.startsWith("workshop-")) return RepairOrderProgress()
    // Legacy v1 format (or some other colon-separated junk).
    return parseLegacy(trimmed, orderCount)
}

private fun parseV2(raw: String, orderCount: Int): RepairOrderProgress {
    val tail = raw.removePrefix("v${PREF_VERSION}$PREF_SEP")
    val parts = tail.split(PREF_SEP)
    // Expect 6 tokens after prefix. Short or long: tolerate, missing ones get defaults.
    val orderIndex = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, orderCount - 1) ?: 0
    val phaseOrd = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, PHASE_ORDER.size - 1) ?: 0
    val tuning = parts.getOrNull(2)?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(TUNING_MIN, TUNING_MAX) ?: DEFAULT_TUNING_VALUE
    val bandMin = parts.getOrNull(3)?.toFloatOrNull() ?: DEFAULT_TARGET_BAND_MIN
    val bandMax = parts.getOrNull(4)?.toFloatOrNull() ?: DEFAULT_TARGET_BAND_MAX
    val errorCount = parts.getOrNull(5)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
    // Sanity: bandMin must be <= bandMax, otherwise fall back to default band.
    val band = if (bandMin.isFinite() && bandMax.isFinite() && bandMin >= TUNING_MIN &&
        bandMax <= TUNING_MAX && bandMin <= bandMax) bandMin..bandMax else DEFAULT_TARGET_BAND_MIN..DEFAULT_TARGET_BAND_MAX
    return RepairOrderProgress(
        orderIndex = orderIndex,
        phase = PHASE_ORDER[phaseOrd],
        tuningValue = tuning,
        targetBand = band,
        errorCount = errorCount,
    )
}

/** Legacy "orderIndex:completed" format, or unknown garbage → safe default recovery. */
private fun parseLegacy(raw: String, orderCount: Int): RepairOrderProgress {
    val parts = raw.split(PREF_SEP)
    if (parts.isEmpty()) return RepairOrderProgress()
    val orderIndex = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, orderCount - 1) ?: 0
    val completed = parts.getOrNull(1) == "1"
    return RepairOrderProgress(
        orderIndex = orderIndex,
        phase = if (completed) RepairPhase.Tested else RepairPhase.Diagnostic,
        tuningValue = DEFAULT_TUNING_VALUE,
        targetBand = DEFAULT_TARGET_BAND_MIN..DEFAULT_TARGET_BAND_MAX,
        errorCount = 0,
    )
}

// ---------- Backward-compat shims for HomeStage.kt ----------
// HomeStage still references the original v1 symbols. These thin wrappers keep that file
// compiling without touching it, delegating to the new v2 state machine underneath.

/** Legacy v1 progress shape, kept only to keep HomeStage.kt compiling untouched. */
data class RepairProgress(
    val orderIndex: Int = 0,
    val completed: Boolean = false,
)

/**
 * Legacy reducer: mirrors the original v1 semantics. Uses the v2 machine as a source of truth
 * so phase gating still applies — InstallPart is only accepted at PartInstalled phase
 * (not Diagnostic/PartsSorted), which matches the original intent while being stricter.
 */
fun reduceRepairProgress(
    progress: RepairProgress,
    action: RepairAction,
    orderCount: Int,
): RepairProgress {
    require(orderCount > 0) { "orderCount must be positive" }
    val v2 = RepairOrderProgress(
        orderIndex = progress.orderIndex,
        phase = if (progress.completed) RepairPhase.Tested else RepairPhase.Diagnostic,
    )
    val next = when (action) {
        RepairAction.InstallPart -> reduceRepairOrder(v2, RepairAction.InstallPart, orderCount)
        RepairAction.StartNextOrder -> reduceRepairOrder(v2, RepairAction.StartNextOrder, orderCount)
        else -> v2 // other actions have no legacy equivalent; leave unchanged
    }
    return RepairProgress(
        orderIndex = next.orderIndex,
        completed = next.isComplete,
    )
}

fun RepairProgress.toPreferenceValue(): String =
    RepairOrderProgress(
        orderIndex = orderIndex,
        phase = if (completed) RepairPhase.Tested else RepairPhase.Diagnostic,
    ).toPreferenceValue()

fun repairProgressFromPreference(value: String?, orderCount: Int): RepairProgress {
    val v2 = repairOrderFromPreference(value, orderCount)
    return RepairProgress(orderIndex = v2.orderIndex, completed = v2.isComplete)
}

// ---------- Catalog-backed workshop state ----------

/** Durable completion history survives replay/reset; every theme has its own resumable repair. */
data class RepairWorkshopProgress(
    val selectedThemeId: String = RepairThemes.radio.id,
    val progressByTheme: Map<String, RepairOrderProgress> = RepairThemes.all.mapIndexed { index, theme ->
        theme.id to theme.freshProgress(index)
    }.toMap(),
    val completedThemeIds: Set<String> = emptySet(),
) {
    val currentProgress: RepairOrderProgress
        get() = progressByTheme[selectedThemeId] ?: RepairOrderProgress()

    fun completedCount(themes: List<RepairTheme> = RepairThemes.all): Int =
        themes.count { it.id in completedThemeIds || progressByTheme[it.id]?.isComplete == true }

    fun isCatalogComplete(themes: List<RepairTheme> = RepairThemes.all): Boolean =
        themes.isNotEmpty() && completedCount(themes) == themes.size
}

private fun validateCatalog(themes: List<RepairTheme>) {
    require(themes.isNotEmpty()) { "Repair catalog must not be empty" }
    require(themes.map { it.id }.distinct().size == themes.size) { "Repair theme IDs must be unique" }
}

private fun RepairWorkshopProgress.normalized(themes: List<RepairTheme>): RepairWorkshopProgress {
    validateCatalog(themes)
    val selected = selectedThemeId.takeIf { id -> themes.any { it.id == id } } ?: themes.first().id
    val repairs = progressByTheme.toMutableMap()
    themes.forEachIndexed { index, theme ->
        val saved = repairs[theme.id]
        repairs[theme.id] = saved?.copy(orderIndex = index, targetBand = theme.targetBand,
            requiredStableMillis = theme.stableDwellMillis) ?: theme.freshProgress(index)
    }
    return copy(selectedThemeId = selected, progressByTheme = repairs.toMap(),
        completedThemeIds = completedThemeIds + repairs.filterValues { it.isComplete }.keys)
}

/**
 * Catalog authority supplies bands and dwell requirements; the single-order API remains reusable.
 * SelectOrder/SelectTheme resume saved repairs. StartNextOrder requires completion and resumes
 * the next theme. Reset replays only the active theme, retaining the durable completion ledger.
 * Supply AdvanceTuningDwell with foreground elapsed monotonic milliseconds (a coarse timer is
 * sufficient). Dispatch ResetTuningDwell on pause/interruption; no deadline or
 * device access is hidden in this reducer. Changing a value or selecting a theme resets dwell.
 */
fun reduceRepairWorkshop(
    progress: RepairWorkshopProgress,
    action: RepairAction,
    themes: List<RepairTheme> = RepairThemes.all,
): RepairWorkshopProgress {
    val state = progress.normalized(themes)
    val current = state.currentProgress
    val selectedIndex = themes.indexOfFirst { it.id == state.selectedThemeId }
    val nextIndex = when (action) {
        is RepairAction.SelectOrder -> action.orderIndex
        is RepairAction.SelectTheme -> themes.indexOfFirst { it.id == action.themeId }
        RepairAction.StartNextOrder -> {
            if (!current.isComplete) return state
            (selectedIndex + 1) % themes.size
        }
        else -> null
    }
    if (nextIndex != null) {
        if (nextIndex !in themes.indices || nextIndex == selectedIndex) return state
        val id = themes[nextIndex].id
        // Time spent on another theme is never credited as continuous calibration stability.
        return state.copy(selectedThemeId = id, progressByTheme = state.progressByTheme +
            (state.selectedThemeId to current.copy(stableTuningMillis = 0L)) +
            (id to state.progressByTheme.getValue(id).copy(stableTuningMillis = 0L)))
    }
    val theme = themes[selectedIndex]
    val next = reduceRepairOrder(current, action, themes.size, theme.targetBand, theme)
    return state.copy(progressByTheme = state.progressByTheme + (theme.id to next),
        completedThemeIds = if (next.isComplete) state.completedThemeIds + theme.id else state.completedThemeIds)
}

/**
 * One preference string writes selection, snapshots and completion ledger together. IDs are
 * validated delimiter-free keys; sorting makes encoding deterministic. Dwell is transient and
 * deliberately omitted: reopening the app requires a fresh continuous stability observation.
 * Store this entire value under one preference key; the host owns atomic storage/lifecycle.
 */
fun RepairWorkshopProgress.toPreferenceValue(): String = buildString {
    val keyPattern = Regex("[a-z][a-z0-9_-]*")
    require(selectedThemeId.matches(keyPattern) && completedThemeIds.all { it.matches(keyPattern) })
    append("workshop-v1|")
    append(selectedThemeId)
    append('|')
    append((completedThemeIds + progressByTheme.filterValues { it.isComplete }.keys).sorted().joinToString(","))
    progressByTheme.toSortedMap().forEach { (id, repair) ->
        require(id.matches(Regex("[a-z][a-z0-9_-]*"))) { "Invalid saved theme ID" }
        append('|')
        append(id)
        append('=')
        append(repair.toPreferenceValue())
    }
}

/** Recover valid records independently; damaged records cannot complete a repair by clamping. */
fun repairWorkshopFromPreference(
    value: String?,
    themes: List<RepairTheme> = RepairThemes.all,
): RepairWorkshopProgress {
    validateCatalog(themes)
    val fresh = RepairWorkshopProgress(selectedThemeId = themes.first().id,
        progressByTheme = themes.mapIndexed { index, theme -> theme.id to theme.freshProgress(index) }.toMap())
    if (value.isNullOrBlank()) return fresh
    val raw = value.trim()
    if (!raw.startsWith("workshop-v1|")) {
        // Migrate the old single-order preference. Unknown versions fail closed.
        if (raw.startsWith("workshop-") || (raw.startsWith("v") &&
            !raw.startsWith("v2:") && !raw.startsWith("v3:") && !raw.startsWith("v4:"))) return fresh
        // Standalone saves predate ID-keyed catalogs. Their three historical indices are fixed.
        val legacyIds = listOf("radio", "lamp", "clock")
        val old = if (raw.startsWith("v2:") || raw.startsWith("v3:") || raw.startsWith("v4:")) {
            // Legacy snapshots identify a theme by index. Reject invalid indices before
            // the tolerant single-order decoder can clamp them onto another repair.
            if (raw.split(':').getOrNull(1)?.toIntOrNull() !in legacyIds.indices) return fresh
            parseWorkshopSnapshot(raw, legacyIds.size) ?: return fresh
        } else {
            if (!raw.matches(Regex("[0-9]+(?::[01])?")) ||
                raw.substringBefore(':').toIntOrNull() !in legacyIds.indices) return fresh
            repairOrderFromPreference(raw, legacyIds.size)
        }
        val index = themes.indexOfFirst { it.id == legacyIds[old.orderIndex] }
        if (index < 0) return fresh
        val theme = themes[index]
        val migrated = old.copy(orderIndex = index, targetBand = theme.targetBand,
            requiredStableMillis = theme.stableDwellMillis, stableTuningMillis = 0L)
        return fresh.copy(selectedThemeId = theme.id,
            progressByTheme = fresh.progressByTheme + (theme.id to migrated),
            completedThemeIds = if (old.isComplete) setOf(theme.id) else emptySet())
    }
    val tokens = raw.split('|')
    val keyPattern = Regex("[a-z][a-z0-9_-]*")
    val completed = tokens.getOrNull(2).orEmpty().split(',').filter { it.matches(keyPattern) }.toSet()
    val repairs = fresh.progressByTheme.toMutableMap()
    val seen = mutableSetOf<String>()
    tokens.drop(3).forEach { record ->
        val id = record.substringBefore('=')
        if (!id.matches(keyPattern) || !seen.add(id) || '=' !in record) return@forEach
        val encoded = record.substringAfter('=')
        val saved = parseWorkshopSnapshot(encoded, themes.size) ?: return@forEach
        repairs[id] = saved
    }
    return RepairWorkshopProgress(selectedThemeId = tokens.getOrNull(1).orEmpty(),
        progressByTheme = repairs.toMap(), completedThemeIds = completed).normalized(themes)
}


private fun parseProbes(encoded: String?): Set<RepairProbe> {
    val names = encoded.orEmpty().split(',')
    return RepairProbe.entries.filter { it.name in names }.toSet()
}

private fun parseWorkshopSnapshot(encoded: String, orderCount: Int): RepairOrderProgress? {
    val fields = encoded.split(':')
    val expectedFields = when (fields.first()) {
        "v2" -> 7
        "v3" -> 8
        "v4" -> 9
        else -> return null
    }
    if (fields.size != expectedFields) return null
    if (fields[1].toIntOrNull()?.let { it >= 0 } != true ||
        fields[2].toIntOrNull() !in RepairPhase.entries.indices ||
        fields[3].toFloatOrNull()?.let { it.isFinite() && it in 0f..100f } != true ||
        fields[4].toFloatOrNull()?.let { it.isFinite() && it in 0f..100f } != true ||
        fields[5].toFloatOrNull()?.let { it.isFinite() && it in 0f..100f } != true ||
        fields[4].toFloat() > fields[5].toFloat() ||
        fields[6].toIntOrNull()?.let { it >= 0 } != true ||
        (fields.size >= 8 && fields[7].toLongOrNull()?.let { it in 0L..60_000L } != true)) return null
    return repairOrderFromPreference(encoded, orderCount).copy(stableTuningMillis = 0L)
}
