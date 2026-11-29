package autumn

import autumn.flyweight.LeafColorTone
import autumn.flyweight.LeafFlyweightFactory
import autumn.flyweight.LeafSizeTier
import autumn.flyweight.LeafVariant
import autumn.gfx.AutumnPalette
import autumn.gfx.PixelBuffer
import autumn.simulation.ForestSimulation
import autumn.simulation.LeafLifecycleState
import autumn.time.TimeOfDay
import autumn.ui.BARK_BORDER_THICKNESS_CELLS
import autumn.ui.MENU_BUTTON_LABEL
import autumn.ui.MenuUiController
import autumn.ui.SHOW_TOP_RIGHT_STATS_WINDOW
import autumn.ui.TASKS_HEADER_BODY_MARGIN_CELLS
import autumn.ui.TASKS_HEADER_DRAWS_OWN_BACKGROUND
import autumn.ui.TASKS_HEADER_FONT_SIZE_SP
import autumn.ui.TASKS_HEADER_LABEL
import autumn.ui.buildTasksOutlineLeaves
import autumn.ui.computeMenuLayoutMetrics
import autumn.ui.computeMenuPopupTransform
import autumn.ui.isPixelifySansFontBundled
import autumn.ui.oakBarkBorderColorAt
import autumn.ui.rasterizeTasksLeafBorderGrid
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AutumnForestTest {
    @Test
    fun flyweightPoolReusesIdenticalSpriteReferencesAndBoundsInstanceCount() {
        val factory = LeafFlyweightFactory()

        val first = factory.getSprite(LeafVariant.BROAD_MAPLE, LeafColorTone.AMBER_GOLD, 2)
        val second = factory.getSprite(LeafVariant.BROAD_MAPLE, LeafColorTone.AMBER_GOLD, 2)
        val wrappedPositive = factory.getSprite(LeafVariant.BROAD_MAPLE, LeafColorTone.AMBER_GOLD, 10)
        val wrappedNegative = factory.getSprite(LeafVariant.BROAD_MAPLE, LeafColorTone.AMBER_GOLD, -6)

        assertSame(first, second, "Flyweight factory must return the exact shared sprite instance")
        assertSame(first, wrappedPositive, "Rotation step 10 must wrap modulo 8 to step 2")
        assertSame(first, wrappedNegative, "Rotation step -6 must wrap modulo 8 to step 2")

        for (i in 0 until 1000) {
            val variant = LeafVariant.entries[i % LeafVariant.entries.size]
            val tone = LeafColorTone.entries[(i * 3) % LeafColorTone.entries.size]
            val step = i % 16
            factory.getSprite(variant, tone, step)
        }

        val maxPossible = LeafVariant.entries.size *
            LeafColorTone.entries.size *
            LeafFlyweightFactory.ROTATION_STEPS

        assertTrue(
            factory.cachedSpriteCount <= maxPossible,
            "Cached flyweight count (${factory.cachedSpriteCount}) exceeded theoretical ceiling ($maxPossible)",
        )
        assertTrue(
            factory.cacheHits > 750,
            "Expected high Flyweight cache hit count, observed ${factory.cacheHits}",
        )
    }

    @Test
    fun landedLeafRemainsOnGroundForTwentySecondsThenDisappears() {
        assertEquals(20.0f, ForestSimulation.LANDED_LEAF_LIFETIME_SECONDS)

        val simulation = ForestSimulation(seed = 42)
        val leaf = simulation.spawnLeaf(
            x = 120f,
            y = 119f,
            groundY = 120f,
            vy = 10f,
            swayAmplitude = 0f,
        )

        // Advance until the leaf touches the forest floor (at 0.10s, y reaches 120f)
        repeat(2) { simulation.update(0.05f) }
        assertEquals(LeafLifecycleState.LANDED, leaf.state)
        assertTrue(simulation.leaves.any { it.id == leaf.id })

        // Remain present through 19.90 seconds on the ground
        repeat(398) { simulation.update(0.05f) }
        assertEquals(LeafLifecycleState.LANDED, leaf.state)
        assertTrue(
            simulation.leaves.any { it.id == leaf.id },
            "Leaf must remain visible on the ground before 20.0 seconds have elapsed",
        )

        // Advance past the 20.0 second lifetime (total 20.05s on ground)
        repeat(3) { simulation.update(0.05f) }
        assertTrue(
            simulation.leaves.none { it.id == leaf.id },
            "Leaf must disappear once 20.0 seconds have elapsed after landing",
        )
    }

    @Test
    fun fallingLeafDescendsSlowlyAndShiftsRotationDuringFall() {
        val simulation = ForestSimulation(seed = 7)
        val leaf = simulation.spawnLeaf(
            x = 90f,
            y = 30f,
            groundY = 124f,
            vy = 8.5f,
            swayAmplitude = 6.5f,
            swaySpeed = 2.4f,
            rotationStep = 0,
            rotationInterval = 0.25f,
        )

        val observedRotations = mutableSetOf(leaf.rotationStep)
        val startY = leaf.y

        repeat(40) {
            simulation.update(0.05f)
            observedRotations.add(leaf.rotationStep)
        }

        assertEquals(LeafLifecycleState.FALLING, leaf.state)
        val deltaY = leaf.y - startY
        assertTrue(
            deltaY in 14f..20f,
            "Leaf descent over 2.0s should be slow and gentle, observed deltaY=$deltaY",
        )
        assertTrue(
            observedRotations.size >= 3,
            "Leaf should shift across multiple rotation steps during fall, observed=$observedRotations",
        )
    }

    @Test
    fun treesHaveLightBrownBarkTextureAndRustlePixelByPixel() {
        val simulation = ForestSimulation(seed = 99)
        val heroTree = simulation.trees.last()

        val distinctBarkShades = heroTree.trunkPixels.map { it.argb }.toSet()
        assertTrue(
            distinctBarkShades.size >= 4,
            "Tree trunk must exhibit multi-tone light brown bark texture; found ${distinctBarkShades.size} shades",
        )
        assertTrue(
            distinctBarkShades.all { it in heroTree.barkRamp },
            "All trunk pixels must belong to the tree's light-brown bark ramp",
        )

        val initialSnapshot = heroTree.canopyCells.map { cell ->
            Triple(cell.currentColor(), cell.edgeDx, cell.edgeDy)
        }

        simulation.triggerGustAt(
            logicalX = heroTree.canopyCenterX.toFloat(),
            logicalY = heroTree.canopyCenterY.toFloat(),
        )
        repeat(18) { simulation.update(0.05f) }

        var colorChanges = 0
        var edgeShifts = 0
        heroTree.canopyCells.forEachIndexed { idx, cell ->
            val (prevColor, prevDx, prevDy) = initialSnapshot[idx]
            if (cell.currentColor() != prevColor) colorChanges++
            if (cell.edgeDx != prevDx || cell.edgeDy != prevDy) edgeShifts++
        }

        assertTrue(
            colorChanges > 0,
            "Expected pixel-by-pixel canopy shade shimmering during rustle",
        )
        assertTrue(
            edgeShifts > 0,
            "Expected perimeter canopy pixels to shift by 1 pixel during rustle",
        )
    }

    @Test
    fun paletteIsOrangeDominatedAndBufferIsLowResolution() {
        val buffer = PixelBuffer()
        assertEquals(240, buffer.width)
        assertEquals(135, buffer.height)

        val simulation = ForestSimulation(seed = 12)
        var orangeCanopyPixels = 0
        var redCanopyPixels = 0
        for (tree in simulation.trees) {
            for (cell in tree.canopyCells) {
                if (cell.isOrangeFamily) orangeCanopyPixels++ else redCanopyPixels++
            }
        }

        assertTrue(
            orangeCanopyPixels > redCanopyPixels * 1.5,
            "Orange foliage ($orangeCanopyPixels) should dominate red foliage ($redCanopyPixels)",
        )

        var sampledOrangeLeaves = 0
        val totalSamples = 1000
        for (i in 0 until totalSamples) {
            val u1 = (i % 100) / 100f
            val u2 = ((i * 7) % 100) / 100f
            if (LeafColorTone.selectWeighted(u1, u2).isOrangeDominant) {
                sampledOrangeLeaves++
            }
        }
        assertTrue(
            sampledOrangeLeaves > 650,
            "Expected >65% orange leaves, observed $sampledOrangeLeaves/$totalSamples",
        )

        simulation.renderTo(buffer)
        val uniqueRenderedColors = buffer.pixels.toSet()
        assertTrue(uniqueRenderedColors.size >= 12)
    }

    private fun sim(minute: Int, seed: Int = 5): ForestSimulation =
        ForestSimulation(seed = seed, minuteOfDayProvider = { minute })

    @Test
    fun timeOfDayPhaseBoundaries() {
        assertEquals(TimeOfDay.NIGHT, TimeOfDay.fromMinuteOfDay(4 * 60 + 59))
        assertEquals(TimeOfDay.MORNING, TimeOfDay.fromMinuteOfDay(5 * 60))
        assertEquals(TimeOfDay.MORNING, TimeOfDay.fromMinuteOfDay(9 * 60 + 59))
        assertEquals(TimeOfDay.DAY, TimeOfDay.fromMinuteOfDay(10 * 60))
        assertEquals(TimeOfDay.DAY, TimeOfDay.fromMinuteOfDay(16 * 60 + 59))
        assertEquals(TimeOfDay.EVENING, TimeOfDay.fromMinuteOfDay(17 * 60))
        assertEquals(TimeOfDay.EVENING, TimeOfDay.fromMinuteOfDay(19 * 60 + 59))
        assertEquals(TimeOfDay.NIGHT, TimeOfDay.fromMinuteOfDay(20 * 60))
        assertEquals(TimeOfDay.NIGHT, TimeOfDay.fromMinuteOfDay(23 * 60 + 18))
    }

    @Test
    fun nightSkyIsSolidDarkestPurpleAndStarsAppear() {
        val simulation = sim(23 * 60 + 18)
        assertEquals(TimeOfDay.NIGHT, simulation.timeOfDay)

        for (y in 0 until ForestSimulation.GROUND_TOP_Y) {
            for (x in 0 until PixelBuffer.VIRTUAL_WIDTH) {
                assertEquals(
                    AutumnPalette.SKY_NIGHT_PURPLE,
                    simulation.skyPixelAt(x, y),
                    "Night sky at ($x, $y) must be solid darkest purple",
                )
            }
        }
        assertTrue(simulation.sunDiscPixels().isEmpty(), "Night phase must not render a sun")

        val buffer = PixelBuffer()
        simulation.update(0.05f)
        simulation.renderTo(buffer)
        val starColors = AutumnPalette.starRamp.toSet()
        assertTrue(
            buffer.pixels.any { it in starColors },
            "Night frame must render visible fluttering yellow stars",
        )
    }

    @Test
    fun starsDoNotAppearOutsideNight() {
        val starColors = AutumnPalette.starRamp.toSet()
        for (minute in listOf(7 * 60, 13 * 60, 18 * 60)) {
            val simulation = sim(minute)
            val buffer = PixelBuffer()
            simulation.renderTo(buffer)
            assertTrue(
                buffer.pixels.none { it in starColors },
                "Stars must not appear at minute=$minute (${simulation.timeOfDay})",
            )
        }
    }

    @Test
    fun morningSunIsHalfCoveredByTreetopWithLightBlueGradient() {
        val simulation = sim(7 * 60)
        assertEquals(TimeOfDay.MORNING, simulation.timeOfDay)

        val disc = simulation.sunDiscPixels()
        assertTrue(disc.isNotEmpty(), "Morning phase must render a sun")
        val meanX = disc.map { it.first }.average()
        assertTrue(meanX < 60.0, "Morning sun must sit on the left side (meanX=$meanX)")

        val buffer = PixelBuffer()
        simulation.renderTo(buffer)
        val visibleCount = disc.count { (x, y, argb) -> buffer.getPixel(x, y) == argb }
        val visibleFraction = visibleCount.toDouble() / disc.size
        assertTrue(
            visibleFraction in 0.3..0.7,
            "Morning sun should be roughly half-covered by treetops, visibleFraction=$visibleFraction",
        )

        val morningRampSet = AutumnPalette.morningSkyRamp.toSet()
        val observedUpperSky = mutableSetOf<Int>()
        for (y in 0 until 50) {
            for (x in 0 until PixelBuffer.VIRTUAL_WIDTH) {
                val c = simulation.skyPixelAt(x, y)
                assertTrue(c in morningRampSet, "Morning sky color at ($x, $y) must belong to morningSkyRamp")
                observedUpperSky.add(c)
            }
        }
        assertTrue(
            observedUpperSky.size >= 3,
            "Morning upper sky must contain gradient bands, found ${observedUpperSky.size} shades",
        )
    }

    @Test
    fun daySunIsUncoveredOnLeftWithSolidDarkerBlue() {
        val simulation = sim(13 * 60)
        assertEquals(TimeOfDay.DAY, simulation.timeOfDay)

        for (y in 0 until ForestSimulation.GROUND_TOP_Y) {
            for (x in 0 until PixelBuffer.VIRTUAL_WIDTH) {
                assertEquals(
                    AutumnPalette.SKY_DAY_BLUE,
                    simulation.skyPixelAt(x, y),
                    "Day sky at ($x, $y) must be solid SKY_DAY_BLUE",
                )
            }
        }

        val dayLuminance = perceivedLuminance(AutumnPalette.SKY_DAY_BLUE)
        val minMorningLuminance = AutumnPalette.morningSkyRamp.minOf { perceivedLuminance(it) }
        assertTrue(
            dayLuminance < minMorningLuminance,
            "Day sky luminance ($dayLuminance) must be darker than morning minimum ($minMorningLuminance)",
        )

        val disc = simulation.sunDiscPixels()
        assertTrue(disc.isNotEmpty(), "Day phase must render a sun")
        val meanX = disc.map { it.first }.average()
        assertTrue(meanX < 120.0, "Day sun must sit on the left side (meanX=$meanX)")

        val buffer = PixelBuffer()
        simulation.renderTo(buffer)
        val visibleCount = disc.count { (x, y, argb) -> buffer.getPixel(x, y) == argb }
        assertEquals(
            disc.size,
            visibleCount,
            "Day sun must be completely uncovered (100% visible, observed $visibleCount/${disc.size})",
        )
    }

    @Test
    fun eveningSunOnRightWithEveningGradient() {
        val simulation = sim(18 * 60)
        assertEquals(TimeOfDay.EVENING, simulation.timeOfDay)

        val disc = simulation.sunDiscPixels()
        assertTrue(disc.isNotEmpty(), "Evening phase must render a sun")
        val meanX = disc.map { it.first }.average()
        assertTrue(meanX > 160.0, "Evening sun must sit on the right side (meanX=$meanX)")

        val buffer = PixelBuffer()
        simulation.renderTo(buffer)
        val visibleCount = disc.count { (x, y, argb) -> buffer.getPixel(x, y) == argb }
        val visibleFraction = visibleCount.toDouble() / disc.size
        assertTrue(
            visibleFraction >= 0.6,
            "Evening sun visible fraction expected >=0.6, observed $visibleFraction",
        )

        val eveningRampSet = AutumnPalette.eveningSkyRamp.toSet()
        val observedUpperSky = mutableSetOf<Int>()
        for (y in 0 until 50) {
            for (x in 0 until PixelBuffer.VIRTUAL_WIDTH) {
                val c = simulation.skyPixelAt(x, y)
                assertTrue(c in eveningRampSet, "Evening sky color at ($x, $y) must belong to eveningSkyRamp")
                observedUpperSky.add(c)
            }
        }
        assertTrue(
            observedUpperSky.size >= 3,
            "Evening upper sky must contain gradient bands, found ${observedUpperSky.size} shades",
        )
    }

    @Test
    fun timeOfDayUpdatesLive() {
        var minute = 23 * 60
        val simulation = ForestSimulation(seed = 5, minuteOfDayProvider = { minute })
        assertEquals(TimeOfDay.NIGHT, simulation.timeOfDay)
        assertEquals(AutumnPalette.SKY_NIGHT_PURPLE, simulation.skyPixelAt(5, 5))

        minute = 13 * 60
        simulation.update(0.05f)
        assertEquals(TimeOfDay.DAY, simulation.timeOfDay)
        assertEquals(AutumnPalette.SKY_DAY_BLUE, simulation.skyPixelAt(5, 5))
    }

    @Test
    fun yellowStarsFlutterIndependentlyAndGraduallyDisappearAndReappear() {
        val simulation = ForestSimulation(seed = 55)
        assertTrue(simulation.stars.size >= 20, "Expected multiple stars across the sky")

        val initialStages = simulation.stars.map { it.brightnessStage() }.toSet()
        assertTrue(
            initialStages.size >= 3,
            "Stars must have staggered independent timers rather than sharing one brightness stage",
        )

        val star = simulation.stars.first()
        val observedStages = mutableSetOf<Int>()
        repeat(120) {
            observedStages.add(star.brightnessStage())
            simulation.update(0.05f)
        }

        assertTrue(0 in observedStages, "Star must gradually disappear (stage 0) during its cycle")
        assertTrue(4 in observedStages, "Star must reach full yellow brightness (stage 4) during its cycle")
        assertTrue(
            observedStages.size >= 4,
            "Star must transition gradually through intermediate yellow brightness stages, observed=$observedStages",
        )
    }

    @Test
    fun foregroundTreesAreThickAndEndlessBackgroundForestCoversFullWidth() {
        val simulation = ForestSimulation(seed = 77)
        val heroTree = simulation.trees.last()
        assertTrue(
            heroTree.spec.trunkBaseRadius >= 15,
            "Foreground hero tree trunkBaseRadius should be ~50% thicker (>=15), found ${heroTree.spec.trunkBaseRadius}",
        )
        assertTrue(
            heroTree.canopyRadiusEstimate >= 45,
            "Foreground hero canopy should spread widely (radius >=45), found ${heroTree.canopyRadiusEstimate}",
        )

        assertTrue(
            simulation.staticBackgroundTrees.size >= 115,
            "Background forest should contain >=115 static trees across 5 depth tiers, found ${simulation.staticBackgroundTrees.size}",
        )

        // Verify 5 background tree tiers become monotonically darker with increasing distance
        val tierStyles = ForestSimulation.staticTierStyles()
        assertEquals(5, tierStyles.size, "Expected 5 depth tiers reaching into abyssal horizon darkness")

        val tierLuminances = tierStyles.map { style ->
            val colors = listOf(
                style.barkDark,
                style.barkMain,
                style.barkLight,
                style.orangeDark,
                style.orangeMain,
                style.orangeLight,
                style.redDark,
                style.redLight,
            )
            colors.map { perceivedLuminance(it) }.average()
        }
        val foregroundLuminance = AutumnPalette.orangeCanopyRamp.map { perceivedLuminance(it) }.average()

        assertTrue(
            tierLuminances[0] < 0.08,
            "Furthest abyssal horizon tier must be deeply dark (<0.08), observed ${tierLuminances[0]}",
        )
        for (i in 0 until tierLuminances.lastIndex) {
            assertTrue(
                tierLuminances[i] < tierLuminances[i + 1],
                "Farther static tier $i (${tierLuminances[i]}) must be darker than nearer tier ${i + 1} (${tierLuminances[i + 1]})",
            )
        }
        assertTrue(
            tierLuminances.last() < foregroundLuminance,
            "Nearest static tier (${tierLuminances.last()}) must remain darker than foreground foliage ($foregroundLuminance)",
        )
        assertTrue(
            foregroundLuminance < 0.42,
            "30% darker foreground orange foliage luminance expected <0.42, observed $foregroundLuminance",
        )

        // Verify 100% pixel coverage across the entire background forest band with zero gaps
        for (x in 0 until PixelBuffer.VIRTUAL_WIDTH) {
            for (y in 47 until ForestSimulation.GROUND_TOP_Y) {
                assertTrue(
                    simulation.staticOverlayPixelAt(x, y) != 0,
                    "Background forest pixel at ($x, $y) must be filled with trees",
                )
            }
        }
    }

    @Test
    fun treesHaveDistinctBrightnessAndSaturationVariationsWithAtMostTwoPerCombination() {
        val simulation = ForestSimulation(seed = 88)
        val allVariations = simulation.trees.map { it.spec.colorVariation } +
            simulation.staticBackgroundTrees.map { it.colorVariation }

        for (v in allVariations) {
            assertTrue(
                v.brightnessDelta in -0.1001f..0.1001f,
                "Brightness delta must stay within ±10%, found ${v.brightnessDelta}",
            )
            assertTrue(
                v.saturationDelta in -0.1001f..0.1001f,
                "Saturation delta must stay within ±10%, found ${v.saturationDelta}",
            )
        }

        val distinctForegroundPalettes = simulation.trees.map { it.orangeCanopyRamp.toList() }.toSet()
        assertEquals(
            simulation.trees.size,
            distinctForegroundPalettes.size,
            "Each foreground tree should have its own unique shifted foliage palette",
        )

        val countsByCombo = allVariations.groupingBy { it }.eachCount()
        val maxShared = countsByCombo.values.maxOrNull() ?: 0
        assertTrue(
            maxShared <= 2,
            "At most 2 trees may share the same brightness/saturation combination, observed max=$maxShared",
        )
    }

    @Test
    fun rocksAndGreenBushesExistInForegroundAndBackgroundAndRenderToBuffer() {
        val simulation = ForestSimulation(seed = 64)
        val bgRocks = simulation.rocks.count { !it.isForeground }
        val fgRocks = simulation.rocks.count { it.isForeground }
        val bgBushes = simulation.bushes.count { !it.isForeground }
        val fgBushes = simulation.bushes.count { it.isForeground }

        assertTrue(bgRocks >= 8, "Expected >=8 background rocks, found $bgRocks")
        assertTrue(fgRocks >= 6, "Expected >=6 foreground rocks, found $fgRocks")
        assertTrue(bgBushes >= 8, "Expected >=8 background green bushes, found $bgBushes")
        assertTrue(fgBushes >= 6, "Expected >=6 foreground green bushes, found $fgBushes")

        val buffer = PixelBuffer()
        simulation.renderTo(buffer)
        val renderedColors = buffer.pixels.toSet()

        assertTrue(
            AutumnPalette.rockBgRamp.any { it in renderedColors },
            "Background rock colors must appear in the rendered frame",
        )
        assertTrue(
            AutumnPalette.rockFgRamp.any { it in renderedColors },
            "Foreground rock colors must appear in the rendered frame",
        )
        assertTrue(
            AutumnPalette.bushBgRamp.any { it in renderedColors },
            "Background green bush colors must appear in the rendered frame",
        )
        assertTrue(
            AutumnPalette.bushFgRamp.any { it in renderedColors },
            "Foreground green bush colors must appear in the rendered frame",
        )
    }

    @Test
    fun tallEmergentBackgroundTreesStickOutAndScaleSmallerWithDistance() {
        val simulation = ForestSimulation(seed = 77)
        val tallTrees = simulation.staticBackgroundTrees.filter { it.isTallEmergent }

        assertTrue(tallTrees.size >= 6, "Expected >=6 tall emergent background trees, found ${tallTrees.size}")

        val distinctSizes = tallTrees.map { it.trunkHeight to it.canopyScale }.toSet()
        assertEquals(
            tallTrees.size,
            distinctSizes.size,
            "Each tall emergent background tree should have a distinct size",
        )

        for (farTree in tallTrees) {
            for (nearTree in tallTrees) {
                if (farTree.tierIndex < nearTree.tierIndex) {
                    assertTrue(
                        farTree.trunkHeight < nearTree.trunkHeight,
                        "Farther tall tree (tier ${farTree.tierIndex}, h=${farTree.trunkHeight}) must be shorter than nearer tall tree (tier ${nearTree.tierIndex}, h=${nearTree.trunkHeight})",
                    )
                    assertTrue(
                        farTree.canopyScale < nearTree.canopyScale,
                        "Farther tall tree (tier ${farTree.tierIndex}, scale=${farTree.canopyScale}) must have smaller canopy scale than nearer tall tree (tier ${nearTree.tierIndex}, scale=${nearTree.canopyScale})",
                    )
                }
            }
        }

        // Verify tall emergent trees visibly extend above the normal horizon treeline (y < 36)
        var upperTreePixels = 0
        for (x in 0 until PixelBuffer.VIRTUAL_WIDTH) {
            for (y in 0 until 36) {
                if (simulation.staticOverlayPixelAt(x, y) != 0) {
                    upperTreePixels++
                }
            }
        }
        assertTrue(
            upperTreePixels > 100,
            "Tall emergent background trees should visibly stick out above y=36, observed $upperTreePixels pixels",
        )
    }

    @Test
    fun treesAndLeavesAreDarkerCloserToGroundAcrossAllTimesOfDay() {
        val simulation = sim(13 * 60, seed = 33)
        for (phase in TimeOfDay.entries) {
            for (tree in simulation.trees) {
                val midY = (tree.topY + tree.baseY) / 2
                val x = tree.spec.baseX
                val sampleColors = listOf(
                    tree.barkRamp[3],
                    tree.orangeCanopyRamp[3],
                    tree.redCanopyRamp[2],
                )
                for (raw in sampleColors) {
                    val topColor = tree.shadedColorAt(raw, x, tree.topY, phase)
                    val midColor = tree.shadedColorAt(raw, x, midY, phase)
                    val bottomColor = tree.shadedColorAt(raw, x, tree.baseY, phase)

                    val topLum = perceivedLuminance(topColor)
                    val midLum = perceivedLuminance(midColor)
                    val bottomLum = perceivedLuminance(bottomColor)

                    assertTrue(
                        bottomLum < midLum && midLum < topLum,
                        "Tree #${tree.spec.id} in $phase must darken monotonically toward ground: bottom=$bottomLum, mid=$midLum, top=$topLum",
                    )
                }
            }
        }
    }

    @Test
    fun nightCastsPurpleHueGradientOnTreesFadingTowardGround() {
        val simulation = sim(23 * 60, seed = 41)
        val tree = simulation.trees.last()
        val x = tree.spec.baseX
        val rawOrange = tree.orangeCanopyRamp[2]

        val topNight = tree.shadedColorAt(rawOrange, x, tree.topY, TimeOfDay.NIGHT)
        val midNight = tree.shadedColorAt(rawOrange, x, (tree.topY + tree.baseY) / 2, TimeOfDay.NIGHT)
        val bottomNight = tree.shadedColorAt(rawOrange, x, tree.baseY, TimeOfDay.NIGHT)

        fun blueToGreenRatio(argb: Int): Double {
            val g = ((argb ushr 8) and 0xFF).coerceAtLeast(1)
            val b = (argb and 0xFF)
            return b.toDouble() / g.toDouble()
        }

        val rawRatio = blueToGreenRatio(rawOrange)
        val topRatio = blueToGreenRatio(topNight)
        val midRatio = blueToGreenRatio(midNight)
        val bottomRatio = blueToGreenRatio(bottomNight)

        assertTrue(
            topRatio > midRatio && midRatio > bottomRatio,
            "Night purple hue cast must fade monotonically toward ground: topRatio=$topRatio, midRatio=$midRatio, bottomRatio=$bottomRatio",
        )
        assertTrue(
            topRatio > rawRatio + 0.15,
            "Night top crown must receive noticeable purple cast relative to base foliage: rawRatio=$rawRatio, topRatio=$topRatio",
        )
        // Near ground (heightRatio == 0), purple cast weight fades to 0 so R/G/B proportions stay close to base
        val baseB = (rawOrange and 0xFF).toFloat()
        val bottomB = (bottomNight and 0xFF).toFloat()
        val baseR = ((rawOrange ushr 16) and 0xFF).coerceAtLeast(1).toFloat()
        val bottomR = ((bottomNight ushr 16) and 0xFF).coerceAtLeast(1).toFloat()
        val bottomBRRatio = bottomB / bottomR
        val baseBRRatio = baseB / baseR
        assertTrue(
            kotlin.math.abs(bottomBRRatio - baseBRRatio) < 0.04f,
            "Night purple cast must fade out at ground level: baseB/R=$baseBRRatio, bottomB/R=$bottomBRRatio",
        )
    }

    @Test
    fun treesReceiveDirectionalLightShadingMatchingTimeOfDaySunPosition() {
        val simulation = sim(13 * 60, seed = 51)
        val heroTree = simulation.trees.last()
        val sampleY = heroTree.topY + (heroTree.baseY - heroTree.topY) / 4
        val leftX = heroTree.spec.baseX - heroTree.spanHalfWidth
        val rightX = heroTree.spec.baseX + heroTree.spanHalfWidth
        val rawLeaf = heroTree.orangeCanopyRamp[2]

        for (phase in listOf(TimeOfDay.MORNING, TimeOfDay.DAY)) {
            val leftLum = perceivedLuminance(heroTree.shadedColorAt(rawLeaf, leftX, sampleY, phase))
            val rightLum = perceivedLuminance(heroTree.shadedColorAt(rawLeaf, rightX, sampleY, phase))
            assertTrue(
                leftLum > rightLum,
                "In $phase (sun on left), left tree crown ($leftLum) must be brighter than right ($rightLum)",
            )
        }

        val eveningLeftLum = perceivedLuminance(heroTree.shadedColorAt(rawLeaf, leftX, sampleY, TimeOfDay.EVENING))
        val eveningRightLum = perceivedLuminance(heroTree.shadedColorAt(rawLeaf, rightX, sampleY, TimeOfDay.EVENING))
        assertTrue(
            eveningRightLum > eveningLeftLum,
            "In EVENING (sun on right), right tree crown ($eveningRightLum) must be brighter than left ($eveningLeftLum)",
        )
    }

    @Test
    fun foregroundTreeCanopyCoversMiddleBranchesAndBarkWithLeaves() {
        val simulation = sim(13 * 60, seed = 23)
        for (tree in simulation.trees) {
            val buffer = PixelBuffer()
            tree.renderTo(buffer, TimeOfDay.DAY)

            val canopyCoords = tree.canopyCells.map { it.x to it.y }.toSet()
            for (cell in tree.canopyCells) {
                if (cell.x !in 0 until buffer.width || cell.y !in 0 until buffer.height) continue
                val expectedLeaf = tree.shadedColorAt(cell.currentColor(), cell.x, cell.y, TimeOfDay.DAY)
                assertEquals(
                    expectedLeaf,
                    buffer.getPixel(cell.x, cell.y),
                    "Tree #${tree.spec.id} at (${cell.x}, ${cell.y}) must draw leaf over bark",
                )
            }

            val cx = tree.canopyCenterX
            val cy = tree.canopyCenterY
            for (y in (cy - 6)..(cy + 8)) {
                for (x in (cx - 10)..(cx + 10)) {
                    assertTrue(
                        (x to y) in canopyCoords,
                        "Tree #${tree.spec.id} middle canopy region missing leaf coverage at ($x, $y)",
                    )
                }
            }
        }
    }

    @Test
    fun leavesScaleWithTreeDistanceAndLandOnLogicalTreeGroundPlane() {
        val factory = LeafFlyweightFactory()
        for (variant in LeafVariant.entries) {
            for (step in 0 until LeafFlyweightFactory.ROTATION_STEPS) {
                val tinyCount = factory.getSprite(variant, LeafColorTone.AMBER_GOLD, step, LeafSizeTier.TINY).activePixelCount
                val smallCount = factory.getSprite(variant, LeafColorTone.AMBER_GOLD, step, LeafSizeTier.SMALL).activePixelCount
                val medCount = factory.getSprite(variant, LeafColorTone.AMBER_GOLD, step, LeafSizeTier.MEDIUM).activePixelCount
                val largeCount = factory.getSprite(variant, LeafColorTone.AMBER_GOLD, step, LeafSizeTier.LARGE).activePixelCount
                assertTrue(
                    tinyCount < smallCount && smallCount < medCount && medCount < largeCount,
                    "Expected strictly increasing leaf size for $variant step=$step: $tinyCount < $smallCount < $medCount < $largeCount",
                )
            }
        }

        val simulation = sim(13 * 60, seed = 73)
        val sortedByDepth = simulation.trees.sortedBy { it.baseY }
        val farthestFg = sortedByDepth.first()
        val closestFg = sortedByDepth.last()
        assertEquals(LeafSizeTier.SMALL, farthestFg.leafSizeTier)
        assertEquals(LeafSizeTier.LARGE, closestFg.leafSizeTier)

        // Advance simulation long enough for leaves to fall onto their respective ground planes
        repeat(240) { simulation.update(0.05f) }

        val leaves = simulation.leaves
        assertTrue(leaves.isNotEmpty(), "Simulation must maintain active falling and landed leaves")

        for (leaf in leaves) {
            assertTrue(
                leaf.groundY >= (leaf.sourceTreeBaseY - 1).toFloat() &&
                    leaf.groundY <= (leaf.sourceTreeBaseY + 2).toFloat(),
                "Leaf id=${leaf.id} groundY=${leaf.groundY} must align with sourceTreeBaseY=${leaf.sourceTreeBaseY}",
            )
            assertTrue(
                leaf.x >= leaf.minLandingX - 0.01f && leaf.x <= leaf.maxLandingX + 0.01f,
                "Leaf id=${leaf.id} x=${leaf.x} must stay within parent tree ground footprint [${leaf.minLandingX}, ${leaf.maxLandingX}]",
            )
        }

        val closestHeroLeaves = leaves.filter { it.sourceTreeBaseY >= 132 }
        assertTrue(
            closestHeroLeaves.isNotEmpty(),
            "Closest hero foreground trees (baseY >= 132) must spawn large foreground leaves",
        )
        assertTrue(
            closestHeroLeaves.all { it.sizeTier == LeafSizeTier.LARGE && it.groundY >= 132f },
            "Closest foreground tree leaves must use LARGE tier and land further down on groundY >= 132",
        )
        val smallerDistantLeaves = leaves.filter { it.sourceTreeBaseY <= 122 }
        assertTrue(
            smallerDistantLeaves.any { it.sizeTier == LeafSizeTier.SMALL || it.sizeTier == LeafSizeTier.TINY },
            "Farther trees (baseY <= 122) must drop smaller (SMALL or TINY) leaves",
        )
    }

    @Test
    fun menuOakBarkOutlineUsesDarkerOakPaletteAndMatchesBetweenButtonAndScreen() {
        assertEquals("Menu", MENU_BUTTON_LABEL)
        assertEquals(AutumnPalette.barkRamp.size, AutumnPalette.uiOakBarkRamp.size)
        for (i in AutumnPalette.uiOakBarkRamp.indices) {
            val oakLum = perceivedLuminance(AutumnPalette.uiOakBarkRamp[i])
            val treeBarkLum = perceivedLuminance(AutumnPalette.barkRamp[i])
            assertTrue(
                oakLum < treeBarkLum,
                "UI dark oak stop $i ($oakLum) must be darker than tree bark stop $i ($treeBarkLum)",
            )
        }

        val fill = AutumnPalette.UI_MENU_BROWN_FILL
        val alpha = (fill ushr 24) and 0xFF
        val r = (fill ushr 16) and 0xFF
        val g = (fill ushr 8) and 0xFF
        val b = fill and 0xFF
        assertTrue(alpha in 120..235, "Menu fill must be semi-transparent, alpha=$alpha")
        assertTrue(r > g && g > b, "Menu fill must be brown (R=$r > G=$g > B=$b)")

        val uiRampSet = AutumnPalette.uiOakBarkRamp.toSet()
        for ((cols, rows) in listOf(32 to 15, 160 to 100)) {
            val observedShades = mutableSetOf<Int>()
            for (y in 0 until rows) {
                for (x in 0 until cols) {
                    val color = oakBarkBorderColorAt(x, y, cols, rows, BARK_BORDER_THICKNESS_CELLS)
                    val inInterior = x in BARK_BORDER_THICKNESS_CELLS until (cols - BARK_BORDER_THICKNESS_CELLS) &&
                        y in BARK_BORDER_THICKNESS_CELLS until (rows - BARK_BORDER_THICKNESS_CELLS)
                    val isCorner = (x == 0 || x == cols - 1) && (y == 0 || y == rows - 1)
                    if (inInterior || isCorner) {
                        assertEquals(0, color, "Interior/corner at ($x, $y) must remain transparent")
                    } else {
                        assertTrue(color in uiRampSet, "Border pixel at ($x, $y) must belong to uiOakBarkRamp")
                        observedShades.add(color)
                    }
                }
            }
            assertTrue(
                observedShades.size >= 4,
                "Expected multi-tone oak bark texture on ${cols}x$rows border, observed ${observedShades.size} shades",
            )
        }
    }

    @Test
    fun menuButtonTogglesScreenAndAnimatesFromButtonToCenteredScreenWithSpacing() {
        val controller = MenuUiController()
        assertEquals(false, controller.isOpen)
        assertEquals(true, controller.isForestGustInputEnabled)
        assertEquals(true, controller.shouldAllowForestGust(0f))

        assertEquals(true, controller.onMenuButtonClick())
        assertEquals(true, controller.isOpen)
        assertEquals(false, controller.isForestGustInputEnabled)
        assertEquals(false, controller.shouldAllowForestGust(1f))

        assertEquals(false, controller.onMenuButtonClick())
        assertEquals(false, controller.isOpen)
        assertEquals(true, controller.isForestGustInputEnabled)
        assertEquals(false, controller.shouldAllowForestGust(0.4f))
        assertEquals(true, controller.shouldAllowForestGust(0f))

        val vw = 960f
        val vh = 540f
        val metrics = computeMenuLayoutMetrics(vw, vh)

        // Button in upper-left with spacing from left and top edges
        assertTrue(metrics.buttonBounds.left >= 12f, "Button must have left spacing")
        assertTrue(metrics.buttonBounds.top >= 12f, "Button must have top spacing")
        assertTrue(metrics.buttonBounds.right < vw * 0.25f, "Button must stay in upper-left quadrant")
        assertTrue(metrics.buttonBounds.bottom < vh * 0.25f, "Button must stay near upper-left")

        // Enlarged 1.5x screen stays centered horizontally, keeps gap below Menu button & from edges
        assertTrue(metrics.panelBounds.width >= 820f, "Enlarged Menu screen width must reflect ~1.5x increase (${metrics.panelBounds.width})")
        assertTrue(metrics.panelBounds.height >= 440f, "Enlarged Menu screen height must reflect ~1.5x increase (${metrics.panelBounds.height})")
        assertTrue(metrics.panelBounds.left >= 24f, "Screen must maintain left margin")
        assertTrue(vw - metrics.panelBounds.right >= 24f, "Screen must maintain right margin")
        assertTrue(metrics.panelBounds.top > metrics.buttonBounds.bottom, "Screen must leave vertical gap below Menu button")
        assertTrue(vh - metrics.panelBounds.bottom >= 16f, "Screen must not fill bottom edge")
        assertTrue(kotlin.math.abs(metrics.panelBounds.centerX - vw * 0.5f) < 1f, "Screen must be horizontally centered")

        val tStart = computeMenuPopupTransform(metrics, 0f)
        val tMid = computeMenuPopupTransform(metrics, 0.5f)
        val tEnd = computeMenuPopupTransform(metrics, 1f)

        assertTrue(kotlin.math.abs(tStart.centerX - metrics.buttonBounds.centerX) < 0.1f)
        assertTrue(kotlin.math.abs(tStart.centerY - metrics.buttonBounds.centerY) < 0.1f)
        assertTrue(tStart.scaleX < tMid.scaleX && tMid.scaleX < tEnd.scaleX)
        assertTrue(tStart.scaleY < tMid.scaleY && tMid.scaleY < tEnd.scaleY)
        assertTrue(kotlin.math.abs(tEnd.centerX - metrics.panelBounds.centerX) < 0.1f)
        assertTrue(kotlin.math.abs(tEnd.centerY - metrics.panelBounds.centerY) < 0.1f)
        assertEquals(1f, tEnd.scaleX)
        assertEquals(1f, tEnd.scaleY)
        assertEquals(1f, tEnd.alpha)
    }

    @Test
    fun tasksHeaderUsesLeafSpriteOutlineInUpperLeftAndPixelifySansIsBundled() {
        assertEquals("Tasks", TASKS_HEADER_LABEL)
        assertEquals(21, TASKS_HEADER_FONT_SIZE_SP)
        assertEquals(false, SHOW_TOP_RIGHT_STATS_WINDOW)
        assertEquals(false, TASKS_HEADER_DRAWS_OWN_BACKGROUND)

        val metrics = computeMenuLayoutMetrics(960f, 540f)
        assertEquals(metrics.buttonBounds.left, metrics.tasksHeaderBounds.left)
        assertEquals(metrics.buttonBounds.top, metrics.tasksHeaderBounds.top)
        assertEquals(162f, metrics.tasksHeaderBounds.width)
        assertEquals(72f, metrics.tasksHeaderBounds.height)
        assertTrue(metrics.tasksHeaderBounds.width < metrics.panelBounds.width * 0.25f)
        assertTrue(metrics.tasksHeaderBounds.height < metrics.panelBounds.height * 0.25f)

        val leafColors = LeafColorTone.entries.flatMap { tone ->
            listOf(tone.shadowArgb, tone.bodyArgb, tone.highlightArgb, tone.veinArgb)
        }.toSet()
        val factory = LeafFlyweightFactory()
        val cols = 54
        val rows = 24
        val placements = buildTasksOutlineLeaves(cols, rows, TASKS_HEADER_BODY_MARGIN_CELLS)
        assertTrue(placements.isNotEmpty())
        assertTrue(
            placements.map { it.rotationStep }.toSet().size >= 6,
            "Tasks underline leaves must use randomized rotations across 45-degree steps",
        )
        assertTrue(
            placements.map { it.variant }.toSet().size >= 2,
            "Tasks underline must mix multiple leaf variants",
        )
        assertTrue(
            placements.any { it.colorTone.isReddishHeaderHue } &&
                placements.any { !it.colorTone.isReddishHeaderHue },
            "Tasks underline must mix existing autumn leaf tones with reddish-hue leaf sprites",
        )

        // Ends of the curved underline must rise upward compared to the middle dip
        val leftX = TASKS_HEADER_BODY_MARGIN_CELLS
        val rightX = cols - 1 - leftX
        val leftEndAvgY = placements.filter { it.centerX <= leftX + 3 }.map { it.centerY }.average()
        val rightEndAvgY = placements.filter { it.centerX >= rightX - 3 }.map { it.centerY }.average()
        val middleAvgY = placements.filter { it.centerX in (cols / 2 - 3)..(cols / 2 + 3) }.map { it.centerY }.average()
        assertTrue(
            leftEndAvgY < middleAvgY && rightEndAvgY < middleAvgY,
            "Tasks leaf underline must curve upward at both ends: left=$leftEndAvgY, mid=$middleAvgY, right=$rightEndAvgY",
        )

        val grid = rasterizeTasksLeafBorderGrid(
            totalColumns = cols,
            totalRows = rows,
            flyweightFactory = factory,
            pathMarginCells = TASKS_HEADER_BODY_MARGIN_CELLS,
            placements = placements,
        )
        // A second render pass with the same factory reuses all cached Flyweight sprites
        rasterizeTasksLeafBorderGrid(
            totalColumns = cols,
            totalRows = rows,
            flyweightFactory = factory,
            pathMarginCells = TASKS_HEADER_BODY_MARGIN_CELLS,
            placements = placements,
        )

        val observedColors = mutableSetOf<Int>()
        for (y in 0 until rows) {
            for (x in 0 until cols) {
                val color = grid[y * cols + x]
                if (y <= 9) {
                    assertEquals(0, color, "Upper text region ($x, $y) behind Tasks label must remain clear")
                }
                if (color != 0) {
                    assertTrue(color in leafColors, "Underline pixel at ($x, $y) must come from LeafSpriteFlyweight")
                    observedColors += color
                }
            }
        }
        assertTrue(observedColors.size >= 5, "Curved underline must include varied orange and reddish shades")
        assertTrue(factory.totalRequests > 0L && factory.cacheHits > 0L, "Tasks underline must reuse shared Flyweight leaf sprites")
        assertTrue(isPixelifySansFontBundled(), "PixelifySans.ttf must be bundled in classpath resources")
    }

    private fun perceivedLuminance(argb: Int): Double {
        val r = ((argb ushr 16) and 0xFF) / 255.0
        val g = ((argb ushr 8) and 0xFF) / 255.0
        val b = (argb and 0xFF) / 255.0
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }
}
