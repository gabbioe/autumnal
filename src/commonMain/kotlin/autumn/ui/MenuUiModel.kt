package autumn.ui

import autumn.gfx.AutumnPalette
import kotlin.math.roundToInt

const val MENU_BUTTON_LABEL: String = "Menu"
const val BARK_BORDER_THICKNESS_CELLS: Int = 3
const val BARK_PIXEL_CELL_DP: Int = 3
const val MENU_ANIMATION_DURATION_MS: Int = 220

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
 * Computed upper-left Menu button and centered Menu UI screen bounds inside a viewport.
 */
data class MenuLayoutMetrics(
    val buttonBounds: UiRect,
    val panelBounds: UiRect,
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
 * State controller tracking open/closed visibility of the central Menu UI screen.
 */
class MenuUiController(initialOpen: Boolean = false) {
    var isOpen: Boolean = initialOpen
        private set

    /** Toggles the Menu UI screen and returns the updated visibility state. */
    fun onMenuButtonClick(): Boolean {
        isOpen = !isOpen
        return isOpen
    }
}

/**
 * Computes non-overlapping, padded upper-left Menu button and centered Menu screen bounds
 * for a viewport of size ([viewportWidth], [viewportHeight]).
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

    val minTopClearance = buttonBounds.bottom + 18f
    val maxCenteredHeight = (safeHeight - 2f * minTopClearance).coerceAtLeast(120f)
    val maxCenteredWidth = (safeWidth - 80f).coerceAtLeast(200f)

    val panelWidth = minOf(safeWidth * 0.58f, maxCenteredWidth).coerceAtLeast(180f)
    val panelHeight = minOf(safeHeight * 0.56f, maxCenteredHeight).coerceAtLeast(120f)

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
    return MenuLayoutMetrics(
        buttonBounds = buttonBounds,
        panelBounds = panelBounds,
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
