package dev.overlaykit.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OptionLogicTest {
    private val opts = listOf(Option("low", "Low"), Option("medium", "Medium"), Option("high", "High quality", keywords = listOf("best")))

    @Test
    fun reconcileKeepsSelectionByIdAndNeverPicksFirst() {
        val r = OptionLogic.reconcile(setOf("medium"), listOf(Option("high", "High"), Option("medium", "Med")), InvalidSelectionPolicy.CLEAR_DRAFT)
        assertEquals(setOf("medium"), r.selected)
        assertTrue(r.missing.isEmpty())
        val gone = OptionLogic.reconcile(setOf("medium"), listOf(Option("a", "A")), InvalidSelectionPolicy.CLEAR_DRAFT)
        assertTrue(gone.selected.isEmpty())
        assertEquals(setOf("medium"), gone.missing)
        val marked = OptionLogic.reconcile(setOf("medium"), listOf(Option("a", "A")), InvalidSelectionPolicy.MARK_UNAVAILABLE)
        assertEquals(setOf("medium"), marked.selected)
    }

    @Test
    fun filterRanksPrefixFirstAndUsesKeywords() {
        assertEquals(listOf("high"), OptionLogic.filter(opts, "qual").map { it.id })
        assertEquals(listOf("high"), OptionLogic.filter(opts, "best").map { it.id })
        assertEquals(listOf("medium"), OptionLogic.filter(opts, "  MED ").map { it.id })
        assertEquals(3, OptionLogic.filter(opts, "").size)
    }

    @Test
    fun validateFindsDuplicates() {
        assertEquals(1, OptionLogic.validate(listOf(Option("a", "A"), Option("a", "B"))).size)
    }
}

class NumberRulesTest {
    private val spec = NumericSpec(0.0, 100.0, 0.5)

    @Test
    fun parseHandlesPartialInvalidAndOverflow() {
        assertTrue(spec.parse("") is NumberParse.Partial)
        assertTrue(spec.parse("-") is NumberParse.Partial)
        assertTrue(spec.parse("abc") is NumberParse.Invalid)
        assertTrue(spec.parse("1e400") is NumberParse.Invalid)
        assertTrue(spec.parse("NaN") is NumberParse.Invalid)
        assertTrue(spec.parse("150") is NumberParse.Invalid)
        assertEquals(12.5, (spec.parse("12,5") as NumberParse.Valid).value, 0.0)
        assertEquals(3.0, (spec.parse("3.") as NumberParse.Valid).value, 0.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun invertedRangeRejected() {
        NumericSpec(10.0, 1.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun infiniteRangeRejected() {
        NumericSpec(0.0, Double.POSITIVE_INFINITY)
    }

    @Test
    fun snapAndClamp() {
        assertEquals(12.5, spec.snap(12.4), 1e-9)
        assertEquals(100.0, spec.snap(1000.0), 1e-9)
        assertEquals(0.0, spec.snap(Double.NaN), 1e-9)
    }

    @Test
    fun progressRoundTrip() {
        assertEquals(200, spec.progressSteps)
        for (p in listOf(0, 1, 37, 199, 200)) assertEquals(p, spec.toProgress(spec.fromProgress(p)))
    }

    @Test
    fun formatIsLocaleIndependent() {
        assertEquals("12.5", spec.format(12.5))
        assertEquals("50 %", NumericSpec(0.0, 100.0, 1.0, unit = "%").format(50.0, withUnit = true))
        assertEquals(2, NumericSpec.autoPrecision(0.05))
    }
}

class ColorMathTest {
    @Test
    fun hexRoundTripWithAlphaLast() {
        val c = ColorMath.parseHex("#11223380")!!
        assertEquals(0x80, ColorMath.alpha(c))
        assertEquals(0x11, ColorMath.red(c))
        assertEquals("#11223380", ColorMath.toHex(c, true))
        assertEquals("#112233", ColorMath.toHex(c, false))
        assertEquals(0xFF, ColorMath.alpha(ColorMath.parseHex("abcdef")!!))
    }

    @Test
    fun badHexRejected() {
        assertNull(ColorMath.parseHex("#12345"))
        assertNull(ColorMath.parseHex("#GGGGGG"))
        assertNull(ColorMath.parseHex(""))
    }

    @Test
    fun hsvRoundTrip() {
        for (hex in listOf("#FF0000", "#00FF00", "#0000FF", "#6AA7F0", "#15181C", "#FFFFFF", "#000000", "#808080")) {
            val c = ColorMath.parseHex(hex)!!
            val hsv = ColorMath.toHsv(c)
            assertEquals(hex, ColorMath.toHex(ColorMath.fromHsv(hsv[0], hsv[1], hsv[2]), false))
        }
    }

    @Test
    fun contrastKnownValues() {
        assertEquals(21.0, ColorMath.contrast(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 0.01)
        assertEquals(1.0, ColorMath.contrast(0xFF777777.toInt(), 0xFF777777.toInt()), 0.0001)
    }

    @Test
    fun composite() {
        val half = ColorMath.parseHex("#FFFFFF80")!!
        val r = ColorMath.compositeOver(half, 0xFF000000.toInt())
        assertEquals(128, ColorMath.red(r))
    }
}

class GeometryTest {
    private val bounds = Box(0, 50, 1080, 2200)

    @Test
    fun clampKeepsWindowReachable() {
        assertEquals(0 to 50, Geometry.clampPosition(-500, -10, 300, 400, bounds))
        assertEquals(780 to 1800, Geometry.clampPosition(5000, 5000, 300, 400, bounds))
    }

    @Test
    fun sizeNeverExceedsBoundsEvenIfMinIsLarger() {
        val (w, h) = Geometry.clampSize(2000, 10, 1500, 200, bounds)
        assertEquals(1080, w)
        assertEquals(200, h)
    }

    @Test
    fun normalizeRoundTripAcrossRotation() {
        val pos = Geometry.normalize(780, 500, 300, 400, bounds)
        assertEquals(1f, pos.fx, 0.0001f)
        val land = Box(0, 0, 2200, 1000)
        val (x, y) = Geometry.denormalize(pos, 300, 400, land)
        assertEquals(1900, x)
        assertTrue(y in 0..600)
    }

    @Test
    fun anchorFlipsAboveWhenNoRoom() {
        val p = Geometry.anchor(Box(100, 2000, 400, 2100), 300, 500, bounds, 8)
        assertEquals(2000 - 8 - 500, p.y)
        val small = Geometry.anchor(Box(100, 100, 400, 200), 3000, 500, bounds, 8)
        assertEquals(1080, small.width)
    }

    @Test
    fun snapping() {
        assertEquals(0, Geometry.snapToNearestEdge(100, 50, bounds))
        assertEquals(1030, Geometry.snapToNearestEdge(900, 50, bounds))
        assertEquals(500, Geometry.magnetX(500, 50, bounds, 24))
    }
}

class PresentationTest {
    @Test
    fun mainMiniBubbleRestoresLastUsed() {
        val m = PresentationMachine()
        assertEquals(Presentation.MAIN, m.show().to)
        assertEquals(Presentation.MINI, m.minimize().to)
        assertEquals(Presentation.BUBBLE, m.collapse().to)
        assertEquals(Presentation.MINI, m.bubbleTap().to)
        m.restoreMain()
        m.collapse()
        assertEquals(Presentation.MAIN, m.bubbleTap().to)
    }

    @Test
    fun hideAndShowRestoresPreviousPresentation() {
        val m = PresentationMachine()
        m.show(); m.minimize(); m.collapse()
        assertEquals(Presentation.HIDDEN, m.hide().to)
        assertEquals(Presentation.BUBBLE, m.show().to)
        assertEquals(Presentation.BUBBLE, m.show().to)
    }

    @Test
    fun configurableMinimizeTarget() {
        val m = PresentationMachine(minimizeTarget = MinimizeTarget.BUBBLE, bubbleTapTarget = RestoreTarget.MAIN)
        m.show()
        assertEquals(Presentation.BUBBLE, m.minimize().to)
        assertEquals(Presentation.MAIN, m.bubbleTap().to)
    }
}

class ThemeTest {
    @Test
    fun allShippedSchemesPassEssentialContrast() {
        val problems = Themes.ALL.flatMap { Themes.contrastProblems(it) }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun highContrastOverrideWins() {
        assertEquals("high-contrast", Themes.resolve(Appearance(schemeId = "paper", highContrast = true)).scheme.id)
        assertEquals("graphite", Themes.resolve(Appearance(schemeId = "does-not-exist")).scheme.id)
    }
}

class DiagnosticsAndCodecTest {
    @Test
    fun ringBufferBoundsLinesAndCountsDrops() {
        val log = DiagnosticsLog(maxLines = 3, maxChars = 1000)
        repeat(5) { log.add(DiagnosticsLog.Line(it.toLong(), DiagnosticsLog.Level.INFO, "t", "line $it")) }
        assertEquals(3, log.size)
        assertEquals(2L, log.dropped)
        assertEquals("line 4", log.snapshot().last().text)
    }

    @Test
    fun localCodecRoundTrips() {
        for (v in listOf<Any>(true, 1.5, 42, "hi:there", listOf("a", "b"))) {
            assertTrue("round trip $v", v == LocalCodec.decode(LocalCodec.encode(v)))
        }
        assertNull(LocalCodec.encode(Double.NaN))
        assertNull(LocalCodec.decode("garbage"))
        assertFalse(LocalCodec.decode("b:yes") == true)
    }
}
