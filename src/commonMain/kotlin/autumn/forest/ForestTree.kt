package autumn.forest

import autumn.flyweight.LeafSizeTier
import autumn.gfx.AutumnPalette
import autumn.gfx.PixelBuffer
import autumn.gfx.TreeColorVariation
import autumn.time.TimeOfDay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Specification for a single organic canopy cluster relative to the tree crown anchor.
 */
data class CanopyLobeSpec(
    val dx: Int,
    val dy: Int,
    val rx: Int,
    val ry: Int,
    val orangeBias: Float = 0.75f,
)

/**
 * Immutable configuration describing a procedural pixel-art tree in the scene.
 */
data class TreeSpec(
    val id: Int,
    val baseX: Int,
    val baseY: Int,
    val trunkHeight: Int,
    val trunkBaseRadius: Int,
    val leanOffset: Float,
    val seed: Int,
    val canopyLobes: List<CanopyLobeSpec>,
    val colorVariation: TreeColorVariation = TreeColorVariation(0f, 0f),
)

/**
 * A precomputed bark pixel on a tree's roots, trunk, or limbs.
 */
data class TrunkPixel(
    val x: Int,
    val y: Int,
    val argb: Int,
    val foreground: Boolean = false,
)

/**
 * A single pixel cell inside a tree's foliage canopy supporting pixel-by-pixel rustling.
 */
class CanopyPixelCell(
    val x: Int,
    val y: Int,
    val isOrangeFamily: Boolean,
    val baseShadeIndex: Int,
    val isPerimeter: Boolean,
    val phase: Float,
    private val orangeRamp: IntArray = AutumnPalette.orangeCanopyRamp,
    private val redRamp: IntArray = AutumnPalette.redCanopyRamp,
) {
    /** Per-frame shade index offset (-1, 0, +1) driven by travelling wind ripples. */
    var currentShadeOffset: Int = 0

    /** Per-frame 1-pixel horizontal rustle offset for canopy fringe pixels. */
    var edgeDx: Int = 0

    /** Per-frame 1-pixel vertical rustle offset for canopy fringe pixels. */
    var edgeDy: Int = 0

    fun currentColor(): Int = AutumnPalette.canopyShade(
        isOrangeFamily = isOrangeFamily,
        shadeIndex = baseShadeIndex + currentShadeOffset,
        orangeRamp = orangeRamp,
        redRamp = redRamp,
    )
}

/**
 * Procedural pixel-art autumn tree with detailed light-brown bark texturing, per-tree
 * brightness/saturation shading, and a canopy whose individual pixels rustle and shimmer.
 */
class ForestTree(val spec: TreeSpec) {
    val barkRamp: IntArray = AutumnPalette.applyVariation(AutumnPalette.barkRamp, spec.colorVariation)
    val orangeCanopyRamp: IntArray = AutumnPalette.applyVariation(AutumnPalette.orangeCanopyRamp, spec.colorVariation)
    val redCanopyRamp: IntArray = AutumnPalette.applyVariation(AutumnPalette.redCanopyRamp, spec.colorVariation)

    val trunkPixels: List<TrunkPixel>
    val canopyCells: List<CanopyPixelCell>

    /** Local wind excitation boost (decays smoothly over time after a gust or click). */
    var gustExcitation: Float = 0f
        private set

    val canopyCenterX: Int
    val canopyCenterY: Int
    val canopyRadiusEstimate: Int
    val topY: Int
    val baseY: Int = spec.baseY
    val spanHalfWidth: Int
    val leafSizeTier: LeafSizeTier = when {
        spec.trunkBaseRadius <= 11 -> LeafSizeTier.SMALL
        spec.trunkBaseRadius <= 14 -> LeafSizeTier.MEDIUM
        else -> LeafSizeTier.LARGE
    }

    init {
        val trunkMap = LinkedHashMap<Long, TrunkPixel>()
        val canopyBuilder = LinkedHashMap<Long, CanopyPixelCell>()

        buildTrunkAndBranches(trunkMap)
        buildCanopyCells(canopyBuilder)

        trunkPixels = trunkMap.values.toList()
        canopyCells = canopyBuilder.values.toList()

        var minY = spec.baseY - spec.trunkHeight
        var maxHalfDx = spec.trunkBaseRadius
        for (px in trunkPixels) {
            if (px.y < minY) minY = px.y
            val dx = abs(px.x - spec.baseX)
            if (dx > maxHalfDx) maxHalfDx = dx
        }
        if (canopyCells.isNotEmpty()) {
            var sumX = 0L
            var sumY = 0L
            var minX = Int.MAX_VALUE
            var maxX = Int.MIN_VALUE
            for (cell in canopyCells) {
                sumX += cell.x
                sumY += cell.y
                if (cell.x < minX) minX = cell.x
                if (cell.x > maxX) maxX = cell.x
                if (cell.y < minY) minY = cell.y
                val dx = abs(cell.x - spec.baseX)
                if (dx > maxHalfDx) maxHalfDx = dx
            }
            canopyCenterX = (sumX / canopyCells.size).toInt()
            canopyCenterY = (sumY / canopyCells.size).toInt()
            canopyRadiusEstimate = ((maxX - minX) / 2).coerceAtLeast(10)
        } else {
            canopyCenterX = spec.baseX
            canopyCenterY = spec.baseY - spec.trunkHeight
            canopyRadiusEstimate = 12
        }
        topY = minY
        spanHalfWidth = maxHalfDx.coerceAtLeast(spec.trunkBaseRadius)
    }

    /** Adds localized gust energy to excite pixel-by-pixel rustling in this tree's canopy. */
    fun excite(amount: Float) {
        gustExcitation = (gustExcitation + amount).coerceIn(0f, 1.8f)
    }

    /** Decays temporary gust excitation toward zero. */
    fun decayExcitation(deltaSeconds: Float) {
        if (gustExcitation > 0f) {
            gustExcitation = (gustExcitation - deltaSeconds * 0.95f).coerceAtLeast(0f)
        }
    }

    /**
     * Updates every canopy pixel independently so foliage shimmers in travelling waves
     * and perimeter pixels shift by single grid steps.
     */
    fun updateRustle(
        timeSeconds: Float,
        ambientWindStrength: Float,
    ) {
        val totalEnergy = (0.45f + ambientWindStrength * 0.55f + gustExcitation * 0.95f)
        val waveSpeed = 2.6f + gustExcitation * 2.4f
        val edgeThreshold = (0.78f - ambientWindStrength * 0.16f - gustExcitation * 0.34f)
            .coerceAtLeast(0.24f)

        for (cell in canopyCells) {
            val wave = sin(
                timeSeconds * waveSpeed +
                    cell.x * 0.37f +
                    cell.y * 0.23f +
                    cell.phase,
            )
            val flutter = sin(timeSeconds * 5.7f + cell.phase * 3.1f)
            val combined = (wave * 0.65f + flutter * 0.35f) * totalEnergy

            cell.currentShadeOffset = when {
                combined > 0.55f -> 1
                combined < -0.60f -> -1
                else -> 0
            }

            if (cell.isPerimeter) {
                val edgeWave = sin(
                    timeSeconds * (waveSpeed + 0.9f) +
                        cell.phase * 1.9f +
                        cell.x * 0.45f,
                )
                if (edgeWave > edgeThreshold) {
                    cell.edgeDx = 1
                    cell.edgeDy = if (flutter > 0.32f) 1 else 0
                } else if (edgeWave < -(edgeThreshold + 0.10f)) {
                    cell.edgeDx = 0
                    cell.edgeDy = -1
                } else {
                    cell.edgeDx = 0
                    cell.edgeDy = 0
                }
            }
        }
    }

    /**
     * Computes the final time-of-day lit color for a raw trunk or foliage pixel at ([x], [y])
     * belonging to this tree.
     */
    fun shadedColorAt(
        rawArgb: Int,
        x: Int,
        y: Int,
        timeOfDay: TimeOfDay,
    ): Int = AutumnPalette.shadeTreePixel(
        argb = rawArgb,
        x = x,
        y = y,
        treeCenterX = spec.baseX,
        treeSpanHalfWidth = spanHalfWidth,
        treeTopY = topY,
        treeBaseY = baseY,
        timeOfDay = timeOfDay,
    )

    /**
     * Renders trunk and branch bark behind the foliage, then draws the dense rustling
     * canopy leaves over them so middle branches remain covered by leaves, applying
     * vertical ground-proximity darkening and [timeOfDay] light gradients.
     */
    fun renderTo(
        buffer: PixelBuffer,
        timeOfDay: TimeOfDay = TimeOfDay.DAY,
    ) {
        for (px in trunkPixels) {
            buffer.setPixel(px.x, px.y, shadedColorAt(px.argb, px.x, px.y, timeOfDay))
        }
        for (cell in canopyCells) {
            val drawX = cell.x + cell.edgeDx
            val drawY = cell.y + cell.edgeDy
            buffer.setPixel(
                x = drawX,
                y = drawY,
                argb = shadedColorAt(cell.currentColor(), drawX, drawY, timeOfDay),
            )
        }
    }

    /**
     * Returns the vertical ground-plane coordinate band at the foot of this tree
     * where its fallen leaves logically come to rest.
     */
    fun logicalGroundYRange(): ClosedFloatingPointRange<Float> {
        val minY = spec.baseY.coerceIn(110, PixelBuffer.VIRTUAL_HEIGHT - 2).toFloat()
        val maxY = (spec.baseY + 2).coerceIn(minY.toInt(), PixelBuffer.VIRTUAL_HEIGHT - 1).toFloat()
        return minY..maxY
    }

    /**
     * Returns the horizontal ground footprint beneath this tree's canopy.
     */
    fun logicalGroundXRange(): ClosedFloatingPointRange<Float> {
        val minX = (spec.baseX - spanHalfWidth - 4).coerceIn(2, PixelBuffer.VIRTUAL_WIDTH - 3).toFloat()
        val maxX = (spec.baseX + spanHalfWidth + 4).coerceIn(minX.toInt(), PixelBuffer.VIRTUAL_WIDTH - 3).toFloat()
        return minX..maxX
    }

    /**
     * Picks an emission coordinate inside this tree's canopy for newly detached leaves.
     */
    fun sampleCanopyPoint(unitSelector: Float): Pair<Int, Int> {
        if (canopyCells.isEmpty()) return spec.baseX to (spec.baseY - spec.trunkHeight)
        val idx = (unitSelector * canopyCells.size).toInt().coerceIn(0, canopyCells.lastIndex)
        val cell = canopyCells[idx]
        return cell.x to cell.y
    }

    private fun buildTrunkAndBranches(out: MutableMap<Long, TrunkPixel>) {
        val h = spec.trunkHeight.coerceAtLeast(16)
        val knotY1 = (h * 0.34f).roundToInt()
        val knotY2 = (h * 0.62f).roundToInt()

        for (t in 0..h) {
            val y = spec.baseY - t
            val ratio = t.toFloat() / h
            val centerX = trunkCenterXAt(t, ratio)
            val flareScale = (spec.trunkBaseRadius / 10f).coerceAtLeast(0.7f)
            val rootFlare = if (t < 14) ((14 - t) * (14 - t) * 0.055f * flareScale) else 0f
            val radius = (spec.trunkBaseRadius * (1f - 0.34f * ratio) + rootFlare)
                .roundToInt()
                .coerceAtLeast(2)

            for (dx in -radius..radius) {
                // Carve symmetric root buttress clefts near ground level so thick roots grip the soil
                val isWideRootCleft = t <= 3 && radius >= 10 &&
                    (abs(dx) == radius / 3 || abs(dx) == (radius * 2) / 3)
                val isStandardRootCleft = t <= 3 && radius in 6..9 && abs(dx) == radius / 2
                if (isWideRootCleft || isStandardRootCleft) continue

                val x = centerX + dx
                val argb = shadeBarkPixel(
                    x = x,
                    y = y,
                    centerX = centerX,
                    halfWidth = radius,
                    heightRatio = ratio,
                    t = t,
                    knotY1 = knotY1,
                    knotY2 = knotY2,
                )
                // Keep trunk pixels behind canopy foliage
                out[packCoord(x, y)] = TrunkPixel(x, y, argb, foreground = false)
            }
        }

        // Thick forked boughs and secondary sub-branches reaching widely into the canopy lobes
        val crownBaseY = spec.baseY - h
        val forkY = spec.baseY - (h * 0.66f).roundToInt()
        val upperForkY = spec.baseY - (h * 0.82f).roundToInt()

        for ((index, lobe) in spec.canopyLobes.withIndex()) {
            val targetX = spec.baseX + (lobe.dx * 0.95f).roundToInt()
            val targetY = crownBaseY + (lobe.dy * 0.74f).roundToInt() + 2
            val startY = if (index % 2 == 0) forkY else upperForkY
            val startT = (spec.baseY - startY).coerceAtLeast(0)
            val startX = trunkCenterXAt(startT, startT.toFloat() / h)
            val branchStartRadius = (spec.trunkBaseRadius * 0.54f).roundToInt().coerceIn(3, 9)

            drawBranchSegment(
                out = out,
                x0 = startX,
                y0 = startY,
                x1 = targetX,
                y1 = targetY,
                startRadius = branchStartRadius,
                foreground = false,
            )

            // Secondary outward twig forks supporting massive wide lateral lobes
            if (abs(lobe.dx) >= 18) {
                val midX = (startX + targetX) / 2
                val midY = (startY + targetY) / 2
                val sign = if (lobe.dx >= 0) 1 else -1
                drawBranchSegment(
                    out = out,
                    x0 = midX,
                    y0 = midY,
                    x1 = targetX + sign * 8,
                    y1 = targetY - 8,
                    startRadius = (branchStartRadius / 2).coerceAtLeast(2),
                    foreground = false,
                )
                drawBranchSegment(
                    out = out,
                    x0 = (midX + targetX) / 2,
                    y0 = (midY + targetY) / 2,
                    x1 = targetX + sign * 4,
                    y1 = targetY + 5,
                    startRadius = (branchStartRadius / 3).coerceAtLeast(1),
                    foreground = false,
                )
            }
        }
    }

    private fun drawBranchSegment(
        out: MutableMap<Long, TrunkPixel>,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        startRadius: Int,
        foreground: Boolean,
    ) {
        val steps = maxOf(abs(x1 - x0), abs(y1 - y0), 1)
        for (i in 0..steps) {
            val p = i.toFloat() / steps
            val cx = (x0 + (x1 - x0) * p).roundToInt()
            val cy = (y0 + (y1 - y0) * p).roundToInt()
            val r = (startRadius * (1f - 0.55f * p)).roundToInt().coerceAtLeast(1)

            for (oy in -r..r) {
                for (ox in -r..r) {
                    if (ox * ox + oy * oy > r * r + 1) continue
                    val px = cx + ox
                    val py = cy + oy
                    val barkStriation = ((px * 3 + py / 2 + spec.seed) and 3)
                    val baseShade = when {
                        oy > 0 || ox > 0 -> 1
                        ox < 0 && oy <= 0 -> 3
                        else -> 2
                    }
                    val adjustedShade = when (barkStriation) {
                        0 -> baseShade - 1
                        3 -> baseShade + 1
                        else -> baseShade
                    }.coerceIn(0, barkRamp.lastIndex)
                    val bark = barkRamp[adjustedShade]
                    // Keep branches behind canopy foliage so leaves cover the middle crown
                    out[packCoord(px, py)] = TrunkPixel(px, py, bark, foreground = false)
                }
            }
        }
    }

    private fun trunkCenterXAt(t: Int, ratio: Float): Int {
        val sway = sin(t * 0.09f + spec.seed * 0.7f) * 1.3f
        val lean = spec.leanOffset * ratio
        return spec.baseX + (sway + lean).roundToInt()
    }

    private fun shadeBarkPixel(
        x: Int,
        y: Int,
        centerX: Int,
        halfWidth: Int,
        heightRatio: Float,
        t: Int,
        knotY1: Int,
        knotY2: Int,
    ): Int {
        val u = (x - centerX).toFloat() / halfWidth.coerceAtLeast(1)

        // Base cylindrical shading (upper-left light source)
        var shade = when {
            u < -0.55f -> 3.3f
            u < -0.05f -> 2.8f
            u < 0.45f -> 2.0f
            else -> 1.1f
        }

        // Vertical bark fissures and ridges in staggered 3-4px vertical plates
        val ridgeCell = ((x * 5 + ((y + (x and 1)) / 3) * 3 + spec.seed * 7) and 0x7)
        when (ridgeCell) {
            0 -> shade -= 1.35f // deep bark fissure
            1 -> shade -= 0.70f // secondary bark crevice edge
            4, 5 -> shade += 0.75f // raised bark plate highlight
        }

        // Subtle oval bark knots scaled proportionally to trunk width
        if (halfWidth >= 6) {
            val knotCenter1 = centerX - 2
            val knotCenter2 = centerX + 2
            val dist1 = abs(t - knotY1) + abs(x - knotCenter1)
            val dist2 = abs(t - knotY2) + abs(x - knotCenter2)
            if (abs(t - knotY1) <= 2 && abs(x - knotCenter1) <= 2 && dist1 <= 3) {
                shade = if (dist1 <= 1) 0f else 3.3f
            } else if (abs(t - knotY2) <= 2 && abs(x - knotCenter2) <= 2 && dist2 <= 3) {
                shade = if (dist2 <= 1) 0f else 1.1f
            }
        } else if (halfWidth >= 3) {
            val knotCenter1 = centerX - 1
            val knotCenter2 = centerX + 1
            if (abs(t - knotY1) <= 1 && abs(x - knotCenter1) <= 1) {
                shade = if (t == knotY1 && x == knotCenter1) 0f else 3.2f
            } else if (abs(t - knotY2) <= 1 && abs(x - knotCenter2) <= 1) {
                shade = if (t == knotY2 && x == knotCenter2) 0f else 1.1f
            }
        }

        // Canopy ambient occlusion shadow near the crown junction
        if (heightRatio > 0.78f) {
            shade -= 0.75f
        }

        val index = shade.roundToInt().coerceIn(0, barkRamp.lastIndex)
        return barkRamp[index]
    }

    private fun buildCanopyCells(out: MutableMap<Long, CanopyPixelCell>) {
        val crownAnchorY = spec.baseY - spec.trunkHeight
        val occupied = HashSet<Long>()
        val tempMeta = LinkedHashMap<Long, RawCanopyPixel>()

        for ((lobeIndex, lobe) in spec.canopyLobes.withIndex()) {
            val cx = spec.baseX + lobe.dx
            val cy = crownAnchorY + lobe.dy
            val rx = lobe.rx.coerceAtLeast(4)
            val ry = lobe.ry.coerceAtLeast(4)

            for (py in (cy - ry - 1)..(cy + ry + 1)) {
                for (px in (cx - rx - 1)..(cx + rx + 1)) {
                    val nx = (px - cx).toFloat() / rx
                    val ny = (py - cy).toFloat() / ry
                    val distSq = nx * nx + ny * ny

                    val edgeJitter = (hashUnit(px, py, spec.seed + lobeIndex * 19) - 0.5f) * 0.34f
                    if (distSq > 1.0f + edgeJitter) continue

                    val key = packCoord(px, py)
                    occupied.add(key)

                    // Compute upper-left crown lighting + organic leaf cluster dither
                    val light = 0.52f - nx * 0.32f - ny * 0.44f
                    val speckle = (hashUnit(px / 2, py / 2, spec.seed + 97) - 0.5f) * 0.38f
                    val familyHash = hashUnit(px, py, spec.seed + lobeIndex * 41 + 13)
                    val isOrange = familyHash < lobe.orangeBias
                    val maxShade = if (isOrange) 4 else 3
                    val shadeIndex = ((light + speckle) * maxShade).roundToInt().coerceIn(0, maxShade)

                    val phase = hashUnit(px, py, spec.seed + 509) * (2f * PI.toFloat())
                    val existing = tempMeta[key]
                    // Later/upper lobes overwrite deeper shades cleanly
                    if (existing == null || shadeIndex >= existing.baseShadeIndex) {
                        tempMeta[key] = RawCanopyPixel(
                            x = px,
                            y = py,
                            isOrangeFamily = isOrange,
                            baseShadeIndex = shadeIndex,
                            phase = phase,
                        )
                    }
                }
            }
        }

        for ((key, raw) in tempMeta) {
            val isPerimeter = !occupied.contains(packCoord(raw.x - 1, raw.y)) ||
                !occupied.contains(packCoord(raw.x + 1, raw.y)) ||
                !occupied.contains(packCoord(raw.x, raw.y - 1)) ||
                !occupied.contains(packCoord(raw.x, raw.y + 1))

            out[key] = CanopyPixelCell(
                x = raw.x,
                y = raw.y,
                isOrangeFamily = raw.isOrangeFamily,
                baseShadeIndex = raw.baseShadeIndex,
                isPerimeter = isPerimeter,
                phase = raw.phase,
                orangeRamp = orangeCanopyRamp,
                redRamp = redCanopyRamp,
            )
        }
    }

    private data class RawCanopyPixel(
        val x: Int,
        val y: Int,
        val isOrangeFamily: Boolean,
        val baseShadeIndex: Int,
        val phase: Float,
    )

    private fun packCoord(x: Int, y: Int): Long =
        (x.toLong() shl 32) or (y.toLong() and 0xFFFFFFFFL)

    private fun hashInt(x: Int, y: Int, seed: Int): Int {
        var h = x * 374761393 + y * 668265263 + seed * 1442695041
        h = (h xor (h ushr 13)) * 1274126177
        return h xor (h ushr 16)
    }

    private fun hashUnit(x: Int, y: Int, seed: Int): Float {
        val bits = hashInt(x, y, seed) and 0x7FFFFFFF
        return (bits % 10000) / 10000f
    }
}
