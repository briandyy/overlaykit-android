package dev.overlaykit.core

/**
 * Semantic color tokens. Every shipped scheme defines all of them.
 *
 * Design direction ("quiet utility"): grouping by tone and spacing instead of borders,
 * one accent used only for state, opaque surfaces, no gradients/glow/glass.
 * Influences: HyperOS/miuix grouped cards and value-on-the-right rows; Material 3 tonal
 * surfaces, state layers and the outlined-off switch (for non-text contrast).
 */
data class ColorScheme(
    val id: String,
    val name: String,
    val isDark: Boolean,
    /** Panel (window) background. */
    val background: Int,
    /** Grouped row container sitting on [background]. */
    val card: Int,
    /** Floating menus and the selected tab/segment. */
    val raised: Int,
    /** Input fields, tracks and tonal buttons. */
    val sunken: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val textDisabled: Int,
    /** Accent fill (switch on, slider fill, primary button). Non-text: ≥ 3:1. */
    val accent: Int,
    /** Text/icons drawn on [accent]. ≥ 4.5:1. */
    val onAccent: Int,
    /** Accent-colored text on [background]/[card]/[sunken]. ≥ 4.5:1. */
    val accentText: Int,
    /** Hairline window edge (separates the panel from any host content). */
    val hairline: Int,
    /** Outlines that identify controls (off switch, checkbox, focus). ≥ 3:1. */
    val borderStrong: Int,
    val divider: Int,
    val pressed: Int,
    val scrim: Int,
    val success: Int,
    val warning: Int,
    val error: Int,
    val bubbleFill: Int,
    val bubbleIcon: Int,
) {
    // Back-compat aliases used by older call sites.
    val surface: Int get() = background
}

enum class Density(val paddingDp: Int, val gapDp: Int, val rowMinHeightDp: Int) {
    COMPACT(12, 8, 44),
    REGULAR(14, 11, 48),
    COMFORTABLE(16, 14, 56),
}

/** Independent appearance dimensions. Appearance never changes engine configuration. */
data class Appearance(
    val schemeId: String = Themes.GRAPHITE.id,
    val density: Density = Density.REGULAR,
    val highContrast: Boolean = false,
)

data class ResolvedTheme(
    val scheme: ColorScheme,
    val density: Density,
    /** Window corner radius. */
    val panelRadiusDp: Int,
    /** Grouped card radius. */
    val cardRadiusDp: Int,
    /** Buttons, fields, segments. */
    val controlRadiusDp: Int,
    val strokeDp: Int,
    val titleSp: Float,
    val labelSp: Float,
    val valueSp: Float,
    val secondarySp: Float,
    val captionSp: Float,
) {
    @Deprecated("Use controlRadiusDp") val radiusDp: Int get() = controlRadiusDp
    @Deprecated("Use captionSp") val headingSp: Float get() = captionSp
}

private fun c(hex: String): Int = ColorMath.parseHex(hex) ?: error("bad color $hex")

object Themes {
    val GRAPHITE = ColorScheme(
        id = "graphite", name = "Graphite", isDark = true,
        background = c("#131315"), card = c("#1F1F23"), raised = c("#2B2B30"), sunken = c("#2B2B30"),
        textPrimary = c("#F2F2F5"), textSecondary = c("#9C9CA3"), textDisabled = c("#5C5C62"),
        accent = c("#2C68E8"), onAccent = c("#FFFFFF"), accentText = c("#6EA0FF"),
        hairline = c("#38383F"), borderStrong = c("#7A7A82"), divider = c("#2A2A2F"),
        pressed = c("#FFFFFF1A"), scrim = c("#00000066"),
        success = c("#5FD08A"), warning = c("#F0B44C"), error = c("#FF7A72"),
        bubbleFill = c("#1E1E21"), bubbleIcon = c("#F2F2F5"),
    )

    /**
     * Warm light scheme ("Linen"). Deliberately not white: a parchment panel with ivory cards and
     * an ink-blue accent stays distinct from the (usually white) host UI underneath.
     * Id stays "paper" so saved preferences keep working.
     */
    val PAPER = ColorScheme(
        id = "paper", name = "Linen", isDark = false,
        background = c("#ECE5D8"), card = c("#FAF6EE"), raised = c("#FFFCF6"), sunken = c("#E4DCCD"),
        textPrimary = c("#241F18"), textSecondary = c("#675E50"), textDisabled = c("#AFA594"),
        accent = c("#2C5AA0"), onAccent = c("#FFFFFF"), accentText = c("#2C5AA0"),
        hairline = c("#CFC4B1"), borderStrong = c("#857B6B"), divider = c("#E6DED0"),
        pressed = c("#3B2A1014"), scrim = c("#2A1E0F33"),
        success = c("#2A6A38"), warning = c("#8A5200"), error = c("#AE2A22"),
        bubbleFill = c("#FAF6EE"), bubbleIcon = c("#241F18"),
    )

    /** Accessibility override; takes precedence over the user's scheme when enabled. */
    val HIGH_CONTRAST = ColorScheme(
        id = "high-contrast", name = "High Contrast", isDark = true,
        background = c("#000000"), card = c("#0D0D0D"), raised = c("#1A1A1A"), sunken = c("#1A1A1A"),
        textPrimary = c("#FFFFFF"), textSecondary = c("#E0E0E0"), textDisabled = c("#9E9E9E"),
        accent = c("#FFD400"), onAccent = c("#000000"), accentText = c("#FFD400"),
        hairline = c("#FFFFFF"), borderStrong = c("#FFFFFF"), divider = c("#8A8A8A"),
        pressed = c("#FFFFFF33"), scrim = c("#000000AA"),
        success = c("#7CFF9B"), warning = c("#FFD400"), error = c("#FF8F8F"),
        bubbleFill = c("#000000"), bubbleIcon = c("#FFFFFF"),
    )

    val ALL: List<ColorScheme> = listOf(GRAPHITE, PAPER, HIGH_CONTRAST)

    fun byId(id: String): ColorScheme? = ALL.firstOrNull { it.id == id }

    /** Precedence: foundation defaults → scheme → density → accessibility override. */
    fun resolve(a: Appearance): ResolvedTheme {
        val scheme = if (a.highContrast) HIGH_CONTRAST else byId(a.schemeId) ?: GRAPHITE
        return ResolvedTheme(
            scheme = scheme, density = a.density,
            panelRadiusDp = 20, cardRadiusDp = 14, controlRadiusDp = 10,
            strokeDp = if (a.highContrast) 2 else 1,
            titleSp = 16f, labelSp = 15f, valueSp = 14f, secondarySp = 12.5f, captionSp = 12f,
        )
    }

    /** Essential text and non-text pairs checked against WCAG 2.2 AA (4.5:1 text, 3:1 non-text). */
    fun contrastProblems(s: ColorScheme): List<String> {
        val problems = ArrayList<String>()
        fun check(name: String, fg: Int, bg: Int, min: Double = 4.5) {
            val r = ColorMath.contrast(fg, bg)
            if (r < min) problems += "${s.id}: $name ${"%.2f".format(r)} < $min"
        }
        for ((bgName, bg) in listOf("background" to s.background, "card" to s.card, "raised" to s.raised, "sunken" to s.sunken)) {
            check("textPrimary/$bgName", s.textPrimary, bg)
            check("textSecondary/$bgName", s.textSecondary, bg)
            check("accentText/$bgName", s.accentText, bg)
            check("error/$bgName", s.error, bg)
            check("success/$bgName", s.success, bg)
            check("warning/$bgName", s.warning, bg)
            check("borderStrong(non-text)/$bgName", s.borderStrong, bg, 3.0)
        }
        check("accent(non-text)/card", s.accent, s.card, 3.0)
        check("onAccent/accent", s.onAccent, s.accent)
        check("bubbleIcon/bubbleFill", s.bubbleIcon, s.bubbleFill, 3.0)
        return problems
    }
}
