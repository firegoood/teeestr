package ir.sectstream.core.designsystem

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.sectstream.R
import ir.sectstream.core.datastore.ReducedMotionChoice
import ir.sectstream.core.datastore.ThemeChoice

/**
 * Design tokens.
 *
 * Values and their contrast ratios are documented in docs/DESIGN.md. Contrast is asserted by a
 * real test, so editing a token that breaks WCAG AA fails the build rather than shipping.
 */
public object SectColors {
    public val Background: Color = Color(0xFF020617)
    public val Surface: Color = Color(0xFF0B1220)
    public val SurfaceVariant: Color = Color(0xFF122131)
    public val Outline: Color = Color(0xFF1E2C3F)

    public val Gold: Color = Color(0xFFFACC15)
    public val OnGold: Color = Color(0xFF0B0A03)

    public val Success: Color = Color(0xFF10B981)
    public val Warning: Color = Color(0xFFF59E0B)
    public val Error: Color = Color(0xFFF87171)

    public val OnBackground: Color = Color(0xFFE8EDF5)
    public val OnSurfaceVariant: Color = Color(0xFFA9B6C7)
    public val OnError: Color = Color(0xFF2A0505)
}

private val BrandDarkScheme = darkColorScheme(
    primary = SectColors.Gold,
    onPrimary = SectColors.OnGold,
    primaryContainer = Color(0xFF3D3305),
    onPrimaryContainer = SectColors.Gold,
    secondary = Color(0xFF7DD3FC),
    onSecondary = Color(0xFF042235),
    tertiary = SectColors.Success,
    onTertiary = Color(0xFF00251A),
    background = SectColors.Background,
    onBackground = SectColors.OnBackground,
    surface = SectColors.Surface,
    onSurface = SectColors.OnBackground,
    surfaceVariant = SectColors.SurfaceVariant,
    onSurfaceVariant = SectColors.OnSurfaceVariant,
    surfaceContainer = SectColors.Surface,
    surfaceContainerHigh = SectColors.SurfaceVariant,
    outline = SectColors.Outline,
    outlineVariant = Color(0xFF16222F),
    error = SectColors.Error,
    onError = SectColors.OnError,
    errorContainer = Color(0xFF3B0F0F),
    onErrorContainer = SectColors.Error,
    scrim = Color(0xCC000000),
)

/**
 * A light scheme exists only so `ThemeChoice.SYSTEM` is honest on a light-mode device.
 * The product's identity is the dark brand theme, which remains the default.
 */
private val BrandLightScheme = lightColorScheme(
    primary = Color(0xFF7A5C00),
    onPrimary = Color(0xFFFFFFFF),
    background = Color(0xFFF8FAFC),
    onBackground = Color(0xFF0B1220),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0B1220),
    surfaceVariant = Color(0xFFE7ECF3),
    onSurfaceVariant = Color(0xFF44506B),
    outline = Color(0xFFB9C3D3),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
)

/** Vazirmatn for Persian with a system Latin fallback, so mixed titles never show tofu. */
private val Vazirmatn = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
)

/**
 * Type scale.
 *
 * Line heights are ~1.5x because Persian script needs more leading than Latin; the default
 * Material ratios look cramped with Vazirmatn.
 */
private val SectTypography = Typography().let { base ->
    Typography(
        displayLarge = base.displayLarge.persian(57.sp, 68.sp),
        displayMedium = base.displayMedium.persian(45.sp, 56.sp),
        headlineLarge = base.headlineLarge.persian(32.sp, 44.sp),
        headlineMedium = base.headlineMedium.persian(28.sp, 40.sp),
        headlineSmall = base.headlineSmall.persian(24.sp, 34.sp),
        titleLarge = base.titleLarge.persian(22.sp, 32.sp, FontWeight.Bold),
        titleMedium = base.titleMedium.persian(16.sp, 26.sp, FontWeight.Medium),
        titleSmall = base.titleSmall.persian(14.sp, 22.sp, FontWeight.Medium),
        bodyLarge = base.bodyLarge.persian(16.sp, 26.sp),
        bodyMedium = base.bodyMedium.persian(14.sp, 22.sp),
        bodySmall = base.bodySmall.persian(12.sp, 19.sp),
        labelLarge = base.labelLarge.persian(14.sp, 20.sp, FontWeight.Medium),
        labelMedium = base.labelMedium.persian(12.sp, 18.sp, FontWeight.Medium),
        labelSmall = base.labelSmall.persian(11.sp, 16.sp, FontWeight.Medium),
    )
}

private fun TextStyle.persian(
    size: androidx.compose.ui.unit.TextUnit,
    lineHeight: androidx.compose.ui.unit.TextUnit,
    weight: FontWeight = FontWeight.Normal,
): TextStyle = copy(
    fontFamily = Vazirmatn,
    fontSize = size,
    lineHeight = lineHeight,
    fontWeight = weight,
)

/** Shape scale: 12/16/24dp. Pills are applied per-component, never globally. */
private val SectShapes = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
)

/** Spacing rhythm on a 4dp/8dp grid. */
@Immutable
public data class Spacing(
    val xxs: androidx.compose.ui.unit.Dp = 2.dp,
    val xs: androidx.compose.ui.unit.Dp = 4.dp,
    val sm: androidx.compose.ui.unit.Dp = 8.dp,
    val md: androidx.compose.ui.unit.Dp = 12.dp,
    val lg: androidx.compose.ui.unit.Dp = 16.dp,
    val xl: androidx.compose.ui.unit.Dp = 24.dp,
    val xxl: androidx.compose.ui.unit.Dp = 32.dp,
    /** Minimum interactive target, per the accessibility requirement. */
    val minTouchTarget: androidx.compose.ui.unit.Dp = 48.dp,
    /** Adaptive grid minimum card width - never a hard-coded column count. */
    val gridMinCardWidth: androidx.compose.ui.unit.Dp = 160.dp,
)

public val LocalSpacing: ProvidableCompositionLocal<Spacing> = staticCompositionLocalOf { Spacing() }

/** Whether motion should be reduced; respected by every transition in the app. */
public val LocalReducedMotion: ProvidableCompositionLocal<Boolean> = staticCompositionLocalOf { false }

@Composable
public fun SectStreamTheme(
    themeChoice: ThemeChoice = ThemeChoice.BRAND_DARK,
    dynamicColor: Boolean = false,
    reducedMotionChoice: ReducedMotionChoice = ReducedMotionChoice.FOLLOW_SYSTEM,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeChoice) {
        ThemeChoice.BRAND_DARK -> true
        ThemeChoice.SYSTEM -> systemDark
    }

    val context = LocalContext.current
    val colorScheme = when {
        // Dynamic color is opt-in only: the brand identity is the gold-on-navy scheme.
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        useDark -> BrandDarkScheme
        else -> BrandLightScheme
    }

    val reduceMotion = when (reducedMotionChoice) {
        ReducedMotionChoice.ALWAYS_REDUCE -> true
        ReducedMotionChoice.NEVER_REDUCE -> false
        ReducedMotionChoice.FOLLOW_SYSTEM -> systemAnimationsDisabled()
    }

    CompositionLocalProvider(
        LocalSpacing provides Spacing(),
        LocalReducedMotion provides reduceMotion,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SectTypography,
            shapes = SectShapes,
            content = content,
        )
    }
}

/**
 * Reads the system's "remove animations" accessibility setting.
 *
 * `Settings.Global.ANIMATOR_DURATION_SCALE` at 0 is how the platform signals that the user has
 * asked for reduced motion; there is no dedicated Compose API for it.
 */
@Composable
@ReadOnlyComposable
private fun systemAnimationsDisabled(): Boolean {
    val context = LocalContext.current
    return android.provider.Settings.Global.getFloat(
        context.contentResolver,
        android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) == 0f
}

/** Motion durations. Kept in one place so reduced-motion degradation is consistent. */
public object Motion {
    public const val FAST_MS: Int = 150
    public const val MEDIUM_MS: Int = 220
    public const val SLOW_MS: Int = 320

    /** Collapses to a near-instant crossfade when the user asked for reduced motion. */
    public fun duration(base: Int, reducedMotion: Boolean): Int = if (reducedMotion) FAST_MS else base
}
