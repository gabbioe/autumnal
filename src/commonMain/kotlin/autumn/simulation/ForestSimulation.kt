package autumn.simulation

import autumn.flyweight.LeafColorTone
import autumn.flyweight.LeafFlyweightFactory
import autumn.flyweight.LeafSizeTier
import autumn.flyweight.LeafVariant
import autumn.forest.CanopyLobeSpec
import autumn.forest.ForestTree
import autumn.forest.TreeSpec
import autumn.gfx.AutumnPalette
import autumn.gfx.PixelBuffer
import autumn.gfx.TreeColorVariation
import autumn.time.TimeOfDay
import autumn.time.currentLocalMinuteOfDay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Snapshot metrics exposed by the simulation for UI diagnostics and tests.
 */
data class SimulationStats(
    val fallingLeafCount: Int,
    val landedLeafCount: Int,
    val cachedFlyweights: Int,
    val totalSpriteLookups: Long,
    val flyweightCacheHits: Long,
    val timeOfDay: TimeOfDay,
    val minuteOfDay: Int,
)

/**
 * Pixel-art sun placement and 3-stop palette (`[rim, mid, core]`).
 */
data class SkySun(
    val centerX: Int,
    val centerY: Int,
    val radius: Int,
    val ramp: IntArray,
)

/**
 * Configuration for an individual static background tree rendered in one of 5 depth tiers.
 */
data class StaticTreeSpec(
    val baseX: Int,
    val baseY: Int,
    val trunkHeight: Int,
    val trunkRadius: Int,
    val canopyScale: Float,
    val tierIndex: Int,
    val seed: Int,
    val colorVariation: TreeColorVariation,
    val isTallEmergent: Boolean = false,
)

/**
 * Pixel-art stone cluster placed either in the static background or interactive foreground floor.
 */
data class ForestRockSpec(
    val centerX: Int,
    val baseY: Int,
    val radiusX: Int,
    val radiusY: Int,
    val isForeground: Boolean,
    val seed: Int,
)

/**
 * Multi-lobe green shrub placed either in the static background or foreground undergrowth.
 */
data class ForestBushSpec(
    val centerX: Int,
    val baseY: Int,
    val radiusX: Int,
    val radiusY: Int,
    val isForeground: Boolean,
    val seed: Int,
)

/**
 * Color ramp bundle for a single distance tier of static background trees.
 */
data class StaticTreeStyle(
    val barkDark: Int,
    val barkMain: Int,
    val barkLight: Int,
    val orangeDark: Int,
    val orangeMain: Int,
    val orangeLight: Int,
    val redDark: Int,
    val redLight: Int,
) {
    /** Returns a copy of this tier palette shifted by [variation]. */
    fun withVariation(variation: TreeColorVariation): StaticTreeStyle {
        val b = variation.brightnessDelta
        val s = variation.saturationDelta
        return StaticTreeStyle(
            barkDark = AutumnPalette.adjustBrightnessAndSaturation(barkDark, b, s),
            barkMain = AutumnPalette.adjustBrightnessAndSaturation(barkMain, b, s),
            barkLight = AutumnPalette.adjustBrightnessAndSaturation(barkLight, b, s),
            orangeDark = AutumnPalette.adjustBrightnessAndSaturation(orangeDark, b, s),
            orangeMain = AutumnPalette.adjustBrightnessAndSaturation(orangeMain, b, s),
            orangeLight = AutumnPalette.adjustBrightnessAndSaturation(orangeLight, b, s),
            redDark = AutumnPalette.adjustBrightnessAndSaturation(redDark, b, s),
            redLight = AutumnPalette.adjustBrightnessAndSaturation(redLight, b, s),
        )
    }
}

/**
 * Platform-agnostic simulation engine managing the autumn forest scene:
 * - Live local-clock day/night sky cycle (Morning light-blue gradient + half-occluded left sun,
 *   Day darker solid blue + clear left sun, Evening sunset gradient + right sun, Night solid
 *   darkest purple + fluttering yellow [SkyStar]s)
 * - Full-coverage static endless background forest (128 trees across 5 depth-darkened tiers
 *   receding into abyssal horizon darkness, with per-tree ±10% brightness/saturation shifts)
 * - Cohesive undulating forest floor with terrain contours, moss, leaf drifts, and root shadows
 * - Foreground/background rocks and green bushes alongside 5 massive foreground [ForestTree]s
 * - Active falling and landed [LeafParticle] instances backed by [LeafFlyweightFactory]
 */
class ForestSimulation(
    seed: Int = 2026,
    val flyweightFactory: LeafFlyweightFactory = LeafFlyweightFactory(),
    private val minuteOfDayProvider: () -> Int = { currentLocalMinuteOfDay() },
) {
    private val random = Random(seed)
    private val skyPixels = IntArray(PixelBuffer.VIRTUAL_WIDTH * PixelBuffer.VIRTUAL_HEIGHT)
    private val staticForestOverlayPixels = IntArray(PixelBuffer.VIRTUAL_WIDTH * PixelBuffer.VIRTUAL_HEIGHT)
    private val foregroundOccupancy = BooleanArray(PixelBuffer.VIRTUAL_WIDTH * PixelBuffer.VIRTUAL_HEIGHT)

    private val variationCatalog = buildVariationCatalog()

    val trees: List<ForestTree> = createForestTrees(variationCatalog.foregroundVariations)
    val staticBackgroundTrees: List<StaticTreeSpec> = createStaticBackgroundTrees(variationCatalog.staticVariations)
    private val backgroundLeafSourceTrees: List<StaticTreeSpec> =
        staticBackgroundTrees.filter { it.tierIndex == 4 && it.baseY >= GROUND_TOP_Y }
    val rocks: List<ForestRockSpec> = createForestRocks()
    val bushes: List<ForestBushSpec> = createForestBushes()
    val stars: List<SkyStar> = createSkyStars()
    private val activeLeaves = mutableListOf<LeafParticle>()

    private val morningSun: SkySun
    private val daySun: SkySun
    private val eveningSun: SkySun

    val leaves: List<LeafParticle>
        get() = activeLeaves

    var elapsedSeconds: Float = 0f
        private set

    var minuteOfDay: Int = 0
        private set

    var timeOfDay: TimeOfDay = TimeOfDay.NIGHT
        private set

    private var nextLeafId: Long = 1L
    private var spawnAccumulator: Float = 0f
    private var gustWindBoost: Float = 0f

    init {
        flyweightFactory.preloadAll()
        minuteOfDay = normalizeMinute(minuteOfDayProvider())
        timeOfDay = TimeOfDay.fromMinuteOfDay(minuteOfDay)
        bakeSkyPixels(timeOfDay)
        bakeStaticForestOverlay()
        buildForegroundOccupancy()
        morningSun = placeMorningSun()
        daySun = placeDaySun()
        eveningSun = placeEveningSun()
        seedInitialScene()
    }

    /** Returns the baked sky color at ([x], [y]), or 0 if out of bounds. */
    fun skyPixelAt(x: Int, y: Int): Int {
        if (x !in 0 until PixelBuffer.VIRTUAL_WIDTH || y !in 0 until PixelBuffer.VIRTUAL_HEIGHT) return 0
        return skyPixels[y * PixelBuffer.VIRTUAL_WIDTH + x]
    }

    /** Returns the static background forest/ground overlay pixel at ([x], [y]), or 0 if sky shows through. */
    fun staticOverlayPixelAt(x: Int, y: Int): Int {
        if (x !in 0 until PixelBuffer.VIRTUAL_WIDTH || y !in 0 until PixelBuffer.VIRTUAL_HEIGHT) return 0
        return staticForestOverlayPixels[y * PixelBuffer.VIRTUAL_WIDTH + x]
    }

    /**
     * Re-reads [minuteOfDayProvider] and re-bakes both the sky and the lit static background
     * forest whenever the [TimeOfDay] phase changes.
     */
    fun refreshTimeOfDay() {
        val currentMinute = normalizeMinute(minuteOfDayProvider())
        minuteOfDay = currentMinute
        val nextPhase = TimeOfDay.fromMinuteOfDay(currentMinute)
        if (nextPhase != timeOfDay) {
            timeOfDay = nextPhase
            bakeSkyPixels(nextPhase)
            bakeStaticForestOverlay()
        }
    }

    /**
     * Advances live time-of-day state, star flutter timers, tree rustling, leaf descent,
     * rotation shifts, and 20-second ground removal by [deltaSeconds].
     */
    fun update(deltaSeconds: Float) {
        refreshTimeOfDay()
        if (deltaSeconds <= 0f) return
        var remaining = deltaSeconds
        while (remaining > 0f) {
            val step = if (remaining > MAX_STEP_SECONDS) MAX_STEP_SECONDS else remaining
            stepOnce(step)
            remaining -= step
        }
    }

    /**
     * Triggers an interactive wind gust and canopy rustle centered near ([logicalX], [logicalY]).
     */
    fun triggerGustAt(
        logicalX: Float,
        logicalY: Float,
        dragVx: Float = 0f,
    ) {
        val clampedX = logicalX.coerceIn(0f, PixelBuffer.VIRTUAL_WIDTH.toFloat())
        val clampedY = logicalY.coerceIn(0f, PixelBuffer.VIRTUAL_HEIGHT.toFloat())

        gustWindBoost = (gustWindBoost + dragVx.coerceIn(-12f, 12f) * 0.25f + 0.55f)
            .coerceIn(-3.5f, 3.5f)

        var closestTree: ForestTree? = null
        var closestDistSq = Float.MAX_VALUE
        var excitedAny = false

        for (tree in trees) {
            val dx = clampedX - tree.canopyCenterX
            val dy = clampedY - tree.canopyCenterY
            val distSq = dx * dx + dy * dy
            if (distSq < closestDistSq) {
                closestDistSq = distSq
                closestTree = tree
            }
            val reach = (tree.canopyRadiusEstimate + 18f)
            if (distSq <= reach * reach) {
                tree.excite(1.1f)
                spawnLeavesFromTree(tree, count = 2, initialVx = dragVx * 0.35f)
                excitedAny = true
            }
        }

        if (!excitedAny && closestTree != null) {
            closestTree.excite(0.85f)
            spawnLeavesFromTree(closestTree, count = 2, initialVx = dragVx * 0.25f)
        }
    }

    /**
     * Spawns a deterministic or custom leaf particle, useful both for bursts and unit tests.
     */
    fun spawnLeaf(
        x: Float,
        y: Float,
        groundY: Float,
        vy: Float = 9.5f,
        vx: Float = 0f,
        swayAmplitude: Float = 6.0f,
        swaySpeed: Float = 2.0f,
        rotationStep: Int = 0,
        rotationInterval: Float = 0.45f,
        variant: LeafVariant = LeafVariant.BROAD_MAPLE,
        colorTone: LeafColorTone = LeafColorTone.AMBER_GOLD,
        sizeTier: LeafSizeTier = LeafSizeTier.LARGE,
        sourceTreeBaseY: Int = groundY.roundToInt(),
        minLandingX: Float = -6f,
        maxLandingX: Float = PixelBuffer.VIRTUAL_WIDTH + 6f,
    ): LeafParticle {
        val particle = LeafParticle(
            id = nextLeafId++,
            x = x,
            y = y,
            vx = vx,
            vy = vy,
            swayPhase = random.nextFloat() * (2f * PI.toFloat()),
            swaySpeed = swaySpeed,
            swayAmplitude = swayAmplitude,
            rotationStep = ((rotationStep % LeafFlyweightFactory.ROTATION_STEPS) +
                LeafFlyweightFactory.ROTATION_STEPS) % LeafFlyweightFactory.ROTATION_STEPS,
            rotationTimer = 0f,
            rotationInterval = rotationInterval,
            groundY = groundY.coerceIn(GROUND_TOP_Y.toFloat(), (PixelBuffer.VIRTUAL_HEIGHT - 2).toFloat()),
            variant = variant,
            colorTone = colorTone,
            sizeTier = sizeTier,
            sourceTreeBaseY = sourceTreeBaseY,
            minLandingX = minLandingX,
            maxLandingX = maxLandingX,
        )
        activeLeaves.add(particle)
        return particle
    }

    /**
     * Renders the entire forest scene into [buffer] at virtual pixel resolution (240x135):
     * 1) current phase sky, 2) fluttering yellow stars (at night) or sun disc + rays,
     * 3) endless static background forest, bushes, rocks, and floor, 4) depth-sorted
     * foreground trees, bushes, rocks, and distance-scaled falling/landed leaves.
     */
    fun renderTo(buffer: PixelBuffer) {
        skyPixels.copyInto(buffer.pixels)

        if (timeOfDay == TimeOfDay.NIGHT) {
            for (star in stars) {
                star.renderTo(buffer)
            }
        }

        renderSun(buffer)

        val dst = buffer.pixels
        for (i in staticForestOverlayPixels.indices) {
            val fg = staticForestOverlayPixels[i]
            if (fg != 0) {
                dst[i] = fg
            }
        }

        renderForegroundSceneElements(buffer)
    }

    /** Returns live particle, time-of-day, and Flyweight pool metrics. */
    fun stats(): SimulationStats {
        var falling = 0
        var landed = 0
        for (leaf in activeLeaves) {
            if (leaf.state == LeafLifecycleState.FALLING) falling++ else landed++
        }
        return SimulationStats(
            fallingLeafCount = falling,
            landedLeafCount = landed,
            cachedFlyweights = flyweightFactory.cachedSpriteCount,
            totalSpriteLookups = flyweightFactory.totalRequests,
            flyweightCacheHits = flyweightFactory.cacheHits,
            timeOfDay = timeOfDay,
            minuteOfDay = minuteOfDay,
        )
    }

    /**
     * Returns `(x, y, argb)` pixels for the current phase's pixel-art sun disc,
     * or an empty list during [TimeOfDay.NIGHT].
     */
    fun sunDiscPixels(): List<Triple<Int, Int, Int>> {
        val sun = activeSunFor(timeOfDay) ?: return emptyList()
        val r = sun.radius
        val rSq = r * r
        val highlightOffset = -(r / 2)
        val out = ArrayList<Triple<Int, Int, Int>>(rSq * 4)

        for (dy in -r..r) {
            val py = sun.centerY + dy
            if (py !in 0 until PixelBuffer.VIRTUAL_HEIGHT) continue
            for (dx in -r..r) {
                val distSq = dx * dx + dy * dy
                if (distSq > rSq) continue
                val px = sun.centerX + dx
                if (px !in 0 until PixelBuffer.VIRTUAL_WIDTH) continue

                val normDist = sqrt(distSq.toFloat()) / r
                val color = when {
                    dx == highlightOffset && dy == highlightOffset -> sun.ramp[2]
                    normDist > 0.80f -> sun.ramp[0]
                    normDist > 0.45f -> sun.ramp[1]
                    else -> sun.ramp[2]
                }
                out += Triple(px, py, color)
            }
        }
        return out
    }

    private fun activeSunFor(phase: TimeOfDay): SkySun? = when (phase) {
        TimeOfDay.MORNING -> morningSun
        TimeOfDay.DAY -> daySun
        TimeOfDay.EVENING -> eveningSun
        TimeOfDay.NIGHT -> null
    }

    private fun renderSun(buffer: PixelBuffer) {
        val sun = activeSunFor(timeOfDay) ?: return
        for ((x, y, argb) in sunDiscPixels()) {
            buffer.setPixel(x, y, argb)
        }
        if (timeOfDay != TimeOfDay.MORNING) {
            val rayDist = sun.radius + 2
            val diag = (rayDist * 0.7071f).roundToInt()
            val rim = sun.ramp[0]
            val rayOffsets = arrayOf(
                rayDist to 0,
                -rayDist to 0,
                0 to rayDist,
                0 to -rayDist,
                diag to diag,
                -diag to diag,
                diag to -diag,
                -diag to -diag,
            )
            for ((dx, dy) in rayOffsets) {
                buffer.setPixel(sun.centerX + dx, sun.centerY + dy, rim)
            }
        }
    }

    private fun drawLeaf(buffer: PixelBuffer, leaf: LeafParticle) {
        val sprite = flyweightFactory.getSprite(
            variant = leaf.variant,
            colorTone = leaf.colorTone,
            rotationStep = leaf.rotationStep,
            sizeTier = leaf.sizeTier,
        )
        val centerX = leaf.x.roundToInt()
        val centerY = leaf.y.roundToInt()
        val startX = centerX - sprite.width / 2
        val startY = centerY - sprite.height / 2
        val leafGroundY = leaf.groundY.roundToInt().coerceAtLeast(GROUND_TOP_Y)
        for (ly in 0 until sprite.height) {
            for (lx in 0 until sprite.width) {
                val raw = sprite.pixelAt(lx, ly)
                if (raw == 0) continue
                val px = startX + lx
                val py = startY + ly
                val shaded = AutumnPalette.shadeTreePixel(
                    argb = raw,
                    x = px,
                    y = py,
                    treeCenterX = centerX,
                    treeSpanHalfWidth = sprite.width,
                    treeTopY = 16,
                    treeBaseY = leafGroundY,
                    timeOfDay = timeOfDay,
                )
                buffer.setPixel(px, py, shaded)
            }
        }
    }

    private fun stepOnce(dt: Float) {
        elapsedSeconds += dt
        val ambientWind = 0.45f + 0.35f * sin(elapsedSeconds * 0.65f) + abs(gustWindBoost) * 0.35f
        val directionalWind = 2.4f * sin(elapsedSeconds * 0.42f) +
            0.55f * cos(elapsedSeconds * 0.19f) +
            gustWindBoost * 4.5f
        gustWindBoost *= (1f - dt * 1.1f).coerceAtLeast(0f)

        for (star in stars) {
            star.update(dt)
        }

        for (tree in trees) {
            tree.decayExcitation(dt)
            tree.updateRustle(elapsedSeconds, ambientWind)
        }

        updateLeaves(dt, directionalWind)
        spawnAmbientLeaves(dt)
    }

    private fun updateLeaves(dt: Float, directionalWind: Float) {
        val iterator = activeLeaves.iterator()
        while (iterator.hasNext()) {
            val leaf = iterator.next()
            when (leaf.state) {
                LeafLifecycleState.FALLING -> {
                    leaf.swayPhase += leaf.swaySpeed * dt
                    val swayVx = cos(leaf.swayPhase) * leaf.swayAmplitude
                    val windScale = 0.55f + 0.45f * leaf.sizeTier.distanceScale
                    val totalVx = leaf.vx + swayVx + directionalWind * windScale

                    leaf.x += totalVx * dt
                    leaf.y += leaf.vy * dt
                    leaf.vx *= (1f - dt * 1.3f).coerceAtLeast(0f)

                    if (leaf.minLandingX >= 0f && leaf.maxLandingX <= PixelBuffer.VIRTUAL_WIDTH) {
                        if (leaf.x < leaf.minLandingX) {
                            leaf.x = leaf.minLandingX
                            leaf.vx = abs(leaf.vx) * 0.4f
                            leaf.swayPhase += PI.toFloat() * 0.5f
                        } else if (leaf.x > leaf.maxLandingX) {
                            leaf.x = leaf.maxLandingX
                            leaf.vx = -abs(leaf.vx) * 0.4f
                            leaf.swayPhase += PI.toFloat() * 0.5f
                        }
                    } else {
                        if (leaf.x < -6f) {
                            leaf.x += PixelBuffer.VIRTUAL_WIDTH + 10f
                        } else if (leaf.x > PixelBuffer.VIRTUAL_WIDTH + 6f) {
                            leaf.x -= PixelBuffer.VIRTUAL_WIDTH + 10f
                        }
                    }

                    leaf.rotationTimer += dt
                    val currentSign = if (swayVx >= 0f) 1 else -1
                    val reversedSway = currentSign != leaf.previousSwaySign
                    leaf.previousSwaySign = currentSign

                    if (leaf.rotationTimer >= leaf.rotationInterval || reversedSway) {
                        if (leaf.rotationTimer >= leaf.rotationInterval) {
                            leaf.rotationTimer -= leaf.rotationInterval
                        }
                        val stepDelta = if (leaf.id % 3L == 0L) 1 else currentSign
                        leaf.rotationStep = ((leaf.rotationStep + stepDelta) %
                            LeafFlyweightFactory.ROTATION_STEPS +
                            LeafFlyweightFactory.ROTATION_STEPS) % LeafFlyweightFactory.ROTATION_STEPS
                    }

                    if (leaf.y >= leaf.groundY) {
                        leaf.y = leaf.groundY
                        leaf.state = LeafLifecycleState.LANDED
                        leaf.landedTimeSeconds = 0f
                        leaf.rotationStep = if (leaf.rotationStep in 2..5) 4 else 0
                    }
                }

                LeafLifecycleState.LANDED -> {
                    leaf.landedTimeSeconds += dt
                    if (leaf.landedTimeSeconds >= LANDED_LEAF_LIFETIME_SECONDS) {
                        iterator.remove()
                    }
                }
            }
        }
    }

    private fun spawnAmbientLeaves(dt: Float) {
        val fallingCount = activeLeaves.count { it.state == LeafLifecycleState.FALLING }
        if (fallingCount >= MAX_FALLING_LEAVES) return

        spawnAccumulator += dt * AMBIENT_SPAWN_RATE_PER_SECOND
        while (spawnAccumulator >= 1f && activeLeaves.size < MAX_TOTAL_LEAVES) {
            spawnAccumulator -= 1f
            if (backgroundLeafSourceTrees.isNotEmpty() && random.nextFloat() < 0.22f) {
                val bgSpec = backgroundLeafSourceTrees[random.nextInt(backgroundLeafSourceTrees.size)]
                spawnLeafFromBackgroundTree(bgSpec)
            } else {
                val tree = trees[random.nextInt(trees.size)]
                spawnLeavesFromTree(tree, count = 1, initialVx = 0f)
            }
        }
    }

    private fun spawnLeavesFromTree(
        tree: ForestTree,
        count: Int,
        initialVx: Float,
    ) {
        val sizeTier = tree.leafSizeTier
        val distanceScale = sizeTier.distanceScale
        val speedScale = 0.72f + 0.28f * distanceScale
        val groundYRange = tree.logicalGroundYRange()
        val groundXRange = tree.logicalGroundXRange()
        val groundSpan = (groundYRange.endInclusive - groundYRange.start).coerceAtLeast(0f)

        repeat(count) {
            if (activeLeaves.size >= MAX_TOTAL_LEAVES) return
            val (rawSx, rawSy) = tree.sampleCanopyPoint(random.nextFloat())
            val sx = rawSx.toFloat().coerceIn(groundXRange.start, groundXRange.endInclusive)
            val variant = LeafVariant.entries[random.nextInt(LeafVariant.entries.size)]
            val tone = LeafColorTone.selectWeighted(random.nextFloat(), random.nextFloat())
            val groundY = groundYRange.start + random.nextFloat() * groundSpan

            spawnLeaf(
                x = sx,
                y = rawSy.toFloat(),
                groundY = groundY,
                vy = (7.2f + random.nextFloat() * 4.8f) * speedScale,
                vx = (initialVx + (random.nextFloat() - 0.5f) * 3.0f) * speedScale,
                swayAmplitude = (5.5f + random.nextFloat() * 5.0f) * speedScale,
                swaySpeed = 1.7f + random.nextFloat() * 1.1f,
                rotationStep = random.nextInt(LeafFlyweightFactory.ROTATION_STEPS),
                rotationInterval = 0.36f + random.nextFloat() * 0.28f,
                variant = variant,
                colorTone = tone,
                sizeTier = sizeTier,
                sourceTreeBaseY = tree.spec.baseY,
                minLandingX = groundXRange.start,
                maxLandingX = groundXRange.endInclusive,
            )
        }
    }

    private fun spawnLeafFromBackgroundTree(spec: StaticTreeSpec): LeafParticle {
        val sizeTier = LeafSizeTier.TINY
        val distanceScale = sizeTier.distanceScale
        val speedScale = 0.70f + 0.30f * distanceScale
        val span = (13f * spec.canopyScale).coerceAtLeast(8f)
        val minX = (spec.baseX - span).coerceIn(2f, PixelBuffer.VIRTUAL_WIDTH - 4f)
        val maxX = (spec.baseX + span).coerceIn(minX, PixelBuffer.VIRTUAL_WIDTH - 3f)
        val sx = (spec.baseX + (random.nextFloat() * 2f - 1f) * span * 0.7f).coerceIn(minX, maxX)
        val crownY = (spec.baseY - spec.trunkHeight).coerceAtLeast(46)
        val sy = (crownY + random.nextFloat() * 12f - 4f).coerceIn(46f, (spec.baseY - 12).toFloat())
        val groundY = (spec.baseY.toFloat() + random.nextFloat() * 1.5f)
            .coerceIn(GROUND_TOP_Y.toFloat(), (PixelBuffer.VIRTUAL_HEIGHT - 2).toFloat())

        return spawnLeaf(
            x = sx,
            y = sy,
            groundY = groundY,
            vy = (6.8f + random.nextFloat() * 3.4f) * speedScale,
            vx = (random.nextFloat() - 0.5f) * 1.8f,
            swayAmplitude = 3.0f + random.nextFloat() * 2.2f,
            swaySpeed = 1.6f + random.nextFloat() * 1.0f,
            rotationStep = random.nextInt(LeafFlyweightFactory.ROTATION_STEPS),
            rotationInterval = 0.38f + random.nextFloat() * 0.26f,
            variant = LeafVariant.entries[random.nextInt(LeafVariant.entries.size)],
            colorTone = LeafColorTone.selectWeighted(random.nextFloat(), random.nextFloat()),
            sizeTier = sizeTier,
            sourceTreeBaseY = spec.baseY,
            minLandingX = minX,
            maxLandingX = maxX,
        )
    }

    private fun seedInitialScene() {
        repeat(16) { index ->
            val tree = trees[index % trees.size]
            val sizeTier = tree.leafSizeTier
            val speedScale = 0.72f + 0.28f * sizeTier.distanceScale
            val groundYRange = tree.logicalGroundYRange()
            val groundXRange = tree.logicalGroundXRange()
            val groundY = groundYRange.start +
                random.nextFloat() * (groundYRange.endInclusive - groundYRange.start).coerceAtLeast(0f)
            val (rawSx, rawSy) = tree.sampleCanopyPoint(random.nextFloat())
            val sx = rawSx.toFloat().coerceIn(groundXRange.start, groundXRange.endInclusive)
            val startY = rawSy.coerceAtLeast(46).toFloat()
            val initialY = startY + random.nextFloat() * ((groundY - startY).coerceAtLeast(4f) * 0.85f)

            spawnLeaf(
                x = sx,
                y = initialY,
                groundY = groundY,
                vy = (7.4f + random.nextFloat() * 4.6f) * speedScale,
                swayAmplitude = (5.5f + random.nextFloat() * 4.5f) * speedScale,
                swaySpeed = 1.7f + random.nextFloat() * 1.1f,
                rotationStep = random.nextInt(LeafFlyweightFactory.ROTATION_STEPS),
                rotationInterval = 0.38f + random.nextFloat() * 0.26f,
                variant = LeafVariant.entries[random.nextInt(LeafVariant.entries.size)],
                colorTone = LeafColorTone.selectWeighted(random.nextFloat(), random.nextFloat()),
                sizeTier = sizeTier,
                sourceTreeBaseY = tree.spec.baseY,
                minLandingX = groundXRange.start,
                maxLandingX = groundXRange.endInclusive,
            )
        }
        if (backgroundLeafSourceTrees.isNotEmpty()) {
            repeat(5) { idx ->
                val spec = backgroundLeafSourceTrees[(idx * 3) % backgroundLeafSourceTrees.size]
                val leaf = spawnLeafFromBackgroundTree(spec)
                val startY = leaf.y
                leaf.y = startY + random.nextFloat() * ((leaf.groundY - startY).coerceAtLeast(4f) * 0.85f)
            }
        }
    }

    /**
     * Generates distinct `(brightnessDelta, saturationDelta)` combinations in [-0.10, +0.10]
     * from an 11x11 grid (121 combinations), guaranteeing at most 2 trees share any pair across
     * the 125 total trees (5 foreground + 120 static background).
     */
    private fun buildVariationCatalog(): VariationCatalog {
        val foreground = listOf(
            TreeColorVariation(-0.10f, -0.10f),
            TreeColorVariation(0.10f, -0.10f),
            TreeColorVariation(-0.10f, 0.10f),
            TreeColorVariation(0.10f, 0.10f),
            TreeColorVariation(0.08f, -0.06f),
        )
        val foregroundSet = foreground.toSet()

        val steps = intArrayOf(-10, -8, -6, -4, -2, 0, 2, 4, 6, 8, 10)
        val remaining = mutableListOf<TreeColorVariation>()
        for (b in steps) {
            for (s in steps) {
                val candidate = TreeColorVariation(b / 100f, s / 100f)
                if (candidate !in foregroundSet) {
                    remaining += candidate
                }
            }
        }

        // Deterministic Fisher-Yates shuffle so neighboring trees get varied shades
        val shuffleRng = Random(4099)
        for (i in remaining.lastIndex downTo 1) {
            val j = shuffleRng.nextInt(i + 1)
            val tmp = remaining[i]
            remaining[i] = remaining[j]
            remaining[j] = tmp
        }

        // 116 unused pairs + 4 reused once = 120 assignments (max 2 trees per combination total)
        val staticPool = mutableListOf<TreeColorVariation>()
        staticPool.addAll(remaining)
        for (i in 0 until (STATIC_TREE_COUNT - remaining.size)) {
            staticPool.add(remaining[i])
        }

        return VariationCatalog(foreground, staticPool)
    }

    private data class VariationCatalog(
        val foregroundVariations: List<TreeColorVariation>,
        val staticVariations: List<TreeColorVariation>,
    )

    private fun normalizeMinute(minute: Int): Int = ((minute % 1440) + 1440) % 1440

    /**
     * Marks foreground tree trunk and canopy positions dilated by 1 pixel so sun placement
     * accounts for rustling fringe motion.
     */
    private fun buildForegroundOccupancy() {
        foregroundOccupancy.fill(false)
        val w = PixelBuffer.VIRTUAL_WIDTH
        val h = PixelBuffer.VIRTUAL_HEIGHT
        for (tree in trees) {
            for (px in tree.trunkPixels) {
                markOccupiedDilated(px.x, px.y, w, h)
            }
            for (cell in tree.canopyCells) {
                markOccupiedDilated(cell.x, cell.y, w, h)
            }
        }
    }

    private fun markOccupiedDilated(cx: Int, cy: Int, w: Int, h: Int) {
        for (dy in -1..1) {
            val py = cy + dy
            if (py !in 0 until h) continue
            for (dx in -1..1) {
                val px = cx + dx
                if (px in 0 until w) {
                    foregroundOccupancy[py * w + px] = true
                }
            }
        }
    }

    private fun coverage(cx: Int, cy: Int, r: Int, dilate: Int = 0): Float {
        val w = PixelBuffer.VIRTUAL_WIDTH
        val h = PixelBuffer.VIRTUAL_HEIGHT
        val effR = r + dilate
        val effRSq = effR * effR
        var total = 0
        var occluded = 0

        for (dy in -effR..effR) {
            val py = cy + dy
            if (py !in 0 until h) continue
            for (dx in -effR..effR) {
                if (dx * dx + dy * dy > effRSq) continue
                val px = cx + dx
                if (px !in 0 until w) continue
                total++
                val idx = py * w + px
                if (staticForestOverlayPixels[idx] != 0 || foregroundOccupancy[idx]) {
                    occluded++
                }
            }
        }
        return if (total == 0) 1f else occluded.toFloat() / total
    }

    private fun placeMorningSun(): SkySun {
        val r = 8
        val cx = 20
        var bestCy = r
        var bestDiff = Float.MAX_VALUE
        for (cy in r..44) {
            val diff = abs(coverage(cx, cy, r) - 0.5f)
            if (diff < bestDiff) {
                bestDiff = diff
                bestCy = cy
            }
        }
        return SkySun(cx, bestCy, r, AutumnPalette.sunMorningRamp)
    }

    private fun placeDaySun(): SkySun {
        val r = 7
        var bestCx = 40
        var bestCy = r + 2
        var minCov = Float.MAX_VALUE
        for (cx in 40..110) {
            for (cy in (r + 2)..28) {
                val cov = coverage(cx, cy, r, dilate = 3)
                if (cov == 0f) {
                    return SkySun(cx, cy, r, AutumnPalette.sunDayRamp)
                }
                if (cov < minCov) {
                    minCov = cov
                    bestCx = cx
                    bestCy = cy
                }
            }
        }
        return SkySun(bestCx, bestCy, r, AutumnPalette.sunDayRamp)
    }

    private fun placeEveningSun(): SkySun {
        val r = 9
        val maxCx = PixelBuffer.VIRTUAL_WIDTH - 1 - r
        var bestCx = maxCx
        var bestCy = 34
        var minCov = Float.MAX_VALUE
        for (cx in maxCx downTo 170) {
            for (cy in 34 downTo (r + 1)) {
                val cov = coverage(cx, cy, r, dilate = 3)
                if (cov <= 0.25f) {
                    return SkySun(cx, cy, r, AutumnPalette.sunEveningRamp)
                }
                if (cov < minCov) {
                    minCov = cov
                    bestCx = cx
                    bestCy = cy
                }
            }
        }
        return SkySun(bestCx, bestCy, r, AutumnPalette.sunEveningRamp)
    }

    /**
     * Bakes the sky pixels for [phase]: solid darkest purple at night, solid darker blue by day,
     * and 5-band checker-dithered gradients over y in 0..49 for morning and evening.
     */
    private fun bakeSkyPixels(phase: TimeOfDay) {
        when (phase) {
            TimeOfDay.NIGHT -> fillSolidSky(AutumnPalette.SKY_NIGHT_PURPLE)
            TimeOfDay.DAY -> fillSolidSky(AutumnPalette.SKY_DAY_BLUE)
            TimeOfDay.MORNING -> fillBandedSky(AutumnPalette.morningSkyRamp)
            TimeOfDay.EVENING -> fillBandedSky(AutumnPalette.eveningSkyRamp)
        }
    }

    private fun fillSolidSky(color: Int) {
        val w = PixelBuffer.VIRTUAL_WIDTH
        val h = PixelBuffer.VIRTUAL_HEIGHT
        for (y in 0 until h) {
            val rowColor = if (y >= GROUND_TOP_Y) AutumnPalette.GROUND_LOAM_DARK else color
            val rowOffset = y * w
            for (x in 0 until w) {
                skyPixels[rowOffset + x] = rowColor
            }
        }
    }

    private fun fillBandedSky(ramp: IntArray) {
        val w = PixelBuffer.VIRTUAL_WIDTH
        val h = PixelBuffer.VIRTUAL_HEIGHT
        for (y in 0 until h) {
            val rowOffset = y * w
            if (y >= GROUND_TOP_Y) {
                for (x in 0 until w) {
                    skyPixels[rowOffset + x] = AutumnPalette.GROUND_LOAM_DARK
                }
                continue
            }
            if (y >= 50) {
                val horizonColor = ramp.last()
                for (x in 0 until w) {
                    skyPixels[rowOffset + x] = horizonColor
                }
                continue
            }
            val band = (y / 10).coerceIn(0, ramp.lastIndex)
            val rowInBand = y % 10
            val baseColor = ramp[band]
            val nextColor = ramp[(band + 1).coerceAtMost(ramp.lastIndex)]
            val ditherRow = rowInBand >= 8 && band < ramp.lastIndex
            for (x in 0 until w) {
                val useNext = ditherRow && (((x + y) and 1) == 0)
                skyPixels[rowOffset + x] = if (useNext) nextColor else baseColor
            }
        }
    }

    private fun createSkyStars(): List<SkyStar> {
        val positions = listOf(
            14 to 7, 29 to 11, 44 to 6, 58 to 17, 73 to 9,
            88 to 23, 102 to 7, 114 to 16, 127 to 5, 138 to 22,
            151 to 10, 162 to 29, 174 to 7, 186 to 19, 197 to 9,
            208 to 25, 221 to 11, 233 to 17, 22 to 31, 49 to 33,
            94 to 36, 119 to 32, 146 to 38, 193 to 35, 227 to 33,
            81 to 14,
        )
        return positions.mapIndexed { idx, (x, y) ->
            val period = 2.1f + ((idx * 7) % 13) * 0.28f
            val initialTimer = ((idx * 0.83f + (idx % 5) * 0.41f) % period)
            SkyStar(
                id = idx,
                x = x,
                y = y,
                cyclePeriodSeconds = period,
                timerSeconds = initialTimer,
                hasCrossGlint = idx % 3 == 0,
            )
        }
    }

    private fun createStaticBackgroundTrees(variations: List<TreeColorVariation>): List<StaticTreeSpec> {
        val specs = mutableListOf<StaticTreeSpec>()
        var varIdx = 0

        // Tier 0: Abyssal infinite horizon grove — 28 very dark distant silhouettes
        for (i in 0 until 28) {
            val bx = 3 + (i * 234) / 27 + ((i * 3) % 3) - 1
            specs += StaticTreeSpec(
                baseX = bx.coerceIn(2, PixelBuffer.VIRTUAL_WIDTH - 3),
                baseY = 91 + (i % 6),
                trunkHeight = 36 + ((i * 5) % 10),
                trunkRadius = 1 + (i % 2),
                canopyScale = 0.76f + (i % 3) * 0.05f,
                tierIndex = 0,
                seed = 61 + i * 5,
                colorVariation = variations[varIdx++],
            )
        }

        // Tier 1: Deep horizon grove — 26 trees
        for (i in 0 until 26) {
            val bx = 4 + (i * 232) / 25 + ((i * 5) % 3) - 1
            specs += StaticTreeSpec(
                baseX = bx.coerceIn(2, PixelBuffer.VIRTUAL_WIDTH - 3),
                baseY = 95 + (i % 6),
                trunkHeight = 37 + ((i * 3) % 8),
                trunkRadius = 2,
                canopyScale = 0.88f + (i % 3) * 0.05f,
                tierIndex = 1,
                seed = 191 + i * 7,
                colorVariation = variations[varIdx++],
            )
        }

        // Tier 2: Far-distant grove — 24 trees
        for (i in 0 until 24) {
            val bx = 5 + (i * 230) / 23 + ((i * 4) % 4) - 2
            specs += StaticTreeSpec(
                baseX = bx.coerceIn(2, PixelBuffer.VIRTUAL_WIDTH - 3),
                baseY = 100 + (i % 5),
                trunkHeight = 38 + ((i * 5) % 8),
                trunkRadius = 2 + (i % 2),
                canopyScale = 1.00f + (i % 3) * 0.06f,
                tierIndex = 2,
                seed = 337 + i * 11,
                colorVariation = variations[varIdx++],
            )
        }

        // Tier 3: Mid-distant grove — 22 trees
        for (i in 0 until 22) {
            val bx = 6 + (i * 228) / 21 + ((i * 7) % 5) - 2
            specs += StaticTreeSpec(
                baseX = bx.coerceIn(2, PixelBuffer.VIRTUAL_WIDTH - 3),
                baseY = 105 + (i % 5),
                trunkHeight = 39 + ((i * 3) % 8),
                trunkRadius = 3 + (i % 2),
                canopyScale = 1.14f + (i % 3) * 0.06f,
                tierIndex = 3,
                seed = 509 + i * 13,
                colorVariation = variations[varIdx++],
            )
        }

        // Tier 4: Near-background grove — 20 larger static trees anchoring into the floor
        for (i in 0 until 20) {
            val bx = 7 + (i * 226) / 19 + ((i * 5) % 5) - 2
            specs += StaticTreeSpec(
                baseX = bx.coerceIn(3, PixelBuffer.VIRTUAL_WIDTH - 4),
                baseY = 109 + (i % 6),
                trunkHeight = 42 + ((i * 3) % 9),
                trunkRadius = 4 + (i % 2),
                canopyScale = 1.25f + (i % 3) * 0.06f,
                tierIndex = 4,
                seed = 701 + i * 17,
                colorVariation = variations[varIdx++],
            )
        }

        // 8 tall emergent background trees sticking above the horizon, strictly smaller when farther
        val tallSpecs = listOf(
            StaticTreeSpec(54, 92, 52, 2, 0.90f, 0, 901, variations[varIdx++], isTallEmergent = true),
            StaticTreeSpec(152, 93, 54, 2, 0.94f, 0, 907, variations[varIdx++], isTallEmergent = true),
            StaticTreeSpec(96, 96, 58, 2, 1.04f, 1, 911, variations[varIdx++], isTallEmergent = true),
            StaticTreeSpec(208, 97, 60, 3, 1.08f, 1, 919, variations[varIdx++], isTallEmergent = true),
            StaticTreeSpec(36, 101, 64, 3, 1.18f, 2, 929, variations[varIdx++], isTallEmergent = true),
            StaticTreeSpec(138, 102, 66, 3, 1.23f, 2, 937, variations[varIdx++], isTallEmergent = true),
            StaticTreeSpec(112, 106, 72, 4, 1.35f, 3, 941, variations[varIdx++], isTallEmergent = true),
            StaticTreeSpec(194, 111, 78, 5, 1.50f, 4, 947, variations[varIdx++], isTallEmergent = true),
        )
        specs.addAll(tallSpecs)

        return specs
    }

    private fun createForestRocks(): List<ForestRockSpec> = listOf(
        // 10 small background rocks nestled along clearing gaps of the floor horizon
        ForestRockSpec(centerX = 28, baseY = 110, radiusX = 2, radiusY = 1, isForeground = false, seed = 11),
        ForestRockSpec(centerX = 46, baseY = 109, radiusX = 3, radiusY = 2, isForeground = false, seed = 23),
        ForestRockSpec(centerX = 92, baseY = 111, radiusX = 2, radiusY = 1, isForeground = false, seed = 37),
        ForestRockSpec(centerX = 104, baseY = 110, radiusX = 3, radiusY = 2, isForeground = false, seed = 41),
        ForestRockSpec(centerX = 138, baseY = 109, radiusX = 2, radiusY = 1, isForeground = false, seed = 53),
        ForestRockSpec(centerX = 148, baseY = 111, radiusX = 3, radiusY = 2, isForeground = false, seed = 67),
        ForestRockSpec(centerX = 192, baseY = 110, radiusX = 2, radiusY = 1, isForeground = false, seed = 73),
        ForestRockSpec(centerX = 204, baseY = 112, radiusX = 3, radiusY = 2, isForeground = false, seed = 89),
        ForestRockSpec(centerX = 236, baseY = 110, radiusX = 2, radiusY = 1, isForeground = false, seed = 97),
        ForestRockSpec(centerX = 4, baseY = 111, radiusX = 2, radiusY = 1, isForeground = false, seed = 103),

        // 8 small foreground rocks scattered across the lower forest floor
        ForestRockSpec(centerX = 32, baseY = 123, radiusX = 4, radiusY = 2, isForeground = true, seed = 211),
        ForestRockSpec(centerX = 50, baseY = 130, radiusX = 3, radiusY = 2, isForeground = true, seed = 223),
        ForestRockSpec(centerX = 96, baseY = 125, radiusX = 5, radiusY = 3, isForeground = true, seed = 239),
        ForestRockSpec(centerX = 112, baseY = 132, radiusX = 4, radiusY = 2, isForeground = true, seed = 251),
        ForestRockSpec(centerX = 142, baseY = 124, radiusX = 3, radiusY = 2, isForeground = true, seed = 263),
        ForestRockSpec(centerX = 192, baseY = 128, radiusX = 5, radiusY = 3, isForeground = true, seed = 277),
        ForestRockSpec(centerX = 208, baseY = 122, radiusX = 3, radiusY = 2, isForeground = true, seed = 283),
        ForestRockSpec(centerX = 235, baseY = 131, radiusX = 4, radiusY = 2, isForeground = true, seed = 293),
    )

    private fun createForestBushes(): List<ForestBushSpec> = listOf(
        // 10 green background bushes in visible clearing windows
        ForestBushSpec(centerX = 36, baseY = 110, radiusX = 5, radiusY = 3, isForeground = false, seed = 311),
        ForestBushSpec(centerX = 52, baseY = 111, radiusX = 4, radiusY = 3, isForeground = false, seed = 317),
        ForestBushSpec(centerX = 98, baseY = 110, radiusX = 6, radiusY = 4, isForeground = false, seed = 331),
        ForestBushSpec(centerX = 108, baseY = 112, radiusX = 5, radiusY = 3, isForeground = false, seed = 347),
        ForestBushSpec(centerX = 144, baseY = 110, radiusX = 6, radiusY = 4, isForeground = false, seed = 353),
        ForestBushSpec(centerX = 154, baseY = 112, radiusX = 4, radiusY = 3, isForeground = false, seed = 367),
        ForestBushSpec(centerX = 196, baseY = 110, radiusX = 5, radiusY = 3, isForeground = false, seed = 373),
        ForestBushSpec(centerX = 206, baseY = 111, radiusX = 4, radiusY = 3, isForeground = false, seed = 383),
        ForestBushSpec(centerX = 237, baseY = 111, radiusX = 4, radiusY = 3, isForeground = false, seed = 389),
        ForestBushSpec(centerX = 3, baseY = 112, radiusX = 4, radiusY = 3, isForeground = false, seed = 397),

        // 8 green foreground bushes flanking trunks and forest floor edges
        ForestBushSpec(centerX = 38, baseY = 127, radiusX = 8, radiusY = 5, isForeground = true, seed = 409),
        ForestBushSpec(centerX = 90, baseY = 129, radiusX = 7, radiusY = 4, isForeground = true, seed = 419),
        ForestBushSpec(centerX = 104, baseY = 122, radiusX = 6, radiusY = 4, isForeground = true, seed = 431),
        ForestBushSpec(centerX = 138, baseY = 129, radiusX = 8, radiusY = 5, isForeground = true, seed = 439),
        ForestBushSpec(centerX = 149, baseY = 121, radiusX = 6, radiusY = 4, isForeground = true, seed = 449),
        ForestBushSpec(centerX = 198, baseY = 131, radiusX = 8, radiusY = 5, isForeground = true, seed = 457),
        ForestBushSpec(centerX = 212, baseY = 124, radiusX = 6, radiusY = 4, isForeground = true, seed = 463),
        ForestBushSpec(centerX = 5, baseY = 131, radiusX = 7, radiusY = 4, isForeground = true, seed = 479),
    )

    /**
     * Bakes the full-coverage static endless background forest across 5 progressively darker
     * depth tiers receding into abyssal void and a cohesive layered forest floor.
     */
    private fun bakeStaticForestOverlay() {
        val w = PixelBuffer.VIRTUAL_WIDTH
        val h = PixelBuffer.VIRTUAL_HEIGHT
        staticForestOverlayPixels.fill(0)

        drawFarHorizonEndlessTrees(w)
        drawCohesiveForestFloor(w, h)

        val styles = staticTierStyles()
        for (tier in 0 until styles.size) {
            val baseStyle = styles[tier]
            for (spec in staticBackgroundTrees) {
                if (spec.tierIndex == tier) {
                    val variedStyle = baseStyle.withVariation(spec.colorVariation)
                    drawStaticTreeOnOverlay(spec, variedStyle)
                    if (tier >= 3) {
                        drawTreeBaseRootBed(spec.baseX, spec.baseY, spec.trunkRadius + 3, spec.seed)
                    }
                }
            }
        }

        for (tree in trees) {
            drawTreeBaseRootBed(tree.spec.baseX, tree.spec.baseY, tree.spec.trunkBaseRadius + 6, tree.spec.seed)
        }

        // Bake background green bushes and small rocks into the static overlay
        for (bush in bushes) {
            if (!bush.isForeground) {
                drawBushPixels(bush, ::setOverlayPixel)
            }
        }
        for (rock in rocks) {
            if (!rock.isForeground) {
                drawRockPixels(rock, ::setOverlayPixel)
            }
        }
    }

    private fun renderForegroundSceneElements(buffer: PixelBuffer) {
        val items = mutableListOf<Triple<Int, Int, () -> Unit>>()
        for (tree in trees) {
            items += Triple(tree.spec.baseY, 0) { tree.renderTo(buffer, timeOfDay) }
        }
        for (bush in bushes) {
            if (bush.isForeground) {
                items += Triple(bush.baseY, 0) {
                    drawBushPixels(bush) { x, y, argb -> buffer.setPixel(x, y, argb) }
                }
            }
        }
        for (rock in rocks) {
            if (rock.isForeground) {
                items += Triple(rock.baseY, 0) {
                    drawRockPixels(rock) { x, y, argb -> buffer.setPixel(x, y, argb) }
                }
            }
        }
        for (leaf in activeLeaves) {
            val depthY = maxOf(leaf.groundY.roundToInt(), leaf.sourceTreeBaseY)
            val passOrder = if (leaf.state == LeafLifecycleState.LANDED) 1 else 2
            items += Triple(depthY, passOrder) { drawLeaf(buffer, leaf) }
        }
        items.sortWith(compareBy({ it.first }, { it.second }))
        for ((_, _, draw) in items) {
            draw()
        }
    }

    /**
     * Renders a faceted pixel-art rock using either [AutumnPalette.rockFgRamp] or [AutumnPalette.rockBgRamp].
     */
    private fun drawRockPixels(spec: ForestRockSpec, putPixel: (Int, Int, Int) -> Unit) {
        val rx = spec.radiusX.coerceAtLeast(2)
        val ry = spec.radiusY.coerceAtLeast(1)
        val ramp = if (spec.isForeground) AutumnPalette.rockFgRamp else AutumnPalette.rockBgRamp

        for (dy in -ry..1) {
            val py = spec.baseY + dy
            for (dx in -rx..rx) {
                val px = spec.centerX + dx
                val nx = dx.toFloat() / rx
                val ny = dy.toFloat() / (ry + 0.5f)
                val jitter = (((px * 29 + py * 47 + spec.seed) and 0x7) - 3) * 0.04f
                val distSq = nx * nx + ny * ny
                if (distSq > 1.0f + jitter) continue

                val argb = when {
                    dy >= 0 -> ramp[0] // shadowed contact base
                    ny < -0.35f && nx < 0.2f -> ramp.last() // upper-left highlight ridge
                    nx > 0.35f -> ramp[0] // shaded right facet
                    ((px * 13 + py * 19 + spec.seed) and 0xF) == 0 && ramp.size >= 3 -> ramp[1]
                    else -> ramp[(ramp.size - 2).coerceAtLeast(0)]
                }
                putPixel(px, py, argb)
            }
        }
    }

    /**
     * Renders a scalloped multi-lobe green pixel-art bush using either [AutumnPalette.bushFgRamp]
     * or [AutumnPalette.bushBgRamp].
     */
    private fun drawBushPixels(spec: ForestBushSpec, putPixel: (Int, Int, Int) -> Unit) {
        val rx = spec.radiusX.coerceAtLeast(3)
        val ry = spec.radiusY.coerceAtLeast(2)
        val ramp = if (spec.isForeground) AutumnPalette.bushFgRamp else AutumnPalette.bushBgRamp
        val lobes = listOf(
            Triple(-rx / 2, 0, (rx * 0.65f).roundToInt().coerceAtLeast(2) to (ry * 0.78f).roundToInt().coerceAtLeast(2)),
            Triple(rx / 2, 0, (rx * 0.65f).roundToInt().coerceAtLeast(2) to (ry * 0.78f).roundToInt().coerceAtLeast(2)),
            Triple(0, -ry / 2, (rx * 0.75f).roundToInt().coerceAtLeast(3) to ry),
        )

        for ((lobeIdx, lobe) in lobes.withIndex()) {
            val cx = spec.centerX + lobe.first
            val cy = spec.baseY - 1 + lobe.second
            val lrx = lobe.third.first
            val lry = lobe.third.second

            for (py in (cy - lry)..(spec.baseY + 1)) {
                for (px in (cx - lrx)..(cx + lrx)) {
                    val nx = (px - cx).toFloat() / lrx
                    val ny = (py - cy).toFloat() / lry
                    val jitter = (((px * 31 + py * 53 + spec.seed + lobeIdx * 11) and 0xF) - 7) * 0.03f
                    if (nx * nx + ny * ny > 1.0f + jitter) continue

                    val dither = ((px * 17 + py * 37 + spec.seed) and 0x7)
                    val shade = when {
                        py >= spec.baseY || (ny > 0.35f && nx > 0.1f) -> 0
                        ny < -0.35f && nx < 0.15f && dither >= 2 -> ramp.lastIndex
                        ny < 0.05f && dither >= 3 -> (ramp.lastIndex - 1).coerceAtLeast(1)
                        dither == 0 -> 0
                        else -> 1.coerceAtMost(ramp.lastIndex)
                    }
                    putPixel(px, py, ramp[shade])
                }
            }
        }
    }

    private fun drawFarHorizonEndlessTrees(w: Int) {
        // Dense deepest foliage treeline receding into dark abyssal void beneath distant crowns
        for (x in 0 until w) {
            val topY = (41f + sin(x * 0.085f) * 3.0f + sin(x * 0.23f + 1.1f) * 2.0f).roundToInt()
            for (y in topY until GROUND_TOP_Y) {
                val h = ((x * 73 + y * 139) and 0xF)
                val depthBelowCrown = y - topY
                val color = when {
                    depthBelowCrown >= 20 -> if (h < 13) AutumnPalette.BG_ABYSS_VOID else AutumnPalette.BG_ABYSS_BARK_DARK
                    depthBelowCrown >= 12 -> if (h < 6) AutumnPalette.BG_ABYSS_VOID else AutumnPalette.BG_ABYSS_ORANGE_DARK
                    h < 3 -> AutumnPalette.BG_ABYSS_RED_DARK
                    y < topY + 6 && h > 6 -> AutumnPalette.BG_ABYSS_ORANGE_LIGHT
                    h > 10 -> AutumnPalette.BG_ABYSS_ORANGE_MAIN
                    else -> AutumnPalette.BG_ABYSS_ORANGE_DARK
                }
                staticForestOverlayPixels[y * w + x] = AutumnPalette.shadeTreePixel(
                    argb = color,
                    x = x,
                    y = y,
                    treeCenterX = x,
                    treeSpanHalfWidth = 10,
                    treeTopY = topY,
                    treeBaseY = GROUND_TOP_Y,
                    timeOfDay = timeOfDay,
                )
            }
        }

        // Closely spaced abyssal horizon trunks merging into infinite forest darkness
        var tx = 2
        while (tx < w - 2) {
            val topY = 50 + ((tx * 7) % 12)
            for (y in topY..GROUND_TOP_Y) {
                val shadedMain = AutumnPalette.shadeTreePixel(
                    argb = AutumnPalette.BG_ABYSS_BARK_MAIN,
                    x = tx,
                    y = y,
                    treeCenterX = tx,
                    treeSpanHalfWidth = 2,
                    treeTopY = topY,
                    treeBaseY = GROUND_TOP_Y,
                    timeOfDay = timeOfDay,
                )
                val shadedDark = AutumnPalette.shadeTreePixel(
                    argb = AutumnPalette.BG_ABYSS_BARK_DARK,
                    x = tx + 1,
                    y = y,
                    treeCenterX = tx,
                    treeSpanHalfWidth = 2,
                    treeTopY = topY,
                    treeBaseY = GROUND_TOP_Y,
                    timeOfDay = timeOfDay,
                )
                setOverlayPixel(tx, y, shadedMain)
                setOverlayPixel(tx + 1, y, shadedDark)
            }
            tx += 5 + ((tx * 3) % 3)
        }
    }

    private fun floorTopYAt(x: Int): Int =
        103 + (sin(x * 0.055f) * 2.0f + cos(x * 0.13f) * 1.2f).roundToInt()

    /**
     * Renders a cohesive layered forest floor featuring an abyssal shadowed horizon transition,
     * perspective soil strata, moss drifts, and multi-pixel fallen leaf patches.
     */
    private fun drawCohesiveForestFloor(w: Int, h: Int) {
        for (x in 0 until w) {
            val topY = floorTopYAt(x)
            val span = (h - topY).coerceAtLeast(1)
            for (y in topY until h) {
                val depth = (y - topY).toFloat() / span
                val contour = sin(x * 0.085f + y * 0.55f) + cos(x * 0.035f - y * 0.35f) * 0.7f
                val patchX = x / 3
                val patchHash = ((patchX * 374761393 + y * 668265263) xor 0x5A17) and 0xFF
                val fineHash = ((x * 19349663 + y * 83492791) xor 0x2F6B) and 0xFF

                val color = when {
                    y <= topY + 3 -> if (fineHash < 140) AutumnPalette.BG_ABYSS_VOID else AutumnPalette.GROUND_DEEP_SHADOW
                    depth < 0.22f -> when {
                        patchHash < 38 -> AutumnPalette.GROUND_MOSS_DARK
                        contour > 0.35f -> AutumnPalette.GROUND_DEEP_SHADOW
                        else -> AutumnPalette.GROUND_FAR_HAZE
                    }
                    patchHash in 20..44 -> if (contour > 0f) AutumnPalette.GROUND_MOSS_OLIVE else AutumnPalette.GROUND_MOSS_DARK
                    patchHash in 60..76 && fineHash < 175 -> AutumnPalette.GROUND_LITTER_ORANGE_DARK
                    patchHash in 77..86 && fineHash < 160 -> AutumnPalette.GROUND_LITTER_ORANGE
                    patchHash in 87..94 && fineHash < 150 -> AutumnPalette.GROUND_LITTER_RED
                    contour > 0.55f -> AutumnPalette.GROUND_LOAM_WARM
                    contour < -0.45f -> AutumnPalette.GROUND_LOAM_DARK
                    else -> AutumnPalette.GROUND_LOAM_MID
                }
                staticForestOverlayPixels[y * w + x] = color
            }
        }
    }

    /**
     * Grounds tree trunks onto the forest floor with a soft elliptical root shadow and
     * warm fallen leaf skirt around the base.
     */
    private fun drawTreeBaseRootBed(
        baseX: Int,
        baseY: Int,
        radiusX: Int,
        seed: Int,
    ) {
        val ry = 3
        for (dy in -1..ry) {
            val py = baseY + dy
            if (py < GROUND_TOP_Y - 5 || py >= PixelBuffer.VIRTUAL_HEIGHT) continue
            for (dx in -radiusX..radiusX) {
                val px = baseX + dx
                if (px !in 0 until PixelBuffer.VIRTUAL_WIDTH) continue
                val nx = dx.toFloat() / radiusX.coerceAtLeast(1)
                val ny = dy.toFloat() / ry
                val d = nx * nx + ny * ny
                if (d > 1.0f) continue

                val h = ((px * 43 + py * 97 + seed) and 0x1F)
                val color = when {
                    d < 0.45f && dy <= 1 -> AutumnPalette.GROUND_DEEP_SHADOW
                    h < 5 -> AutumnPalette.GROUND_LITTER_ORANGE_DARK
                    h == 6 -> AutumnPalette.GROUND_LITTER_RED
                    else -> AutumnPalette.GROUND_LOAM_DARK
                }
                setOverlayPixel(px, py, color)
            }
        }
    }

    private fun drawStaticTreeOnOverlay(
        spec: StaticTreeSpec,
        style: StaticTreeStyle,
    ) {
        val s = spec.canopyScale
        val treeTopY = (spec.baseY - spec.trunkHeight - (19 * s).roundToInt()).coerceAtLeast(0)
        val treeSpanHalfWidth = (20 * s).roundToInt().coerceAtLeast(spec.trunkRadius + 2)

        // Textured tapered trunk
        for (t in 0..spec.trunkHeight) {
            val y = spec.baseY - t
            val ratio = t.toFloat() / spec.trunkHeight
            val flare = if (t < 6) (6 - t) / 3 else 0
            val r = (spec.trunkRadius * (1f - 0.42f * ratio) + flare).roundToInt().coerceAtLeast(1)
            val cx = spec.baseX + (sin(t * 0.14f + spec.seed) * 0.9f).roundToInt()

            for (dx in -r..r) {
                val px = cx + dx
                val ridge = ((px * 5 + (y / 3) * 3 + spec.seed) and 3)
                val bark = when {
                    dx == -r || ridge == 3 -> style.barkLight
                    dx == r || ridge == 0 -> style.barkDark
                    else -> style.barkMain
                }
                setOverlayPixel(
                    px,
                    y,
                    AutumnPalette.shadeTreePixel(
                        argb = bark,
                        x = px,
                        y = y,
                        treeCenterX = spec.baseX,
                        treeSpanHalfWidth = treeSpanHalfWidth,
                        treeTopY = treeTopY,
                        treeBaseY = spec.baseY,
                        timeOfDay = timeOfDay,
                    ),
                )
            }
        }

        // Forked static branches
        val crownY = spec.baseY - spec.trunkHeight
        val forkY = spec.baseY - (spec.trunkHeight * 0.72f).roundToInt()
        val limbOffsets = listOf(
            (-10 * s).roundToInt() to (-3 * s).roundToInt(),
            (10 * s).roundToInt() to (-2 * s).roundToInt(),
            (-5 * s).roundToInt() to (-9 * s).roundToInt(),
            (6 * s).roundToInt() to (-10 * s).roundToInt(),
        )
        for ((dx, dy) in limbOffsets) {
            val steps = maxOf(abs(dx), abs(dy), 1)
            for (i in 0..steps) {
                val p = i.toFloat() / steps
                val bx = spec.baseX + (dx * p).roundToInt()
                val by = forkY + ((crownY + dy - forkY) * p).roundToInt()
                setOverlayPixel(
                    bx,
                    by,
                    AutumnPalette.shadeTreePixel(
                        argb = style.barkMain,
                        x = bx,
                        y = by,
                        treeCenterX = spec.baseX,
                        treeSpanHalfWidth = treeSpanHalfWidth,
                        treeTopY = treeTopY,
                        treeBaseY = spec.baseY,
                        timeOfDay = timeOfDay,
                    ),
                )
                if (p < 0.6f) {
                    setOverlayPixel(
                        bx - 1,
                        by,
                        AutumnPalette.shadeTreePixel(
                            argb = style.barkLight,
                            x = bx - 1,
                            y = by,
                            treeCenterX = spec.baseX,
                            treeSpanHalfWidth = treeSpanHalfWidth,
                            treeTopY = treeTopY,
                            treeBaseY = spec.baseY,
                            timeOfDay = timeOfDay,
                        ),
                    )
                }
            }
        }

        // Organic static foliage lobes scaled by depth tier
        val lobes = listOf(
            Triple((-9 * s).roundToInt(), (2 * s).roundToInt(), (11 * s).roundToInt().coerceAtLeast(5) to (8 * s).roundToInt().coerceAtLeast(4)),
            Triple((9 * s).roundToInt(), (1 * s).roundToInt(), (11 * s).roundToInt().coerceAtLeast(5) to (8 * s).roundToInt().coerceAtLeast(4)),
            Triple(0, (-6 * s).roundToInt(), (13 * s).roundToInt().coerceAtLeast(6) to (9 * s).roundToInt().coerceAtLeast(5)),
            Triple((-2 * s).roundToInt(), (-12 * s).roundToInt(), (9 * s).roundToInt().coerceAtLeast(5) to (7 * s).roundToInt().coerceAtLeast(4)),
        )
        for ((lobeIdx, lobe) in lobes.withIndex()) {
            val cx = spec.baseX + lobe.first
            val cy = crownY + lobe.second
            val rx = lobe.third.first
            val ry = lobe.third.second

            for (py in (cy - ry)..(cy + ry)) {
                for (px in (cx - rx)..(cx + rx)) {
                    val nx = (px - cx).toFloat() / rx
                    val ny = (py - cy).toFloat() / ry
                    val jitter = (((px * 31 + py * 57 + spec.seed + lobeIdx * 13) and 0xF) - 7) * 0.03f
                    if (nx * nx + ny * ny > 1.0f + jitter) continue

                    val h = ((px * 19 + py * 43 + spec.seed * 7) and 0x1F)
                    val isRed = h < 8
                    val color = if (isRed) {
                        if (ny < -0.2f && h < 4) style.redLight else style.redDark
                    } else {
                        when {
                            ny < -0.25f || nx < -0.3f -> style.orangeLight
                            ny > 0.35f -> style.orangeDark
                            else -> style.orangeMain
                        }
                    }
                    setOverlayPixel(
                        px,
                        py,
                        AutumnPalette.shadeTreePixel(
                            argb = color,
                            x = px,
                            y = py,
                            treeCenterX = spec.baseX,
                            treeSpanHalfWidth = treeSpanHalfWidth,
                            treeTopY = treeTopY,
                            treeBaseY = spec.baseY,
                            timeOfDay = timeOfDay,
                        ),
                    )
                }
            }
        }
    }

    private fun setOverlayPixel(x: Int, y: Int, argb: Int) {
        if (x !in 0 until PixelBuffer.VIRTUAL_WIDTH || y !in 0 until PixelBuffer.VIRTUAL_HEIGHT) return
        staticForestOverlayPixels[y * PixelBuffer.VIRTUAL_WIDTH + x] = argb
    }

    private fun createForestTrees(variations: List<TreeColorVariation>): List<ForestTree> {
        val specs = listOf(
            // Center-clearing tree pulled closer and ~50% thicker/wider
            TreeSpec(
                id = 0,
                baseX = 122,
                baseY = 121,
                trunkHeight = 56,
                trunkBaseRadius = 11,
                leanOffset = -2.2f,
                seed = 17,
                canopyLobes = listOf(
                    CanopyLobeSpec(dx = -28, dy = 6, rx = 24, ry = 15, orangeBias = 0.66f),
                    CanopyLobeSpec(dx = 0, dy = 6, rx = 25, ry = 16, orangeBias = 0.72f),
                    CanopyLobeSpec(dx = 28, dy = 5, rx = 24, ry = 15, orangeBias = 0.70f),
                    CanopyLobeSpec(dx = -12, dy = -7, rx = 26, ry = 16, orangeBias = 0.68f),
                    CanopyLobeSpec(dx = 14, dy = -8, rx = 25, ry = 16, orangeBias = 0.74f),
                    CanopyLobeSpec(dx = 0, dy = -20, rx = 22, ry = 13, orangeBias = 0.76f),
                ),
                colorVariation = variations[0],
            ),
            // Far-left massive foreground frame (keeps upper-left pink circular sky clear)
            TreeSpec(
                id = 1,
                baseX = 14,
                baseY = 128,
                trunkHeight = 52,
                trunkBaseRadius = 12,
                leanOffset = 2.8f,
                seed = 43,
                canopyLobes = listOf(
                    CanopyLobeSpec(dx = -20, dy = 7, rx = 24, ry = 16, orangeBias = 0.76f),
                    CanopyLobeSpec(dx = 6, dy = 6, rx = 25, ry = 16, orangeBias = 0.76f),
                    CanopyLobeSpec(dx = 32, dy = 6, rx = 28, ry = 17, orangeBias = 0.74f),
                    CanopyLobeSpec(dx = 8, dy = -6, rx = 30, ry = 17, orangeBias = 0.80f),
                    CanopyLobeSpec(dx = 24, dy = -13, rx = 23, ry = 14, orangeBias = 0.78f),
                    CanopyLobeSpec(dx = 6, dy = -18, rx = 21, ry = 12, orangeBias = 0.80f),
                ),
                colorVariation = variations[1],
            ),
            // Far-right massive foreground frame
            TreeSpec(
                id = 2,
                baseX = 224,
                baseY = 129,
                trunkHeight = 62,
                trunkBaseRadius = 14,
                leanOffset = -2.8f,
                seed = 89,
                canopyLobes = listOf(
                    CanopyLobeSpec(dx = -36, dy = 6, rx = 27, ry = 17, orangeBias = 0.72f),
                    CanopyLobeSpec(dx = -8, dy = 6, rx = 26, ry = 16, orangeBias = 0.76f),
                    CanopyLobeSpec(dx = 22, dy = 5, rx = 25, ry = 16, orangeBias = 0.78f),
                    CanopyLobeSpec(dx = -14, dy = -8, rx = 30, ry = 18, orangeBias = 0.76f),
                    CanopyLobeSpec(dx = 12, dy = -12, rx = 26, ry = 16, orangeBias = 0.80f),
                    CanopyLobeSpec(dx = -4, dy = -22, rx = 22, ry = 13, orangeBias = 0.82f),
                ),
                colorVariation = variations[2],
            ),
            // Left-center colossal foreground hero tree
            TreeSpec(
                id = 3,
                baseX = 70,
                baseY = 132,
                trunkHeight = 72,
                trunkBaseRadius = 15,
                leanOffset = -1.8f,
                seed = 131,
                canopyLobes = listOf(
                    CanopyLobeSpec(dx = -40, dy = 8, rx = 27, ry = 17, orangeBias = 0.74f),
                    CanopyLobeSpec(dx = 0, dy = 7, rx = 28, ry = 18, orangeBias = 0.76f),
                    CanopyLobeSpec(dx = 40, dy = 7, rx = 27, ry = 17, orangeBias = 0.78f),
                    CanopyLobeSpec(dx = -20, dy = -6, rx = 31, ry = 19, orangeBias = 0.82f),
                    CanopyLobeSpec(dx = 20, dy = -7, rx = 30, ry = 19, orangeBias = 0.72f),
                    CanopyLobeSpec(dx = 0, dy = -16, rx = 28, ry = 16, orangeBias = 0.82f),
                    CanopyLobeSpec(dx = -14, dy = -24, rx = 21, ry = 12, orangeBias = 0.78f),
                    CanopyLobeSpec(dx = 14, dy = -23, rx = 20, ry = 12, orangeBias = 0.80f),
                ),
                colorVariation = variations[3],
            ),
            // Right-center colossal foreground hero tree
            TreeSpec(
                id = 4,
                baseX = 170,
                baseY = 134,
                trunkHeight = 76,
                trunkBaseRadius = 17,
                leanOffset = 2.0f,
                seed = 211,
                canopyLobes = listOf(
                    CanopyLobeSpec(dx = -44, dy = 8, rx = 28, ry = 18, orangeBias = 0.76f),
                    CanopyLobeSpec(dx = 0, dy = 7, rx = 30, ry = 18, orangeBias = 0.76f),
                    CanopyLobeSpec(dx = 44, dy = 7, rx = 28, ry = 18, orangeBias = 0.72f),
                    CanopyLobeSpec(dx = -22, dy = -6, rx = 33, ry = 20, orangeBias = 0.80f),
                    CanopyLobeSpec(dx = 22, dy = -8, rx = 32, ry = 20, orangeBias = 0.70f),
                    CanopyLobeSpec(dx = 2, dy = -17, rx = 30, ry = 17, orangeBias = 0.82f),
                    CanopyLobeSpec(dx = -14, dy = -25, rx = 22, ry = 13, orangeBias = 0.78f),
                    CanopyLobeSpec(dx = 16, dy = -25, rx = 21, ry = 13, orangeBias = 0.82f),
                ),
                colorVariation = variations[4],
            ),
        )
        return specs.sortedBy { it.baseY }.map { ForestTree(it) }
    }

    companion object {
        const val GROUND_TOP_Y: Int = 110
        const val LANDED_LEAF_LIFETIME_SECONDS: Float = 20.0f
        const val AMBIENT_SPAWN_RATE_PER_SECOND: Float = 2.2f
        const val MAX_FALLING_LEAVES: Int = 34
        const val MAX_TOTAL_LEAVES: Int = 110
        const val STATIC_TREE_COUNT: Int = 128
        private const val MAX_STEP_SECONDS: Float = 0.05f

        /** Returns the 5 static background tree palettes ordered from abyssal/farthest (0) to nearest (4). */
        fun staticTierStyles(): List<StaticTreeStyle> = listOf(
            StaticTreeStyle(
                barkDark = AutumnPalette.BG_ABYSS_BARK_DARK,
                barkMain = AutumnPalette.BG_ABYSS_BARK_MAIN,
                barkLight = AutumnPalette.BG_ABYSS_BARK_LIGHT,
                orangeDark = AutumnPalette.BG_ABYSS_ORANGE_DARK,
                orangeMain = AutumnPalette.BG_ABYSS_ORANGE_MAIN,
                orangeLight = AutumnPalette.BG_ABYSS_ORANGE_LIGHT,
                redDark = AutumnPalette.BG_ABYSS_RED_DARK,
                redLight = AutumnPalette.BG_ABYSS_RED_LIGHT,
            ),
            StaticTreeStyle(
                barkDark = AutumnPalette.BG_DEEP_BARK_DARK,
                barkMain = AutumnPalette.BG_DEEP_BARK_MAIN,
                barkLight = AutumnPalette.BG_DEEP_BARK_LIGHT,
                orangeDark = AutumnPalette.BG_DEEP_ORANGE_DARK,
                orangeMain = AutumnPalette.BG_DEEP_ORANGE_MAIN,
                orangeLight = AutumnPalette.BG_DEEP_ORANGE_LIGHT,
                redDark = AutumnPalette.BG_DEEP_RED_DARK,
                redLight = AutumnPalette.BG_DEEP_RED_LIGHT,
            ),
            StaticTreeStyle(
                barkDark = AutumnPalette.BG_FAR_BARK_DARK,
                barkMain = AutumnPalette.BG_FAR_BARK_MAIN,
                barkLight = AutumnPalette.BG_FAR_BARK_LIGHT,
                orangeDark = AutumnPalette.BG_FAR_ORANGE_DARK,
                orangeMain = AutumnPalette.BG_FAR_ORANGE_MAIN,
                orangeLight = AutumnPalette.BG_FAR_ORANGE_LIGHT,
                redDark = AutumnPalette.BG_FAR_RED_DARK,
                redLight = AutumnPalette.BG_FAR_RED_LIGHT,
            ),
            StaticTreeStyle(
                barkDark = AutumnPalette.BG_MID_BARK_DARK,
                barkMain = AutumnPalette.BG_MID_BARK_MAIN,
                barkLight = AutumnPalette.BG_MID_BARK_LIGHT,
                orangeDark = AutumnPalette.BG_MID_ORANGE_DARK,
                orangeMain = AutumnPalette.BG_MID_ORANGE_MAIN,
                orangeLight = AutumnPalette.BG_MID_ORANGE_LIGHT,
                redDark = AutumnPalette.BG_MID_RED_DARK,
                redLight = AutumnPalette.BG_MID_RED_LIGHT,
            ),
            StaticTreeStyle(
                barkDark = AutumnPalette.BG_NEAR_BARK_DARK,
                barkMain = AutumnPalette.BG_NEAR_BARK_MAIN,
                barkLight = AutumnPalette.BG_NEAR_BARK_LIGHT,
                orangeDark = AutumnPalette.BG_NEAR_ORANGE_DARK,
                orangeMain = AutumnPalette.BG_NEAR_ORANGE_MAIN,
                orangeLight = AutumnPalette.BG_NEAR_ORANGE_LIGHT,
                redDark = AutumnPalette.BG_NEAR_RED_DARK,
                redLight = AutumnPalette.BG_NEAR_RED_LIGHT,
            ),
        )
    }
}
