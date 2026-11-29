package autumn.gfx

import autumn.time.TimeOfDay
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Per-tree relative adjustments in brightness and saturation, bounded within [-0.10, +0.10].
 */
data class TreeColorVariation(
    val brightnessDelta: Float,
    val saturationDelta: Float,
)

/**
 * Defines the autumnal pixel-art palette using packed 32-bit ARGB integers.
 *
 * Includes:
 * - Morning light-blue sky gradient, solid darker day blue, evening sunset gradient,
 *   and solid darkest-purple night sky palettes alongside three-stop pixel-art sun ramps
 * - A 4-stop yellow star flutter ramp for gradual disappearance and reappearance at night
 * - Five depth-darkened tiers for the static background forest receding into abyssal void
 * - Cohesive shadowed forest floor soil, moss, and leaf-litter ramps
 * - 30% darker orange-dominant foliage (~70%) with red accents (~30%) and light-brown
 *   bark ramps, plus HSV brightness/saturation variation helpers for individual trees
 */
object AutumnPalette {
    // Day/night cycle sky palettes
    const val SKY_NIGHT_PURPLE: Int = 0xFF26112B.toInt()
    const val SKY_DAY_BLUE: Int = 0xFF6A9FD0.toInt()

    // Morning sky ramp (top to horizon, gentle light blues)
    val morningSkyRamp: IntArray = intArrayOf(
        0xFF7FB2D9.toInt(),
        0xFF92C2E2.toInt(),
        0xFFA6D0EA.toInt(),
        0xFFBCDDF0.toInt(),
        0xFFD3E9F3.toInt(),
    )

    // Evening sky ramp (top to horizon, deep dusk violet through warm amber sunset)
    val eveningSkyRamp: IntArray = intArrayOf(
        0xFF2E1D4A.toInt(),
        0xFF5A2A5E.toInt(),
        0xFF9A3B5C.toInt(),
        0xFFD0603F.toInt(),
        0xFFE8944A.toInt(),
    )

    // Pixel-art sun ramps: [rim, mid, core]
    val sunMorningRamp: IntArray = intArrayOf(
        0xFFF2B35A.toInt(),
        0xFFFFD27A.toInt(),
        0xFFFFE9A8.toInt(),
    )
    val sunDayRamp: IntArray = intArrayOf(
        0xFFF5D665.toInt(),
        0xFFFFF0A0.toInt(),
        0xFFFFFBE0.toInt(),
    )
    val sunEveningRamp: IntArray = intArrayOf(
        0xFFD9632B.toInt(),
        0xFFF59A3E.toInt(),
        0xFFFFC56B.toInt(),
    )

    // 4-stage yellow star flutter ramp (from faint glow to bright core)
    const val STAR_YELLOW_FAINT: Int = 0xFF7A6338.toInt()
    const val STAR_YELLOW_DIM: Int = 0xFFB8963E.toInt()
    const val STAR_YELLOW_MID: Int = 0xFFEAC854.toInt()
    const val STAR_YELLOW_BRIGHT: Int = 0xFFFFF08A.toInt()

    val starRamp: IntArray = intArrayOf(
        STAR_YELLOW_FAINT,
        STAR_YELLOW_DIM,
        STAR_YELLOW_MID,
        STAR_YELLOW_BRIGHT,
    )

    // Tier 0: Abyssal infinite horizon forest (darkest shadow receding into infinity)
    const val BG_ABYSS_VOID: Int = 0xFF0B0607.toInt()
    const val BG_ABYSS_BARK_DARK: Int = 0xFF100A09.toInt()
    const val BG_ABYSS_BARK_MAIN: Int = 0xFF150D0C.toInt()
    const val BG_ABYSS_BARK_LIGHT: Int = 0xFF1B110F.toInt()
    const val BG_ABYSS_ORANGE_DARK: Int = 0xFF1E0C08.toInt()
    const val BG_ABYSS_ORANGE_MAIN: Int = 0xFF25100A.toInt()
    const val BG_ABYSS_ORANGE_LIGHT: Int = 0xFF2D150D.toInt()
    const val BG_ABYSS_RED_DARK: Int = 0xFF190808.toInt()
    const val BG_ABYSS_RED_LIGHT: Int = 0xFF210B0A.toInt()

    // Tier 1: Deep horizon tier
    const val BG_DEEP_BARK_DARK: Int = 0xFF180F0E.toInt()
    const val BG_DEEP_BARK_MAIN: Int = 0xFF201512.toInt()
    const val BG_DEEP_BARK_LIGHT: Int = 0xFF281A16.toInt()
    const val BG_DEEP_ORANGE_DARK: Int = 0xFF2D130C.toInt()
    const val BG_DEEP_ORANGE_MAIN: Int = 0xFF36170E.toInt()
    const val BG_DEEP_ORANGE_LIGHT: Int = 0xFF3F1D11.toInt()
    const val BG_DEEP_RED_DARK: Int = 0xFF250C0C.toInt()
    const val BG_DEEP_RED_LIGHT: Int = 0xFF2F100F.toInt()

    // Tier 2: Far horizon tier
    const val BG_FAR_BARK_DARK: Int = 0xFF2B1D19.toInt()
    const val BG_FAR_BARK_MAIN: Int = 0xFF31201B.toInt()
    const val BG_FAR_BARK_LIGHT: Int = 0xFF372520.toInt()
    const val BG_FAR_ORANGE_DARK: Int = 0xFF472014.toInt()
    const val BG_FAR_ORANGE_MAIN: Int = 0xFF502415.toInt()
    const val BG_FAR_ORANGE_LIGHT: Int = 0xFF572916.toInt()
    const val BG_FAR_RED_DARK: Int = 0xFF371312.toInt()
    const val BG_FAR_RED_LIGHT: Int = 0xFF451916.toInt()

    // Tier 3: Mid-distant tier
    const val BG_MID_BARK_DARK: Int = 0xFF36241B.toInt()
    const val BG_MID_BARK_MAIN: Int = 0xFF442E22.toInt()
    const val BG_MID_BARK_LIGHT: Int = 0xFF523829.toInt()
    const val BG_MID_ORANGE_DARK: Int = 0xFF5B2812.toInt()
    const val BG_MID_ORANGE_MAIN: Int = 0xFF6B3214.toInt()
    const val BG_MID_ORANGE_LIGHT: Int = 0xFF7B3E19.toInt()
    const val BG_MID_RED_DARK: Int = 0xFF451512.toInt()
    const val BG_MID_RED_LIGHT: Int = 0xFF571B16.toInt()

    // Tier 4: Near-background tier
    const val BG_NEAR_BARK_DARK: Int = 0xFF402A1C.toInt()
    const val BG_NEAR_BARK_MAIN: Int = 0xFF523725.toInt()
    const val BG_NEAR_BARK_LIGHT: Int = 0xFF62432E.toInt()
    const val BG_NEAR_ORANGE_DARK: Int = 0xFF6F2E0F.toInt()
    const val BG_NEAR_ORANGE_MAIN: Int = 0xFF7F3912.toInt()
    const val BG_NEAR_ORANGE_LIGHT: Int = 0xFF8F4718.toInt()
    const val BG_NEAR_RED_DARK: Int = 0xFF511612.toInt()
    const val BG_NEAR_RED_LIGHT: Int = 0xFF641D16.toInt()

    // Cohesive forest floor & soil texture
    const val GROUND_DEEP_SHADOW: Int = 0xFF150B08.toInt()
    const val GROUND_FAR_HAZE: Int = 0xFF281710.toInt()
    const val GROUND_LOAM_DARK: Int = 0xFF2B1910.toInt()
    const val GROUND_LOAM_MID: Int = 0xFF3B2316.toInt()
    const val GROUND_LOAM_WARM: Int = 0xFF4C2E1D.toInt()
    const val GROUND_MOSS_DARK: Int = 0xFF2D2B16.toInt()
    const val GROUND_MOSS_OLIVE: Int = 0xFF3F3A1D.toInt()
    const val GROUND_LITTER_ORANGE_DARK: Int = 0xFF6B2809.toInt()
    const val GROUND_LITTER_ORANGE: Int = 0xFF8C3B10.toInt()
    const val GROUND_LITTER_RED: Int = 0xFF571610.toInt()

    // Background & foreground rock ramps
    const val ROCK_BG_SHADOW: Int = 0xFF19171A.toInt()
    const val ROCK_BG_MID: Int = 0xFF2C292D.toInt()
    const val ROCK_BG_HIGHLIGHT: Int = 0xFF3F3B40.toInt()
    val rockBgRamp: IntArray = intArrayOf(
        ROCK_BG_SHADOW,
        ROCK_BG_MID,
        ROCK_BG_HIGHLIGHT,
    )

    const val ROCK_FG_SHADOW: Int = 0xFF282629.toInt()
    const val ROCK_FG_DARK: Int = 0xFF3E3B3F.toInt()
    const val ROCK_FG_MID: Int = 0xFF575358.toInt()
    const val ROCK_FG_HIGHLIGHT: Int = 0xFF736E74.toInt()
    val rockFgRamp: IntArray = intArrayOf(
        ROCK_FG_SHADOW,
        ROCK_FG_DARK,
        ROCK_FG_MID,
        ROCK_FG_HIGHLIGHT,
    )

    // Background & foreground green bush ramps (deep pine/moss greens matching darkened palette)
    const val BUSH_BG_SHADOW: Int = 0xFF0E1A10.toInt()
    const val BUSH_BG_MID: Int = 0xFF192D1B.toInt()
    const val BUSH_BG_HIGHLIGHT: Int = 0xFF264026.toInt()
    val bushBgRamp: IntArray = intArrayOf(
        BUSH_BG_SHADOW,
        BUSH_BG_MID,
        BUSH_BG_HIGHLIGHT,
    )

    const val BUSH_FG_SHADOW: Int = 0xFF162819.toInt()
    const val BUSH_FG_DARK: Int = 0xFF223C24.toInt()
    const val BUSH_FG_MID: Int = 0xFF315231.toInt()
    const val BUSH_FG_HIGHLIGHT: Int = 0xFF446B3E.toInt()
    val bushFgRamp: IntArray = intArrayOf(
        BUSH_FG_SHADOW,
        BUSH_FG_DARK,
        BUSH_FG_MID,
        BUSH_FG_HIGHLIGHT,
    )

    // Day/night tree light-cast hues
    const val TREE_NIGHT_PURPLE_CAST: Int = 0xFF8A4AB8.toInt()
    const val TREE_MORNING_LIGHT_CAST: Int = 0xFFFFCC88.toInt()
    const val TREE_DAY_LIGHT_CAST: Int = 0xFFFFECA8.toInt()
    const val TREE_EVENING_LIGHT_CAST: Int = 0xFFF27D42.toInt()

    // Dark oak pixel-art UI frame bark & semi-transparent brown UI interior fill
    const val UI_OAK_BARK_ABYSS: Int = 0xFF21130A.toInt()
    const val UI_OAK_BARK_CREVICE: Int = 0xFF2E1B0F.toInt()
    const val UI_OAK_BARK_MAIN: Int = 0xFF3D2516.toInt()
    const val UI_OAK_BARK_RIDGE: Int = 0xFF4D301D.toInt()
    const val UI_OAK_BARK_HIGHLIGHT: Int = 0xFF5D3C25.toInt()

    val uiOakBarkRamp: IntArray = intArrayOf(
        UI_OAK_BARK_ABYSS,
        UI_OAK_BARK_CREVICE,
        UI_OAK_BARK_MAIN,
        UI_OAK_BARK_RIDGE,
        UI_OAK_BARK_HIGHLIGHT,
    )

    const val UI_MENU_BROWN_FILL: Int = 0xC8352013.toInt()

    // Light-brown bark ramp (5 stops, 30% darker)
    const val BARK_CREVICE_DARK: Int = 0xFF4D321E.toInt()
    const val BARK_OAK_SHADOW: Int = 0xFF624027.toInt()
    const val BARK_LIGHT_CHESTNUT: Int = 0xFF765133.toInt()
    const val BARK_PALE_OCHRE: Int = 0xFF896343.toInt()
    const val BARK_HONEY_TAN_HIGHLIGHT: Int = 0xFF987554.toInt()

    val barkRamp: IntArray = intArrayOf(
        BARK_CREVICE_DARK,
        BARK_OAK_SHADOW,
        BARK_LIGHT_CHESTNUT,
        BARK_PALE_OCHRE,
        BARK_HONEY_TAN_HIGHLIGHT,
    )

    // Dominant orange leaf & canopy ramp (5 stops, 30% darker)
    const val ORANGE_DEEP_BURNT: Int = 0xFF8C350C.toInt()
    const val ORANGE_PUMPKIN: Int = 0xFF9C440F.toInt()
    const val ORANGE_AMBER: Int = 0xFFA85818.toInt()
    const val ORANGE_MARIGOLD: Int = 0xFFAD6D24.toInt()
    const val ORANGE_APRICOT_HIGHLIGHT: Int = 0xFFB0823B.toInt()

    val orangeCanopyRamp: IntArray = intArrayOf(
        ORANGE_DEEP_BURNT,
        ORANGE_PUMPKIN,
        ORANGE_AMBER,
        ORANGE_MARIGOLD,
        ORANGE_APRICOT_HIGHLIGHT,
    )

    // Secondary red leaf & canopy ramp (4 stops, 30% darker)
    const val RED_WINE_SHADOW: Int = 0xFF551411.toInt()
    const val RED_CRIMSON: Int = 0xFF741B15.toInt()
    const val RED_RUST: Int = 0xFF812B12.toInt()
    const val RED_SCARLET_HIGHLIGHT: Int = 0xFF8F2718.toInt()

    val redCanopyRamp: IntArray = intArrayOf(
        RED_WINE_SHADOW,
        RED_CRIMSON,
        RED_RUST,
        RED_SCARLET_HIGHLIGHT,
    )

    // Richer reddish-hue leaf ramp (5 stops) mixed into the Tasks header outline
    const val RED_ROSEWOOD_VEIN: Int = 0xFF470B10.toInt()
    const val RED_GARNET_SHADOW: Int = 0xFF631118.toInt()
    const val RED_RUBY_MID: Int = 0xFF8E1B22.toInt()
    const val RED_CARMINE_BRIGHT: Int = 0xFFB0262C.toInt()
    const val RED_VERMILION_HIGHLIGHT: Int = 0xFFC83A38.toInt()

    val reddishLeafRamp: IntArray = intArrayOf(
        RED_ROSEWOOD_VEIN,
        RED_GARNET_SHADOW,
        RED_RUBY_MID,
        RED_CARMINE_BRIGHT,
        RED_VERMILION_HIGHLIGHT,
    )

    /**
     * Resolves a canopy foliage color from either [orangeRamp] or [redRamp],
     * clamping [shadeIndex] to the valid bounds of the selected ramp.
     */
    fun canopyShade(
        isOrangeFamily: Boolean,
        shadeIndex: Int,
        orangeRamp: IntArray = orangeCanopyRamp,
        redRamp: IntArray = redCanopyRamp,
    ): Int {
        val ramp = if (isOrangeFamily) orangeRamp else redRamp
        return ramp[shadeIndex.coerceIn(0, ramp.lastIndex)]
    }

    /**
     * Adjusts an ARGB color's HSV brightness (Value) and saturation by relative deltas
     * such as ±0.10f (±10%).
     */
    fun adjustBrightnessAndSaturation(
        argb: Int,
        brightnessDelta: Float,
        saturationDelta: Float,
    ): Int {
        if (brightnessDelta == 0f && saturationDelta == 0f) return argb

        val a = (argb ushr 24) and 0xFF
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f

        val maxC = maxOf(r, g, b)
        val minC = minOf(r, g, b)
        val delta = maxC - minC

        var hue = when {
            delta == 0f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }
        if (hue < 0f) hue += 360f

        val sat = if (maxC == 0f) 0f else delta / maxC
        val value = maxC

        val satNew = (sat * (1f + saturationDelta)).coerceIn(0f, 1f)
        val valNew = (value * (1f + brightnessDelta)).coerceIn(0f, 1f)

        val c = valNew * satNew
        val x = c * (1f - abs((hue / 60f) % 2f - 1f))
        val m = valNew - c

        val (r1, g1, b1) = when ((hue / 60f).toInt() % 6) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }

        val rOut = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val gOut = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val bOut = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
        return (a shl 24) or (rOut shl 16) or (gOut shl 8) or bOut
    }

    /** Returns a copy of [ramp] with every color shifted by [variation]. */
    fun applyVariation(ramp: IntArray, variation: TreeColorVariation): IntArray {
        if (variation.brightnessDelta == 0f && variation.saturationDelta == 0f) {
            return ramp.copyOf()
        }
        return IntArray(ramp.size) { idx ->
            adjustBrightnessAndSaturation(
                argb = ramp[idx],
                brightnessDelta = variation.brightnessDelta,
                saturationDelta = variation.saturationDelta,
            )
        }
    }

    /**
     * Applies vertical ground-proximity darkening and time-of-day directional light shading
     * to a tree or leaf pixel at ([x], [y]) within a tree bounding region spanning
     * [treeTopY]..[treeBaseY] vertically and `[treeCenterX - treeSpanHalfWidth]..[treeCenterX + treeSpanHalfWidth]`
     * horizontally.
     *
     * At all times of day, parts closer to the ground ([y] near [treeBaseY]) are shaded
     * progressively darker than the upper crown. At night, a slight purple hue is cast
     * strongest near the top and fades away to zero at the ground; morning, day, and evening
     * apply warm directional illumination matching each phase's sun placement.
     */
    fun shadeTreePixel(
        argb: Int,
        x: Int,
        y: Int,
        treeCenterX: Int,
        treeSpanHalfWidth: Int,
        treeTopY: Int,
        treeBaseY: Int,
        timeOfDay: TimeOfDay,
    ): Int {
        if (argb == BG_ABYSS_VOID) return argb

        val heightRatio = ((treeBaseY - y).toFloat() / (treeBaseY - treeTopY).coerceAtLeast(1))
            .coerceIn(0f, 1f)
        val horizontalRatio = ((x - treeCenterX).toFloat() / treeSpanHalfWidth.coerceAtLeast(1))
            .coerceIn(-1f, 1f)

        val verticalGradient = 0.58f + 0.42f * heightRatio

        val castArgb: Int
        val castWeight: Float
        val directionalScale: Float
        when (timeOfDay) {
            TimeOfDay.NIGHT -> {
                castArgb = TREE_NIGHT_PURPLE_CAST
                castWeight = 0.30f * heightRatio
                directionalScale = 0.82f + 0.10f * heightRatio
            }
            TimeOfDay.MORNING -> {
                val leftExposure = ((1f - horizontalRatio) * 0.5f).coerceIn(0f, 1f)
                castArgb = TREE_MORNING_LIGHT_CAST
                castWeight = 0.18f * heightRatio * (0.30f + 0.70f * leftExposure)
                directionalScale = 0.88f + 0.22f * heightRatio * (0.35f + 0.65f * leftExposure)
            }
            TimeOfDay.DAY -> {
                val leftExposure = ((1f - horizontalRatio) * 0.5f).coerceIn(0f, 1f)
                castArgb = TREE_DAY_LIGHT_CAST
                castWeight = 0.12f * heightRatio * (0.40f + 0.60f * leftExposure)
                directionalScale = 0.94f + 0.20f * heightRatio * (0.45f + 0.55f * leftExposure)
            }
            TimeOfDay.EVENING -> {
                val rightExposure = ((1f + horizontalRatio) * 0.5f).coerceIn(0f, 1f)
                castArgb = TREE_EVENING_LIGHT_CAST
                castWeight = 0.22f * heightRatio * (0.25f + 0.75f * rightExposure)
                directionalScale = 0.86f + 0.24f * heightRatio * (0.30f + 0.70f * rightExposure)
            }
        }

        val a = (argb ushr 24) and 0xFF
        val baseR = (argb ushr 16) and 0xFF
        val baseG = (argb ushr 8) and 0xFF
        val baseB = argb and 0xFF

        val castR = (castArgb ushr 16) and 0xFF
        val castG = (castArgb ushr 8) and 0xFF
        val castB = castArgb and 0xFF

        val invWeight = 1f - castWeight
        val blendedR = baseR * invWeight + castR * castWeight
        val blendedG = baseG * invWeight + castG * castWeight
        val blendedB = baseB * invWeight + castB * castWeight

        val totalLight = verticalGradient * directionalScale
        val rOut = (blendedR * totalLight).roundToInt().coerceIn(0, 255)
        val gOut = (blendedG * totalLight).roundToInt().coerceIn(0, 255)
        val bOut = (blendedB * totalLight).roundToInt().coerceIn(0, 255)

        var packed = (a shl 24) or (rOut shl 16) or (gOut shl 8) or bOut
        if (isReservedCelestialColor(packed)) {
            packed = packed xor 0x00000001
        }
        return packed
    }

    private fun isReservedCelestialColor(argb: Int): Boolean {
        if (argb == STAR_YELLOW_FAINT ||
            argb == STAR_YELLOW_DIM ||
            argb == STAR_YELLOW_MID ||
            argb == STAR_YELLOW_BRIGHT
        ) {
            return true
        }
        for (c in sunMorningRamp) if (c == argb) return true
        for (c in sunDayRamp) if (c == argb) return true
        for (c in sunEveningRamp) if (c == argb) return true
        return false
    }

    /**
     * Returns true when [argb] matches any color in the orange canopy/leaf palette family.
     */
    fun isOrangeColor(argb: Int): Boolean {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        // Orange shades carry noticeably higher green channel relative to red/blue than crimson reds
        return r > 125 && g >= 48 && g > b * 2
    }
}
