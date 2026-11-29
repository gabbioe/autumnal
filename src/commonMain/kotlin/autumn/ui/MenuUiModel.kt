package autumn.ui

import autumn.flyweight.LeafColorTone
import autumn.flyweight.LeafFlyweightFactory
import autumn.flyweight.LeafSizeTier
import autumn.flyweight.LeafVariant
import autumn.gfx.AutumnPalette
import kotlin.math.roundToInt
import kotlin.random.Random

const val MENU_BUTTON_LABEL: String = "Menu"
const val TASKS_HEADER_LABEL: String = "Tasks"
const val TASKS_HEADER_FONT_SIZE_SP: Int = 21
const val TASKS_HEADER_DRAWS_OWN_BACKGROUND: Boolean = false
const val BARK_BORDER_THICKNESS_CELLS: Int = 3
const val BARK_PIXEL_CELL_DP: Int = 3
const val TASKS_HEADER_BODY_MARGIN_CELLS: Int = 5
const val TASKS_OUTLINE_PATH_MARGIN_CELLS: Int = TASKS_HEADER_BODY_MARGIN_CELLS
const val TASKS_SCATTERED_LEAF_MAX_DISTANCE_CELLS: Int = 5
const val LEAF_PIXEL_CELL_DP: Int = 3
const val MENU_ANIMATION_DURATION_MS: Int = 220
const val MENU_PANEL_WIDTH_FRACTION: Float = 0.87f
const val MENU_PANEL_HEIGHT_FRACTION: Float = 0.84f
const val SHOW_TOP_RIGHT_STATS_WINDOW: Boolean = false

/**
 * Depth layers for the Tasks header leaf arrangement:
 * - [INNER]: bottommost innermost core fill behind the label
 * - [MIDDLE]: intermediate ring layered over the inner core
 * - [OUTER]: topmost bright outer leaf ring forming the header edge
 * - [SCATTERED]: 3–5 detached perimeter leaves outside the header body
 */
enum class TasksLeafLayer(
    val zOrder: Int,
    val brightnessScale: Float,
) {
    INNER(zOrder = 0, brightnessScale = 0.48f),
    MIDDLE(zOrder = 1, brightnessScale = 0.74f),
    OUTER(zOrder = 2, brightnessScale = 1.00f),
    SCATTERED(zOrder = 3, brightnessScale = 0.96f),
}

/**
 * Immutable 2D UI bounding box in logical density-independent coordinates.
 */
data class UiRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
}

/**
 * Computed upper-left Menu button, centered Menu UI screen, and inner Tasks header bounds.
 */
data class MenuLayoutMetrics(
    val buttonBounds: UiRect,
    val panelBounds: UiRect,
    val tasksHeaderBounds: UiRect,
)

/**
 * Placement descriptor for a single Flyweight leaf sprite positioned in a Tasks header layer.
 */
data class TasksOutlineLeafPlacement(
    val centerX: Int,
    val centerY: Int,
    val variant: LeafVariant,
    val colorTone: LeafColorTone,
    val rotationStep: Int,
    val sizeTier: LeafSizeTier = LeafSizeTier.LARGE,
    val offsetX: Int = 0,
    val offsetY: Int = 0,
    val layer: TasksLeafLayer = TasksLeafLayer.OUTER,
)

/**
 * Animated transform driving the Menu UI screen as it emerges from the Menu button
 * (`progress = 0f`) and expands smoothly to its centered screen bounds (`progress = 1f`).
 */
data class MenuPopupTransform(
    val centerX: Float,
    val centerY: Float,
    val translationX: Float,
    val translationY: Float,
    val scaleX: Float,
    val scaleY: Float,
    val alpha: Float,
)

/**
 * State controller tracking open/closed visibility of the central Menu UI screen
 * and gating background forest wind-gust interactions while open.
 */
class MenuUiController(initialOpen: Boolean = false) {
    var isOpen: Boolean = initialOpen
        private set

    val isForestGustInputEnabled: Boolean
        get() = !isOpen

    /** Returns true only when the Menu screen is closed and fully dismissed. */
    fun shouldAllowForestGust(menuProgress: Float): Boolean =
        !isOpen && menuProgress <= 0.001f

    /** Toggles the Menu UI screen and returns the updated visibility state. */
    fun onMenuButtonClick(): Boolean {
        isOpen = !isOpen
        return isOpen
    }
}

/**
 * Computes non-overlapping, padded upper-left Menu button, centered 1.5x enlarged Menu screen,
 * and inner upper-left Tasks header bounds for a viewport of size ([viewportWidth], [viewportHeight]).
 */
fun computeMenuLayoutMetrics(
    viewportWidth: Float,
    viewportHeight: Float,
): MenuLayoutMetrics {
    val safeWidth = viewportWidth.coerceAtLeast(320f)
    val safeHeight = viewportHeight.coerceAtLeast(240f)

    val buttonLeft = 16f
    val buttonTop = 16f
    val buttonWidth = 96f
    val buttonHeight = 45f
    val buttonBounds = UiRect(
        left = buttonLeft,
        top = buttonTop,
        right = buttonLeft + buttonWidth,
        bottom = buttonTop + buttonHeight,
    )

    val minTopClearance = buttonBounds.bottom + 14f
    val maxPanelHeight = (safeHeight - minTopClearance - 16f).coerceAtLeast(120f)
    val maxPanelWidth = (safeWidth - 48f).coerceAtLeast(200f)

    val panelWidth = minOf(safeWidth * MENU_PANEL_WIDTH_FRACTION, maxPanelWidth).coerceAtLeast(180f)
    val panelHeight = minOf(safeHeight * MENU_PANEL_HEIGHT_FRACTION, maxPanelHeight).coerceAtLeast(120f)

    val panelLeft = (safeWidth - panelWidth) * 0.5f
    val centeredTop = (safeHeight - panelHeight) * 0.5f
    val maxTop = (safeHeight - panelHeight - 16f).coerceAtLeast(minTopClearance)
    val panelTop = centeredTop.coerceIn(minTopClearance, maxTop)

    val panelBounds = UiRect(
        left = panelLeft,
        top = panelTop,
        right = panelLeft + panelWidth,
        bottom = panelTop + panelHeight,
    )

    // Enlarged 1.5x (162x72dp) in the Menu screen's inner upper-left corner with 16dp wall spacing
    val tasksHeaderBounds = UiRect(
        left = 16f,
        top = 16f,
        right = 178f,
        bottom = 88f,
    )

    return MenuLayoutMetrics(
        buttonBounds = buttonBounds,
        panelBounds = panelBounds,
        tasksHeaderBounds = tasksHeaderBounds,
    )
}

/**
 * Interpolates the animated center, translation delta relative to [MenuLayoutMetrics.panelBounds],
 * non-uniform scale, and opacity for animation [progress] in `[0f, 1f]`.
 */
fun computeMenuPopupTransform(
    metrics: MenuLayoutMetrics,
    progress: Float,
): MenuPopupTransform {
    val t = progress.coerceIn(0f, 1f)
    val button = metrics.buttonBounds
    val panel = metrics.panelBounds

    val startScaleX = (button.width / panel.width.coerceAtLeast(1f)).coerceIn(0.05f, 1f)
    val startScaleY = (button.height / panel.height.coerceAtLeast(1f)).coerceIn(0.05f, 1f)

    val centerX = button.centerX + (panel.centerX - button.centerX) * t
    val centerY = button.centerY + (panel.centerY - button.centerY) * t
    val translationX = centerX - panel.centerX
    val translationY = centerY - panel.centerY
    val scaleX = startScaleX + (1f - startScaleX) * t
    val scaleY = startScaleY + (1f - startScaleY) * t
    val alpha = (t * 1.6f).coerceIn(0f, 1f)

    return MenuPopupTransform(
        centerX = centerX,
        centerY = centerY,
        translationX = translationX,
        translationY = translationY,
        scaleX = scaleX,
        scaleY = scaleY,
        alpha = alpha,
    )
}

/**
 * Returns a pixel-art dark oak tree-bark ARGB color from [AutumnPalette.uiOakBarkRamp]
 * for border grid cell ([cellX], [cellY]) in a frame of ([totalColumns], [totalRows]) cells
 * with border thickness [borderCells], or `0` for interior and notched outer-corner cells.
 */
fun oakBarkBorderColorAt(
    cellX: Int,
    cellY: Int,
    totalColumns: Int,
    totalRows: Int,
    borderCells: Int = BARK_BORDER_THICKNESS_CELLS,
    seed: Int = 79,
): Int {
    if (cellX !in 0 until totalColumns || cellY !in 0 until totalRows || borderCells <= 0) {
        return 0
    }

    val insideHorizontally = cellX in borderCells until (totalColumns - borderCells)
    val insideVertically = cellY in borderCells until (totalRows - borderCells)
    if (insideHorizontally && insideVertically) {
        return 0
    }

    val isExtremeCorner = (cellX == 0 || cellX == totalColumns - 1) &&
        (cellY == 0 || cellY == totalRows - 1)
    if (isExtremeCorner) {
        return 0
    }

    val distOuterEdge = minOf(
        cellX,
        cellY,
        totalColumns - 1 - cellX,
        totalRows - 1 - cellY,
    )
    val onLitOuterRim = (cellY == 0 && cellX < totalColumns - 2) ||
        (cellX == 0 && cellY < totalRows - 2)
    val onShadowOuterRim = cellY == totalRows - 1 || cellX == totalColumns - 1

    var shade = when {
        onLitOuterRim -> 2.8f
        onShadowOuterRim -> 0.8f
        distOuterEdge == 1 -> 2.2f
        else -> 1.3f
    }

    val isVerticalSide = insideVertically && !insideHorizontally
    val grainCell = if (isVerticalSide) {
        ((cellX * 5 + ((cellY + (cellX and 1)) / 3) * 3 + seed * 7) and 0x7)
    } else {
        ((cellY * 5 + ((cellX + (cellY and 1)) / 3) * 3 + seed * 11) and 0x7)
    }

    when (grainCell) {
        0 -> shade -= 1.3f
        1 -> shade -= 0.7f
        4 -> shade += 0.9f
        5 -> shade += 1.4f
    }

    val knotHash = (cellX * 7 + cellY * 13 + seed) and 0x1F
    if (knotHash == 0) {
        shade = 0f
    } else if (knotHash == 1) {
        shade = 4f
    }

    val ramp = AutumnPalette.uiOakBarkRamp
    val index = shade.roundToInt().coerceIn(0, ramp.lastIndex)
    return ramp[index]
}

/**
 * Returns the integer cell bounds `[bodyLeft, bodyTop, bodyRight, bodyBottom]` of the
 * layered Tasks header body inside a ([totalColumns] x [totalRows]) pixel grid, leaving
 * outer margin [bodyMarginCells] for scattered perimeter leaves that remain inside the box.
 */
fun tasksHeaderBodyCellBounds(
    totalColumns: Int,
    totalRows: Int,
    bodyMarginCells: Int = TASKS_HEADER_BODY_MARGIN_CELLS,
): UiRect {
    val marginX = bodyMarginCells.coerceAtMost(((totalColumns - 6) / 2).coerceAtLeast(1))
    val marginY = bodyMarginCells.coerceAtMost(((totalRows - 6) / 2).coerceAtLeast(1))
    return UiRect(
        left = marginX.toFloat(),
        top = marginY.toFloat(),
        right = (totalColumns - 1 - marginX).toFloat(),
        bottom = (totalRows - 1 - marginY).toFloat(),
    )
}

/** Scales an ARGB color's RGB channels by [layer]'s brightness factor to keep depth layers distinct. */
fun scaleLeafLayerArgb(argb: Int, layer: TasksLeafLayer): Int {
    if (argb == 0 || layer.brightnessScale >= 0.999f) return argb
    val a = (argb ushr 24) and 0xFF
    val scale = layer.brightnessScale
    val r = (((argb ushr 16) and 0xFF) * scale).roundToInt().coerceIn(0, 255)
    val g = (((argb ushr 8) and 0xFF) * scale).roundToInt().coerceIn(0, 255)
    val b = ((argb and 0xFF) * scale).roundToInt().coerceIn(0, 255)
    return (a shl 24) or (r shl 16) or (g shl 8) or b
}

/**
 * Computes the vertical grid center along a smooth upward-curving parabolic underline arc
 * positioned beneath the `"Tasks"` header text so both ends curve upward.
 */
fun tasksUnderlineCurveCenterY(
    cellX: Int,
    totalColumns: Int,
    totalRows: Int,
    horizontalMarginCells: Int = TASKS_HEADER_BODY_MARGIN_CELLS,
): Int {
    val leftX = horizontalMarginCells.coerceIn(2, (totalColumns / 2 - 1).coerceAtLeast(2))
    val rightX = (totalColumns - 1 - leftX).coerceAtLeast(leftX + 1)
    val midX = (leftX + rightX) * 0.5f
    val halfSpan = ((rightX - leftX) * 0.5f).coerceAtLeast(1f)
    val u = ((cellX - midX) / halfSpan).coerceIn(-1f, 1f)

    val bottomCenterY = (totalRows - 4).coerceAtLeast(4)
    val endRiseCells = minOf(5, (totalRows / 3).coerceAtLeast(2))
    return (bottomCenterY - endRiseCells * (u * u))
        .roundToInt()
        .coerceIn(2, (totalRows - 3).coerceAtLeast(2))
}

/**
 * Generates overlapping Flyweight leaf sprite placements tracing an upward-curving underline
 * arc below the `"Tasks"` header label, using randomized 45-degree rotations and mixed
 * autumn orange and reddish-hue leaf tones.
 */
fun buildTasksOutlineLeaves(
    totalColumns: Int,
    totalRows: Int,
    pathMarginCells: Int = TASKS_HEADER_BODY_MARGIN_CELLS,
    seed: Int = 137,
): List<TasksOutlineLeafPlacement> {
    if (totalColumns < 12 || totalRows < 10) {
        return emptyList()
    }

    val leftX = pathMarginCells.coerceIn(2, (totalColumns / 2 - 1).coerceAtLeast(2))
    val rightX = (totalColumns - 1 - leftX).coerceAtLeast(leftX + 1)
    val rng = Random(seed)
    val placements = ArrayList<TasksOutlineLeafPlacement>()

    fun addLeaf(baseX: Int, offsetX: Int) {
        val cx = (baseX + offsetX).coerceIn(leftX, rightX)
        val cy = tasksUnderlineCurveCenterY(cx, totalColumns, totalRows, pathMarginCells)
        val variant = LeafVariant.entries[rng.nextInt(LeafVariant.entries.size)]
        val tone = LeafColorTone.selectTasksHeaderTone(rng.nextFloat(), rng.nextFloat())
        val rotationStep = rng.nextInt(LeafFlyweightFactory.ROTATION_STEPS)
        placements += TasksOutlineLeafPlacement(
            centerX = cx,
            centerY = cy,
            variant = variant,
            colorTone = tone,
            rotationStep = rotationStep,
            sizeTier = LeafSizeTier.LARGE,
            offsetX = cx - baseX,
            offsetY = 0,
            layer = TasksLeafLayer.OUTER,
        )
    }

    var x = leftX
    while (x <= rightX) {
        val jitter = if (x == leftX) 0 else rng.nextInt(3) - 1
        addLeaf(x, jitter)
        x += 2
    }
    if (placements.lastOrNull()?.centerX != rightX) {
        addLeaf(rightX, 0)
    }

    return placements
}

/**
 * Pre-renders the curved leaf underline for the ([totalColumns] x [totalRows]) Tasks header
 * into a flat grid buffer while leaving the area behind the `"Tasks"` text transparent.
 */
fun rasterizeTasksLeafBorderGrid(
    totalColumns: Int,
    totalRows: Int,
    flyweightFactory: LeafFlyweightFactory,
    pathMarginCells: Int = TASKS_HEADER_BODY_MARGIN_CELLS,
    seed: Int = 137,
    placements: List<TasksOutlineLeafPlacement> = buildTasksOutlineLeaves(
        totalColumns = totalColumns,
        totalRows = totalRows,
        pathMarginCells = pathMarginCells,
        seed = seed,
    ),
): IntArray {
    val grid = IntArray(totalColumns * totalRows)
    if (totalColumns <= 0 || totalRows <= 0) return grid

    for (placement in placements) {
        val sprite = flyweightFactory.getSprite(
            variant = placement.variant,
            colorTone = placement.colorTone,
            rotationStep = placement.rotationStep,
            sizeTier = placement.sizeTier,
        )
        for (ly in 0 until sprite.height) {
            val gy = placement.centerY - 2 + ly
            if (gy !in 0 until totalRows) continue
            val rowOffset = gy * totalColumns
            for (lx in 0 until sprite.width) {
                val gx = placement.centerX - 2 + lx
                if (gx !in 0 until totalColumns) continue
                val pixel = sprite.pixelAt(lx, ly)
                if (pixel != 0) {
                    grid[rowOffset + gx] = pixel
                }
            }
        }
    }
    return grid
}

/**
 * Returns the rasterized ARGB pixel at ([cellX], [cellY]) for the Tasks header's multi-layered
 * circular leaf background and scattered perimeter leaves, or `0` where transparent.
 */
fun leafSpriteBorderColorAt(
    cellX: Int,
    cellY: Int,
    totalColumns: Int,
    totalRows: Int,
    flyweightFactory: LeafFlyweightFactory,
    pathMarginCells: Int = TASKS_HEADER_BODY_MARGIN_CELLS,
    seed: Int = 137,
    placements: List<TasksOutlineLeafPlacement> = buildTasksOutlineLeaves(
        totalColumns = totalColumns,
        totalRows = totalRows,
        pathMarginCells = pathMarginCells,
        seed = seed,
    ),
): Int {
    if (cellX !in 0 until totalColumns || cellY !in 0 until totalRows) {
        return 0
    }
    val grid = rasterizeTasksLeafBorderGrid(
        totalColumns = totalColumns,
        totalRows = totalRows,
        flyweightFactory = flyweightFactory,
        pathMarginCells = pathMarginCells,
        seed = seed,
        placements = placements,
    )
    return grid[cellY * totalColumns + cellX]
}
