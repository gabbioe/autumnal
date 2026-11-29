package autumn.flyweight

import autumn.gfx.AutumnPalette
import autumn.gfx.PixelBuffer

/**
 * Distinct autumn leaf silhouettes used as intrinsic shape keys in the Flyweight pool.
 */
enum class LeafVariant {
    BROAD_MAPLE,
    TAPERED_OAK,
    CURLED_BIRCH,
}

/**
 * Perspective size tiers mapping source tree distance to intrinsic leaf sprite dimensions.
 */
enum class LeafSizeTier(
    val spriteSize: Int,
    val distanceScale: Float,
) {
    TINY(spriteSize = 3, distanceScale = 0.45f),
    SMALL(spriteSize = 3, distanceScale = 0.65f),
    MEDIUM(spriteSize = 5, distanceScale = 0.82f),
    LARGE(spriteSize = 5, distanceScale = 1.00f),
}

/**
 * Color tone presets for leaves, biased strongly toward orange shades with red accents.
 */
enum class LeafColorTone(
    val isOrangeDominant: Boolean,
    val shadowArgb: Int,
    val bodyArgb: Int,
    val highlightArgb: Int,
    val veinArgb: Int,
    val isReddishHeaderHue: Boolean = false,
) {
    // 6 Orange-dominant variants
    BURNT_ORANGE(
        isOrangeDominant = true,
        shadowArgb = AutumnPalette.ORANGE_DEEP_BURNT,
        bodyArgb = AutumnPalette.ORANGE_PUMPKIN,
        highlightArgb = AutumnPalette.ORANGE_AMBER,
        veinArgb = AutumnPalette.BARK_CREVICE_DARK,
    ),
    PUMPKIN_ORANGE(
        isOrangeDominant = true,
        shadowArgb = AutumnPalette.ORANGE_DEEP_BURNT,
        bodyArgb = AutumnPalette.ORANGE_AMBER,
        highlightArgb = AutumnPalette.ORANGE_MARIGOLD,
        veinArgb = AutumnPalette.ORANGE_DEEP_BURNT,
    ),
    AMBER_GOLD(
        isOrangeDominant = true,
        shadowArgb = AutumnPalette.ORANGE_PUMPKIN,
        bodyArgb = AutumnPalette.ORANGE_MARIGOLD,
        highlightArgb = AutumnPalette.ORANGE_APRICOT_HIGHLIGHT,
        veinArgb = AutumnPalette.ORANGE_DEEP_BURNT,
    ),
    MARIGOLD_ORANGE(
        isOrangeDominant = true,
        shadowArgb = AutumnPalette.ORANGE_PUMPKIN,
        bodyArgb = AutumnPalette.ORANGE_AMBER,
        highlightArgb = AutumnPalette.ORANGE_APRICOT_HIGHLIGHT,
        veinArgb = AutumnPalette.BARK_OAK_SHADOW,
    ),
    APRICOT_ORANGE(
        isOrangeDominant = true,
        shadowArgb = AutumnPalette.ORANGE_AMBER,
        bodyArgb = AutumnPalette.ORANGE_MARIGOLD,
        highlightArgb = AutumnPalette.ORANGE_APRICOT_HIGHLIGHT,
        veinArgb = AutumnPalette.ORANGE_DEEP_BURNT,
    ),
    TANGERINE_RUST(
        isOrangeDominant = true,
        shadowArgb = AutumnPalette.RED_RUST,
        bodyArgb = AutumnPalette.ORANGE_PUMPKIN,
        highlightArgb = AutumnPalette.ORANGE_MARIGOLD,
        veinArgb = AutumnPalette.BARK_CREVICE_DARK,
    ),

    // 3 Red accent variants
    DEEP_CRIMSON(
        isOrangeDominant = false,
        shadowArgb = AutumnPalette.RED_WINE_SHADOW,
        bodyArgb = AutumnPalette.RED_CRIMSON,
        highlightArgb = AutumnPalette.RED_SCARLET_HIGHLIGHT,
        veinArgb = AutumnPalette.RED_WINE_SHADOW,
    ),
    SCARLET_RED(
        isOrangeDominant = false,
        shadowArgb = AutumnPalette.RED_CRIMSON,
        bodyArgb = AutumnPalette.RED_SCARLET_HIGHLIGHT,
        highlightArgb = AutumnPalette.ORANGE_PUMPKIN,
        veinArgb = AutumnPalette.RED_WINE_SHADOW,
    ),
    RUSSET_RED(
        isOrangeDominant = false,
        shadowArgb = AutumnPalette.RED_WINE_SHADOW,
        bodyArgb = AutumnPalette.RED_RUST,
        highlightArgb = AutumnPalette.RED_SCARLET_HIGHLIGHT,
        veinArgb = AutumnPalette.BARK_CREVICE_DARK,
    ),

    // 3 Reddish-hue variants blended into the Tasks header outline
    RUBY_RED(
        isOrangeDominant = false,
        shadowArgb = AutumnPalette.RED_GARNET_SHADOW,
        bodyArgb = AutumnPalette.RED_RUBY_MID,
        highlightArgb = AutumnPalette.RED_CARMINE_BRIGHT,
        veinArgb = AutumnPalette.RED_ROSEWOOD_VEIN,
        isReddishHeaderHue = true,
    ),
    CARMINE_RED(
        isOrangeDominant = false,
        shadowArgb = AutumnPalette.RED_RUBY_MID,
        bodyArgb = AutumnPalette.RED_CARMINE_BRIGHT,
        highlightArgb = AutumnPalette.RED_VERMILION_HIGHLIGHT,
        veinArgb = AutumnPalette.RED_GARNET_SHADOW,
        isReddishHeaderHue = true,
    ),
    GARNET_ROSE(
        isOrangeDominant = false,
        shadowArgb = AutumnPalette.RED_GARNET_SHADOW,
        bodyArgb = AutumnPalette.RED_CARMINE_BRIGHT,
        highlightArgb = AutumnPalette.RED_VERMILION_HIGHLIGHT,
        veinArgb = AutumnPalette.RED_ROSEWOOD_VEIN,
        isReddishHeaderHue = true,
    );

    companion object {
        private val orangeTones = entries.filter { it.isOrangeDominant }
        private val redTones = entries.filter { !it.isOrangeDominant && !it.isReddishHeaderHue }
        private val reddishHeaderTones = entries.filter { it.isReddishHeaderHue }

        /**
         * Selects a tone using a ~72% orange / ~28% red distribution from [unitRandom] in [0, 1).
         */
        fun selectWeighted(unitRandom: Float, secondaryUnit: Float): LeafColorTone {
            val pool = if (unitRandom < 0.72f) orangeTones else redTones
            val index = (secondaryUnit * pool.size).toInt().coerceIn(0, pool.lastIndex)
            return pool[index]
        }

        /**
         * Selects a tone for the Tasks header outline, mixing existing autumn leaf sprites
         * (~55%) with the brighter reddish-hue leaf sprites (~45%).
         */
        fun selectTasksHeaderTone(unitRandom: Float, secondaryUnit: Float): LeafColorTone {
            if (unitRandom < 0.45f) {
                val index = (secondaryUnit * reddishHeaderTones.size)
                    .toInt()
                    .coerceIn(0, reddishHeaderTones.lastIndex)
                return reddishHeaderTones[index]
            }
            val normalized = ((unitRandom - 0.45f) / 0.55f).coerceIn(0f, 0.9999f)
            return selectWeighted(normalized, secondaryUnit)
        }
    }
}

/**
 * Composite key uniquely identifying a shared intrinsic leaf sprite in [LeafFlyweightFactory].
 */
data class FlyweightSpriteKey(
    val variant: LeafVariant,
    val colorTone: LeafColorTone,
    val rotationStep: Int,
    val sizeTier: LeafSizeTier = LeafSizeTier.LARGE,
)

/**
 * Intrinsic Flyweight sprite representing one pre-rasterized, immutable pixel-art leaf
 * for a given shape variant, color tone, size tier, and discrete 45-degree rotation step.
 *
 * Particles hold only extrinsic coordinates and simulation state and point to a shared
 * [LeafSpriteFlyweight] instance instead of allocating per-leaf bitmaps.
 */
class LeafSpriteFlyweight internal constructor(
    val key: FlyweightSpriteKey,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    private val pixelData: IntArray,
) {
    val activePixelCount: Int = pixelData.count { it != 0 }

    /** Returns the ARGB pixel at ([localX], [localY]) inside this sprite. */
    fun pixelAt(localX: Int, localY: Int): Int {
        if (localX !in 0 until width || localY !in 0 until height) return 0
        return pixelData[localY * width + localX]
    }

    /** Returns a defensive copy of the sprite pixels for inspection or testing. */
    fun copyPixels(): IntArray = pixelData.copyOf()

    /**
     * Draws this shared flyweight sprite into [buffer] centered at the extrinsic
     * grid coordinates ([centerX], [centerY]).
     */
    fun renderTo(buffer: PixelBuffer, centerX: Int, centerY: Int) {
        buffer.blitSprite(pixelData, width, height, centerX, centerY)
    }
}

/**
 * Flyweight factory and object pool that creates and caches [LeafSpriteFlyweight] instances.
 *
 * At most 3 * 9 * 8 * 4 = 864 sprite instances ever exist in memory, regardless of how many
 * hundreds or thousands of leaves spawn and fall over the lifetime of the simulation.
 */
class LeafFlyweightFactory {
    private val pool = mutableMapOf<FlyweightSpriteKey, LeafSpriteFlyweight>()

    var totalRequests: Long = 0L
        private set

    var cacheHits: Long = 0L
        private set

    val cachedSpriteCount: Int
        get() = pool.size

    /**
     * Retrieves the shared [LeafSpriteFlyweight] for ([variant], [colorTone], [rotationStep], [sizeTier]).
     * [rotationStep] is normalized modulo [ROTATION_STEPS] so any integer step maps cleanly.
     */
    fun getSprite(
        variant: LeafVariant,
        colorTone: LeafColorTone,
        rotationStep: Int,
        sizeTier: LeafSizeTier = LeafSizeTier.LARGE,
    ): LeafSpriteFlyweight {
        val normalizedStep = ((rotationStep % ROTATION_STEPS) + ROTATION_STEPS) % ROTATION_STEPS
        val key = FlyweightSpriteKey(variant, colorTone, normalizedStep, sizeTier)
        totalRequests++

        val existing = pool[key]
        if (existing != null) {
            cacheHits++
            return existing
        }

        val created = buildFlyweight(key)
        pool[key] = created
        return created
    }

    /**
     * Pre-populates all intrinsic combinations in the Flyweight pool so frame-time
     * rendering performs zero allocations.
     */
    fun preloadAll() {
        for (sizeTier in LeafSizeTier.entries) {
            for (variant in LeafVariant.entries) {
                for (tone in LeafColorTone.entries) {
                    for (step in 0 until ROTATION_STEPS) {
                        val key = FlyweightSpriteKey(variant, tone, step, sizeTier)
                        if (key !in pool) {
                            pool[key] = buildFlyweight(key)
                        }
                    }
                }
            }
        }
    }

    private fun buildFlyweight(key: FlyweightSpriteKey): LeafSpriteFlyweight {
        val baseMask = when (key.sizeTier) {
            LeafSizeTier.TINY -> if (key.rotationStep % 2 == 0) tinyZeroDegreeMask() else tinyFortyFiveDegreeMask()
            LeafSizeTier.SMALL -> if (key.rotationStep % 2 == 0) smallZeroDegreeMask() else smallFortyFiveDegreeMask()
            LeafSizeTier.MEDIUM -> if (key.rotationStep % 2 == 0) {
                mediumZeroDegreeMask(key.variant)
            } else {
                mediumFortyFiveDegreeMask(key.variant)
            }
            LeafSizeTier.LARGE -> if (key.rotationStep % 2 == 0) {
                canonicalZeroDegreeMask(key.variant)
            } else {
                canonicalFortyFiveDegreeMask(key.variant)
            }
        }
        val quarterTurns = key.rotationStep / 2
        val rotatedMask = rotateMaskClockwise90(baseMask, quarterTurns)
        val argbPixels = rasterizeMask(rotatedMask, key.colorTone)
        val size = rotatedMask.size
        return LeafSpriteFlyweight(
            key = key,
            width = size,
            height = size,
            rotationDegrees = key.rotationStep * 45,
            pixelData = argbPixels,
        )
    }

    private fun rasterizeMask(mask: Array<String>, tone: LeafColorTone): IntArray {
        val size = mask.size
        val out = IntArray(size * size)
        for (y in 0 until size) {
            val row = mask[y]
            for (x in 0 until size) {
                val color = when (row[x]) {
                    'h' -> tone.highlightArgb
                    'b' -> tone.bodyArgb
                    's' -> tone.shadowArgb
                    'v' -> tone.veinArgb
                    else -> 0
                }
                out[y * size + x] = color
            }
        }
        return out
    }

    private fun rotateMaskClockwise90(mask: Array<String>, quarterTurns: Int): Array<String> {
        val size = mask.size
        var current = mask
        repeat(quarterTurns % 4) {
            val next = Array(size) { y ->
                buildString(size) {
                    for (x in 0 until size) {
                        // Clockwise 90 deg mapping: new[y][x] = old[N - 1 - x][y]
                        append(current[size - 1 - x][y])
                    }
                }
            }
            current = next
        }
        return current
    }

    private fun tinyZeroDegreeMask(): Array<String> = arrayOf(
        "...",
        ".b.",
        ".h.",
    )

    private fun tinyFortyFiveDegreeMask(): Array<String> = arrayOf(
        "h..",
        ".s.",
        "...",
    )

    private fun smallZeroDegreeMask(): Array<String> = arrayOf(
        "...",
        "hbh",
        ".v.",
    )

    private fun smallFortyFiveDegreeMask(): Array<String> = arrayOf(
        "..h",
        ".bv",
        "s..",
    )

    private fun mediumZeroDegreeMask(variant: LeafVariant): Array<String> = when (variant) {
        LeafVariant.BROAD_MAPLE -> arrayOf(
            ".....",
            "..h..",
            ".hbs.",
            "..bv.",
            ".....",
        )
        LeafVariant.TAPERED_OAK -> arrayOf(
            ".....",
            "..h..",
            ".hb..",
            "..vs.",
            "..v..",
        )
        LeafVariant.CURLED_BIRCH -> arrayOf(
            ".....",
            "..hh.",
            ".sb..",
            "..vs.",
            ".....",
        )
    }

    private fun mediumFortyFiveDegreeMask(variant: LeafVariant): Array<String> = when (variant) {
        LeafVariant.BROAD_MAPLE -> arrayOf(
            ".....",
            "...h.",
            "..hb.",
            ".svb.",
            ".....",
        )
        LeafVariant.TAPERED_OAK -> arrayOf(
            ".....",
            "...h.",
            "..bv.",
            ".hss.",
            ".....",
        )
        LeafVariant.CURLED_BIRCH -> arrayOf(
            ".....",
            "...hh",
            "..bv.",
            ".sv..",
            ".....",
        )
    }

    private fun canonicalZeroDegreeMask(variant: LeafVariant): Array<String> = when (variant) {
        LeafVariant.BROAD_MAPLE -> arrayOf(
            "..h..",
            "h.b.h",
            "hbvbh",
            ".svs.",
            "..v..",
        )
        LeafVariant.TAPERED_OAK -> arrayOf(
            "..h..",
            ".hbh.",
            ".svs.",
            ".bvb.",
            "..v..",
        )
        LeafVariant.CURLED_BIRCH -> arrayOf(
            "..hh.",
            ".hbvh",
            ".svb.",
            "..vs.",
            "..v..",
        )
    }

    private fun canonicalFortyFiveDegreeMask(variant: LeafVariant): Array<String> = when (variant) {
        LeafVariant.BROAD_MAPLE -> arrayOf(
            "..h.h",
            ".hbb.",
            ".svbh",
            "v.ss.",
            ".....",
        )
        LeafVariant.TAPERED_OAK -> arrayOf(
            "...hh",
            "..vb.",
            ".hvs.",
            ".bs..",
            "v....",
        )
        LeafVariant.CURLED_BIRCH -> arrayOf(
            "...h.",
            "..hbh",
            ".svb.",
            "v.s..",
            ".....",
        )
    }

    companion object {
        const val SPRITE_SIZE: Int = 5
        const val ROTATION_STEPS: Int = 8
    }
}
