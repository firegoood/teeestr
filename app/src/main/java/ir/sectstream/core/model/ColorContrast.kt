package ir.sectstream.core.model

import kotlin.math.abs
import kotlin.math.pow

/**
 * WCAG contrast computation.
 *
 * The design tokens in docs/DESIGN.md claim WCAG AA compliance. A claim in a document is not a
 * guarantee, so the ratios are computed here and asserted by a real test: editing a token so it
 * fails AA breaks the build instead of shipping an unreadable screen.
 *
 * Dependency-free so it runs in tools/verify-logic-core.sh without an Android runtime.
 */
public object ColorContrast {

    /** WCAG AA minimum for normal-size body text. */
    public const val AA_NORMAL_TEXT: Double = 4.5

    /** WCAG AA minimum for large text (>=18pt, or >=14pt bold). */
    public const val AA_LARGE_TEXT: Double = 3.0

    /** WCAG AA minimum for UI components and graphical objects. */
    public const val AA_NON_TEXT: Double = 3.0

    /** WCAG AAA minimum for normal-size body text. */
    public const val AAA_NORMAL_TEXT: Double = 7.0

    /**
     * Relative luminance per WCAG 2.x.
     *
     * @param argb packed 0xAARRGGBB; alpha is ignored (composite first if the colour is translucent).
     */
    public fun relativeLuminance(argb: Long): Double {
        val r = channel((argb shr 16 and 0xFF).toInt())
        val g = channel((argb shr 8 and 0xFF).toInt())
        val b = channel((argb and 0xFF).toInt())
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun channel(value: Int): Double {
        val srgb = value / 255.0
        return if (srgb <= 0.03928) srgb / 12.92 else ((srgb + 0.055) / 1.055).pow(2.4)
    }

    /** Contrast ratio between two opaque colours, in the range 1.0..21.0. */
    public fun ratio(foreground: Long, background: Long): Double {
        val l1 = relativeLuminance(foreground)
        val l2 = relativeLuminance(background)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    public fun meetsAaNormalText(foreground: Long, background: Long): Boolean =
        ratio(foreground, background) >= AA_NORMAL_TEXT

    public fun meetsAaLargeText(foreground: Long, background: Long): Boolean =
        ratio(foreground, background) >= AA_LARGE_TEXT

    public fun meetsAaNonText(foreground: Long, background: Long): Boolean =
        ratio(foreground, background) >= AA_NON_TEXT

    /**
     * Composites a translucent foreground over an opaque background.
     * Needed because contrast must be measured on what the user actually sees.
     */
    public fun composite(foregroundArgb: Long, backgroundArgb: Long): Long {
        val alpha = ((foregroundArgb shr 24) and 0xFF) / 255.0
        if (abs(alpha - 1.0) < 0.0001) return foregroundArgb or ALPHA_OPAQUE
        val r = blend((foregroundArgb shr 16) and 0xFF, (backgroundArgb shr 16) and 0xFF, alpha)
        val g = blend((foregroundArgb shr 8) and 0xFF, (backgroundArgb shr 8) and 0xFF, alpha)
        val b = blend(foregroundArgb and 0xFF, backgroundArgb and 0xFF, alpha)
        return ALPHA_OPAQUE or (r shl 16) or (g shl 8) or b
    }

    private fun blend(foreground: Long, background: Long, alpha: Double): Long =
        (foreground * alpha + background * (1 - alpha)).toLong().coerceIn(0, 255)

    private const val ALPHA_OPAQUE = 0xFF000000L
}

/**
 * The design token palette as plain values.
 *
 * Mirrors ir.sectstream.core.designsystem.SectColors. A test asserts the two stay in sync, so
 * this cannot silently drift from what the UI actually renders.
 */
public object DesignTokens {
    public const val BACKGROUND: Long = 0xFF020617
    public const val SURFACE: Long = 0xFF0B1220
    public const val SURFACE_VARIANT: Long = 0xFF122131
    public const val OUTLINE: Long = 0xFF1E2C3F

    public const val GOLD: Long = 0xFFFACC15
    public const val ON_GOLD: Long = 0xFF0B0A03

    public const val SUCCESS: Long = 0xFF10B981
    public const val WARNING: Long = 0xFFF59E0B
    public const val ERROR: Long = 0xFFF87171

    public const val ON_BACKGROUND: Long = 0xFFE8EDF5
    public const val ON_SURFACE_VARIANT: Long = 0xFFA9B6C7
}
