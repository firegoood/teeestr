package ir.sectstream.test

import ir.sectstream.core.model.ColorContrast
import ir.sectstream.core.model.DesignTokens

internal val contrastTests = suite("Design token contrast (WCAG AA)") {

    test("primary body text on background meets AA") {
        val ratio = ColorContrast.ratio(DesignTokens.ON_BACKGROUND, DesignTokens.BACKGROUND)
        assertTrue(ratio >= ColorContrast.AA_NORMAL_TEXT, "ratio was $ratio")
        assertTrue(ratio >= ColorContrast.AAA_NORMAL_TEXT, "should also clear AAA, was $ratio")
    }

    test("secondary text on surface meets AA") {
        val ratio = ColorContrast.ratio(DesignTokens.ON_SURFACE_VARIANT, DesignTokens.SURFACE)
        assertTrue(ratio >= ColorContrast.AA_NORMAL_TEXT, "ratio was $ratio")
    }

    test("secondary text on the raised surface still meets AA") {
        // Rows sit on surfaceVariant, not surface: the harder of the two must pass.
        val ratio = ColorContrast.ratio(DesignTokens.ON_SURFACE_VARIANT, DesignTokens.SURFACE_VARIANT)
        assertTrue(ratio >= ColorContrast.AA_NORMAL_TEXT, "ratio was $ratio")
    }

    test("gold accent on background meets the non-text threshold") {
        val ratio = ColorContrast.ratio(DesignTokens.GOLD, DesignTokens.BACKGROUND)
        assertTrue(ratio >= ColorContrast.AA_NON_TEXT, "ratio was $ratio")
    }

    test("text on the gold accent meets AA - the primary button") {
        val ratio = ColorContrast.ratio(DesignTokens.ON_GOLD, DesignTokens.GOLD)
        assertTrue(ratio >= ColorContrast.AA_NORMAL_TEXT, "ratio was $ratio")
    }

    test("status colours meet AA on both surfaces") {
        listOf(
            "error" to DesignTokens.ERROR,
            "success" to DesignTokens.SUCCESS,
            "warning" to DesignTokens.WARNING,
        ).forEach { (name, color) ->
            listOf("surface" to DesignTokens.SURFACE, "surfaceVariant" to DesignTokens.SURFACE_VARIANT)
                .forEach { (bgName, bg) ->
                    val ratio = ColorContrast.ratio(color, bg)
                    assertTrue(ratio >= ColorContrast.AA_NORMAL_TEXT, "$name on $bgName was $ratio")
                }
        }
    }

    test("known reference ratios are computed correctly") {
        assertClose(21.0, ColorContrast.ratio(0xFFFFFFFF, 0xFF000000), 0.01)
        assertClose(1.0, ColorContrast.ratio(0xFF808080, 0xFF808080), 0.01)
    }

    test("translucent overlays are composited before measuring") {
        // A 60% white scrim over the background is not the same as pure white.
        val composited = ColorContrast.composite(0x99FFFFFF, DesignTokens.BACKGROUND)
        assertNotEquals(0xFFFFFFFF, composited)
        assertTrue(ColorContrast.ratio(composited, DesignTokens.BACKGROUND) < 21.0)
    }

    test("opaque colours composite to themselves") {
        assertEquals(DesignTokens.GOLD, ColorContrast.composite(DesignTokens.GOLD, DesignTokens.BACKGROUND))
    }

    test("outline is visible against both surfaces") {
        // Hairlines need only to be perceptible, not to meet text contrast.
        assertTrue(ColorContrast.ratio(DesignTokens.OUTLINE, DesignTokens.BACKGROUND) > 1.1)
        assertTrue(ColorContrast.ratio(DesignTokens.OUTLINE, DesignTokens.SURFACE) > 1.05)
    }
}
