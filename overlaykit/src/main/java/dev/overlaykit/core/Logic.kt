package dev.overlaykit.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

// ---------------------------------------------------------------------------------------------
// Options (dropdowns, segmented controls, multi-select)
// ---------------------------------------------------------------------------------------------

data class Option(
    val id: String,
    val label: String,
    val description: String? = null,
    val enabled: Boolean = true,
    val disabledReason: String? = null,
    val group: String? = null,
    val keywords: List<String> = emptyList(),
)

enum class InvalidSelectionPolicy {
    /** Keep the selected ID but show it as unavailable until the adapter reconciles it. */
    MARK_UNAVAILABLE,
    /** Drop the missing ID from the local draft only (never submits a replacement). */
    CLEAR_DRAFT,
}

data class Reconciled(val selected: Set<String>, val missing: Set<String>)

object OptionLogic {
    fun validate(options: List<Option>): List<String> {
        val errors = ArrayList<String>()
        val seen = HashSet<String>()
        for (o in options) {
            if (o.id.isBlank()) errors += "Option with blank id"
            if (!seen.add(o.id)) errors += "Duplicate option id '${o.id}'"
        }
        return errors
    }

    /**
     * Preserves selection by stable ID when options are replaced at runtime.
     * Never auto-selects the first option.
     */
    fun reconcile(selected: Set<String>, newOptions: List<Option>, policy: InvalidSelectionPolicy): Reconciled {
        val ids = newOptions.mapTo(HashSet()) { it.id }
        val missing = selected.filterNotTo(LinkedHashSet()) { it in ids }
        val kept = when (policy) {
            InvalidSelectionPolicy.MARK_UNAVAILABLE -> selected
            InvalidSelectionPolicy.CLEAR_DRAFT -> selected.filterTo(LinkedHashSet()) { it in ids }
        }
        return Reconciled(kept, missing)
    }

    /** Case-insensitive search ranked: label prefix > word prefix > label contains > keyword/description. */
    fun filter(options: List<Option>, query: String): List<Option> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return options
        return options.mapNotNull { o ->
            val label = o.label.lowercase()
            val score = when {
                label.startsWith(q) -> 0
                label.split(' ', '-', '_').any { it.startsWith(q) } -> 1
                label.contains(q) -> 2
                o.keywords.any { it.lowercase().contains(q) } -> 3
                o.description?.lowercase()?.contains(q) == true -> 4
                else -> -1
            }
            if (score < 0) null else score to o
        }.sortedBy { it.first }.map { it.second }
    }
}

// ---------------------------------------------------------------------------------------------
// Numeric rules
// ---------------------------------------------------------------------------------------------

sealed interface NumberParse {
    data class Valid(val value: Double) : NumberParse
    /** Incomplete but potentially valid text, e.g. "-" or "1." while typing. Keep as draft. */
    data class Partial(val text: String) : NumberParse
    data class Invalid(val reason: String) : NumberParse
}

data class NumericSpec(
    val min: Double,
    val max: Double,
    val step: Double = 0.0,
    val precision: Int = autoPrecision(step),
    val unit: String? = null,
    val integerOnly: Boolean = false,
) {
    init {
        require(min.isFinite() && max.isFinite()) { "Range must be finite" }
        require(min < max) { "Range min ($min) must be < max ($max)" }
        require(step.isFinite() && step >= 0.0) { "Step must be finite and >= 0" }
        require(step <= (max - min)) { "Step larger than range" }
        require(precision in 0..10) { "Precision must be 0..10" }
    }

    val effectivePrecision: Int get() = if (integerOnly) 0 else precision

    fun clamp(v: Double): Double = if (v.isNaN()) min else v.coerceIn(min, max)

    fun snap(v: Double): Double {
        val c = clamp(v)
        val stepped = if (step > 0.0) {
            val n = ((c - min) / step).roundToLong()
            clamp(min + n * step)
        } else c
        return round(stepped, effectivePrecision)
    }

    fun validate(v: Double): String? = when {
        !v.isFinite() -> "Not a valid number"
        v < min || v > max -> "Must be between ${format(min)} and ${format(max)}"
        integerOnly && v != Math.floor(v) -> "Must be a whole number"
        else -> null
    }

    fun format(v: Double, withUnit: Boolean = false): String {
        val text = if (!v.isFinite()) "—" else
            BigDecimal.valueOf(v).setScale(effectivePrecision, RoundingMode.HALF_UP).stripTrailingZerosIfInt(effectivePrecision)
        return if (withUnit && unit != null) "$text $unit" else text
    }

    fun parse(raw: String): NumberParse {
        var t = raw.trim()
        if (t.isEmpty() || t == "-" || t == "+" || t == "." || t == "-." || t == "+.") return NumberParse.Partial(t)
        if (t.length > 40) return NumberParse.Invalid("Too long")
        if (!t.contains('.') && t.count { it == ',' } == 1) t = t.replace(',', '.')
        if (!NUMBER_RE.matches(t)) return NumberParse.Invalid("Not a number")
        val v = t.toDoubleOrNull() ?: return NumberParse.Invalid("Not a number")
        if (!v.isFinite()) return NumberParse.Invalid("Number too large")
        return validate(v)?.let { NumberParse.Invalid(it) } ?: NumberParse.Valid(v)
    }

    /** Number of discrete positions for a slider track. */
    val progressSteps: Int
        get() = if (step > 0.0) min(10_000, max(1, ((max - min) / step).roundToLong().toInt())) else 1000

    fun toProgress(v: Double): Int = (((clamp(v) - min) / (max - min)) * progressSteps).roundToLong().toInt()

    fun fromProgress(p: Int): Double = snap(min + (p.coerceIn(0, progressSteps).toDouble() / progressSteps) * (max - min))

    companion object {
        private val NUMBER_RE = Regex("^[+-]?(\\d+\\.?\\d*|\\.\\d+)([eE][+-]?\\d{1,3})?$")

        fun autoPrecision(step: Double): Int {
            if (step <= 0.0) return 2
            if (step == Math.floor(step)) return 0
            val s = BigDecimal(step.toString()).stripTrailingZeros()
            return s.scale().coerceIn(0, 6)
        }

        private fun round(v: Double, precision: Int): Double =
            BigDecimal.valueOf(v).setScale(precision, RoundingMode.HALF_UP).toDouble()

        private fun BigDecimal.stripTrailingZerosIfInt(precision: Int): String =
            if (precision == 0) toBigInteger().toString() else toPlainString()
    }
}

// ---------------------------------------------------------------------------------------------
// Color math (ARGB ints; hex text is #RRGGBB or #RRGGBBAA — alpha LAST, unlike Android's ARGB int)
// ---------------------------------------------------------------------------------------------

object ColorMath {
    fun alpha(c: Int) = (c ushr 24) and 0xFF
    fun red(c: Int) = (c shr 16) and 0xFF
    fun green(c: Int) = (c shr 8) and 0xFF
    fun blue(c: Int) = c and 0xFF
    fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        (a.coerceIn(0, 255) shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    fun withAlpha(c: Int, a: Int) = argb(a, red(c), green(c), blue(c))

    /** Returns [h 0..360), s 0..1, v 0..1. */
    fun toHsv(c: Int): FloatArray {
        val r = red(c) / 255f
        val g = green(c) / 255f
        val b = blue(c) / 255f
        val mx = maxOf(r, g, b)
        val mn = minOf(r, g, b)
        val d = mx - mn
        var h = when {
            d == 0f -> 0f
            mx == r -> 60f * (((g - b) / d) % 6f)
            mx == g -> 60f * (((b - r) / d) + 2f)
            else -> 60f * (((r - g) / d) + 4f)
        }
        if (h < 0f) h += 360f
        val s = if (mx == 0f) 0f else d / mx
        return floatArrayOf(h, s, mx)
    }

    fun fromHsv(h: Float, s: Float, v: Float, alpha: Int = 255): Int {
        val hh = ((h % 360f) + 360f) % 360f
        val ss = s.coerceIn(0f, 1f)
        val vv = v.coerceIn(0f, 1f)
        val c = vv * ss
        val x = c * (1 - abs((hh / 60f) % 2f - 1))
        val m = vv - c
        val (r, g, b) = when {
            hh < 60 -> Triple(c, x, 0f)
            hh < 120 -> Triple(x, c, 0f)
            hh < 180 -> Triple(0f, c, x)
            hh < 240 -> Triple(0f, x, c)
            hh < 300 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        fun ch(f: Float) = Math.round((f + m) * 255f)
        return argb(alpha, ch(r), ch(g), ch(b))
    }

    fun parseHex(text: String): Int? {
        var t = text.trim()
        if (t.startsWith("#")) t = t.substring(1)
        if (t.length != 6 && t.length != 8) return null
        if (!t.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        val rgb = t.substring(0, 6).toInt(16)
        val a = if (t.length == 8) t.substring(6, 8).toInt(16) else 0xFF
        return (a shl 24) or rgb
    }

    fun toHex(c: Int, includeAlpha: Boolean): String {
        val rgb = String.format(Locale.ROOT, "#%02X%02X%02X", red(c), green(c), blue(c))
        return if (includeAlpha) rgb + String.format(Locale.ROOT, "%02X", alpha(c)) else rgb
    }

    private fun channel(v: Int): Double {
        val s = v / 255.0
        return if (s <= 0.04045) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
    }

    /** WCAG 2.x relative luminance (opaque colors). */
    fun luminance(c: Int): Double = 0.2126 * channel(red(c)) + 0.7152 * channel(green(c)) + 0.0722 * channel(blue(c))

    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /** Source-over composite of [fg] (with alpha) onto opaque [bg]. */
    fun compositeOver(fg: Int, bg: Int): Int {
        val a = alpha(fg) / 255.0
        fun mix(f: Int, b: Int) = Math.round(f * a + b * (1 - a)).toInt()
        return argb(255, mix(red(fg), red(bg)), mix(green(fg), green(bg)), mix(blue(fg), blue(bg)))
    }
}

// ---------------------------------------------------------------------------------------------
// Geometry
// ---------------------------------------------------------------------------------------------

data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

data class Placement(val x: Int, val y: Int, val width: Int, val height: Int)

/** Orientation-independent persisted position: fraction of the free travel range on each axis. */
data class NormalizedPos(val fx: Float, val fy: Float)

object Geometry {
    fun clampSize(w: Int, h: Int, minW: Int, minH: Int, bounds: Box): Pair<Int, Int> {
        val bw = max(1, bounds.width)
        val bh = max(1, bounds.height)
        return w.coerceIn(min(minW, bw), bw) to h.coerceIn(min(minH, bh), bh)
    }

    fun clampPosition(x: Int, y: Int, w: Int, h: Int, bounds: Box): Pair<Int, Int> {
        val maxX = max(bounds.left, bounds.right - w)
        val maxY = max(bounds.top, bounds.bottom - h)
        return x.coerceIn(bounds.left, maxX) to y.coerceIn(bounds.top, maxY)
    }

    /** Snaps horizontally to whichever edge is nearer. */
    fun snapToNearestEdge(x: Int, w: Int, bounds: Box): Int {
        val leftDist = x - bounds.left
        val rightDist = bounds.right - (x + w)
        return if (leftDist <= rightDist) bounds.left else max(bounds.left, bounds.right - w)
    }

    /** Snaps to an edge only when within [threshold] px of it. */
    fun magnetX(x: Int, w: Int, bounds: Box, threshold: Int): Int = when {
        x - bounds.left <= threshold -> bounds.left
        bounds.right - (x + w) <= threshold -> max(bounds.left, bounds.right - w)
        else -> x
    }

    fun normalize(x: Int, y: Int, w: Int, h: Int, bounds: Box): NormalizedPos {
        val tx = bounds.width - w
        val ty = bounds.height - h
        val fx = if (tx <= 0) 0f else ((x - bounds.left).toFloat() / tx).coerceIn(0f, 1f)
        val fy = if (ty <= 0) 0f else ((y - bounds.top).toFloat() / ty).coerceIn(0f, 1f)
        return NormalizedPos(fx, fy)
    }

    fun denormalize(pos: NormalizedPos, w: Int, h: Int, bounds: Box): Pair<Int, Int> {
        val x = bounds.left + Math.round(max(0, bounds.width - w) * pos.fx.coerceIn(0f, 1f))
        val y = bounds.top + Math.round(max(0, bounds.height - h) * pos.fy.coerceIn(0f, 1f))
        return clampPosition(x, y, w, h, bounds)
    }

    /** Places a popup below [anchor], flipping above when there is no room, then clamps into [bounds]. */
    fun anchor(anchor: Box, popupW: Int, popupH: Int, bounds: Box, gap: Int): Placement {
        val w = min(popupW, bounds.width)
        val h = min(popupH, bounds.height)
        val below = anchor.bottom + gap
        val above = anchor.top - gap - h
        val y = when {
            below + h <= bounds.bottom -> below
            above >= bounds.top -> above
            else -> bounds.bottom - h
        }
        val (cx, cy) = clampPosition(anchor.left, y, w, h, bounds)
        return Placement(cx, cy, w, h)
    }
}

// ---------------------------------------------------------------------------------------------
// Presentation (one dimension of the orthogonal window state)
// ---------------------------------------------------------------------------------------------

enum class Presentation { HIDDEN, BUBBLE, MINI, MAIN }
enum class MinimizeTarget { MINI, BUBBLE }
enum class RestoreTarget { LAST_USED, MAIN, MINI }

data class Transition(val from: Presentation, val to: Presentation)

class PresentationMachine(
    var minimizeTarget: MinimizeTarget = MinimizeTarget.MINI,
    var bubbleTapTarget: RestoreTarget = RestoreTarget.LAST_USED,
    initial: Presentation = Presentation.HIDDEN,
) {
    var current: Presentation = initial
        private set
    /** Last expanded surface (MAIN or MINI), used by Bubble tap. */
    var lastExpanded: Presentation = Presentation.MAIN
        private set
    /** Last visible presentation, used when restoring from HIDDEN. */
    var lastVisible: Presentation = Presentation.MAIN
        private set

    fun minimize() = go(if (minimizeTarget == MinimizeTarget.MINI) Presentation.MINI else Presentation.BUBBLE)
    fun collapse() = go(Presentation.BUBBLE)
    fun restoreMain() = go(Presentation.MAIN)
    fun openMini() = go(Presentation.MINI)
    fun hide() = go(Presentation.HIDDEN)
    fun bubbleTap() = go(
        when (bubbleTapTarget) {
            RestoreTarget.LAST_USED -> lastExpanded
            RestoreTarget.MAIN -> Presentation.MAIN
            RestoreTarget.MINI -> Presentation.MINI
        }
    )
    /** Restore from HIDDEN (launcher/notification). No-op when already visible. */
    fun show() = go(if (current == Presentation.HIDDEN) lastVisible else current)

    /** Restores persisted memory without performing a transition. */
    fun restoreMemory(lastExpanded: Presentation?, lastVisible: Presentation?) {
        if (lastExpanded == Presentation.MAIN || lastExpanded == Presentation.MINI) this.lastExpanded = lastExpanded
        if (lastVisible != null && lastVisible != Presentation.HIDDEN) this.lastVisible = lastVisible
    }

    private fun go(to: Presentation): Transition {
        val from = current
        if (to == Presentation.MAIN || to == Presentation.MINI) lastExpanded = to
        if (to != Presentation.HIDDEN) lastVisible = to
        current = to
        return Transition(from, to)
    }
}
