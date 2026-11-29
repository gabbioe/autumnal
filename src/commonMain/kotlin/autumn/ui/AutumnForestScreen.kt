package autumn.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import autumn.flyweight.LeafFlyweightFactory
import autumn.gfx.AutumnPalette
import autumn.gfx.PixelBuffer
import autumn.simulation.ForestSimulation
import kotlinx.coroutines.isActive
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Platform-agnostic root Compose entry point hosting the autumnal pixel-art simulation.
 */
@Composable
fun AutumnForestApp() {
    val pixelifyFont = remember { pixelifySansFontFamily() }
    val baseTypography = MaterialTheme.typography
    val pixelifyTypography = remember(pixelifyFont, baseTypography) {
        baseTypography.copy(
            displayLarge = baseTypography.displayLarge.copy(fontFamily = pixelifyFont),
            displayMedium = baseTypography.displayMedium.copy(fontFamily = pixelifyFont),
            displaySmall = baseTypography.displaySmall.copy(fontFamily = pixelifyFont),
            headlineLarge = baseTypography.headlineLarge.copy(fontFamily = pixelifyFont),
            headlineMedium = baseTypography.headlineMedium.copy(fontFamily = pixelifyFont),
            headlineSmall = baseTypography.headlineSmall.copy(fontFamily = pixelifyFont),
            titleLarge = baseTypography.titleLarge.copy(fontFamily = pixelifyFont),
            titleMedium = baseTypography.titleMedium.copy(fontFamily = pixelifyFont),
            titleSmall = baseTypography.titleSmall.copy(fontFamily = pixelifyFont),
            bodyLarge = baseTypography.bodyLarge.copy(fontFamily = pixelifyFont),
            bodyMedium = baseTypography.bodyMedium.copy(fontFamily = pixelifyFont),
            bodySmall = baseTypography.bodySmall.copy(fontFamily = pixelifyFont),
            labelLarge = baseTypography.labelLarge.copy(fontFamily = pixelifyFont),
            labelMedium = baseTypography.labelMedium.copy(fontFamily = pixelifyFont),
            labelSmall = baseTypography.labelSmall.copy(fontFamily = pixelifyFont),
        )
    }

    MaterialTheme(typography = pixelifyTypography) {
        AutumnForestScreen(pixelifyFont = pixelifyFont)
    }
}

/**
 * Interactive Compose canvas rendering the 240x135 virtual pixel framebuffer with
 * nearest-neighbor scanline batching and pointer-driven wind/rustle gusts.
 */
@Composable
fun AutumnForestScreen(
    pixelifyFont: FontFamily = remember { pixelifySansFontFamily() },
) {
    val simulation = remember { ForestSimulation() }
    val pixelBuffer = remember { PixelBuffer() }
    var frameTick by remember { mutableLongStateOf(0L) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(simulation) {
        simulation.renderTo(pixelBuffer)
        frameTick++
        var lastFrameNanos = 0L
        while (isActive) {
            withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    val dt = ((frameNanos - lastFrameNanos) / 1_000_000_000.0).toFloat()
                        .coerceIn(0f, 0.05f)
                    simulation.update(dt)
                }
                lastFrameNanos = frameNanos
                simulation.renderTo(pixelBuffer)
                frameTick++
            }
        }
    }

    val menuController = remember { MenuUiController() }
    var isMenuOpen by remember { mutableStateOf(menuController.isOpen) }
    val menuProgress by animateFloatAsState(
        targetValue = if (isMenuOpen) 1f else 0f,
        animationSpec = tween(
            durationMillis = MENU_ANIMATION_DURATION_MS,
            easing = FastOutSlowInEasing,
        ),
    )
    val latestMenuProgress by rememberUpdatedState(menuProgress)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(AutumnPalette.GROUND_LOAM_DARK))
            .onSizeChanged { canvasSize = it }
            .pointerInput(simulation) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!menuController.shouldAllowForestGust(latestMenuProgress)) {
                        return@awaitEachGesture
                    }
                    toLogicalPoint(down.position, canvasSize)?.let { (lx, ly) ->
                        simulation.triggerGustAt(lx, ly)
                    }

                    var lastTriggerPos = down.position
                    var lastPos = down.position
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        if (!change.pressed) break
                        if (!menuController.shouldAllowForestGust(latestMenuProgress)) {
                            continue
                        }

                        val distSinceTrigger = hypot(
                            change.position.x - lastTriggerPos.x,
                            change.position.y - lastTriggerPos.y,
                        )
                        if (distSinceTrigger >= 14f) {
                            val dx = change.position.x - lastPos.x
                            toLogicalPoint(change.position, canvasSize)?.let { (lx, ly) ->
                                simulation.triggerGustAt(lx, ly, dragVx = dx * 0.45f)
                            }
                            lastTriggerPos = change.position
                        }
                        lastPos = change.position
                    }
                }
            },
    ) {
        val density = LocalDensity.current
        val menuMetrics = computeMenuLayoutMetrics(
            viewportWidth = maxWidth.value,
            viewportHeight = maxHeight.value,
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            // Observe frameTick inside DrawScope so each simulated frame triggers a crisp redraw
            @Suppress("UNUSED_VARIABLE")
            val tick = frameTick
            drawPixelBuffer(pixelBuffer)
        }

        if (menuProgress > 0.001f) {
            val popupTransform = computeMenuPopupTransform(menuMetrics, menuProgress)
            val txPx = with(density) { popupTransform.translationX.dp.toPx() }
            val tyPx = with(density) { popupTransform.translationY.dp.toPx() }
            val panelInteraction = remember { MutableInteractionSource() }

            OakBarkFramedBox(
                seed = 79,
                modifier = Modifier
                    .offset(
                        x = menuMetrics.panelBounds.left.dp,
                        y = menuMetrics.panelBounds.top.dp,
                    )
                    .size(
                        width = menuMetrics.panelBounds.width.dp,
                        height = menuMetrics.panelBounds.height.dp,
                    )
                    .graphicsLayer {
                        transformOrigin = TransformOrigin.Center
                        translationX = txPx
                        translationY = tyPx
                        scaleX = popupTransform.scaleX
                        scaleY = popupTransform.scaleY
                        alpha = popupTransform.alpha
                    }
                    .clickable(
                        interactionSource = panelInteraction,
                        indication = null,
                    ) {},
            ) {
                LeafSpriteFramedBox(
                    flyweightFactory = simulation.flyweightFactory,
                    seed = 137,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset(
                            x = menuMetrics.tasksHeaderBounds.left.dp,
                            y = menuMetrics.tasksHeaderBounds.top.dp,
                        )
                        .size(
                            width = menuMetrics.tasksHeaderBounds.width.dp,
                            height = menuMetrics.tasksHeaderBounds.height.dp,
                        ),
                ) {
                    Text(
                        text = TASKS_HEADER_LABEL,
                        color = Color(0xFFFFEBD2),
                        fontSize = TASKS_HEADER_FONT_SIZE_SP.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = pixelifyFont,
                        style = TextStyle(
                            shadow = Shadow(
                                color = Color(0xCC1A0D07),
                                offset = Offset(2f, 2f),
                                blurRadius = 0f,
                            ),
                        ),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 8.dp),
                    )
                }
            }
        }

        val buttonInteraction = remember { MutableInteractionSource() }
        OakBarkFramedBox(
            seed = 79,
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset(
                    x = menuMetrics.buttonBounds.left.dp,
                    y = menuMetrics.buttonBounds.top.dp,
                )
                .size(
                    width = menuMetrics.buttonBounds.width.dp,
                    height = menuMetrics.buttonBounds.height.dp,
                )
                .clickable(
                    interactionSource = buttonInteraction,
                    indication = null,
                ) {
                    isMenuOpen = menuController.onMenuButtonClick()
                },
        ) {
            Text(
                text = MENU_BUTTON_LABEL,
                color = Color(0xFFF3DEC4),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = pixelifyFont,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

/**
 * Semi-transparent warm brown UI container outlined with a crisp pixel-art dark oak tree bark frame.
 */
@Composable
private fun OakBarkFramedBox(
    modifier: Modifier = Modifier,
    seed: Int = 79,
    borderCells: Int = BARK_BORDER_THICKNESS_CELLS,
    cellSize: Dp = BARK_PIXEL_CELL_DP.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    PixelFramedBox(
        modifier = modifier,
        interiorMarginCells = borderCells,
        cellSize = cellSize,
        buildBorderGrid = { cols, rows ->
            IntArray(cols * rows) { idx ->
                val col = idx % cols
                val row = idx / cols
                oakBarkBorderColorAt(
                    cellX = col,
                    cellY = row,
                    totalColumns = cols,
                    totalRows = rows,
                    borderCells = borderCells,
                    seed = seed,
                )
            }
        },
        content = content,
    )
}

/**
 * Brown UI container sharing the Menu screen's background opacity, outlined along its edge
 * path by sparse, staggered Flyweight autumn leaf sprites.
 */
@Composable
private fun LeafSpriteFramedBox(
    flyweightFactory: LeafFlyweightFactory,
    modifier: Modifier = Modifier,
    seed: Int = 137,
    pathMarginCells: Int = TASKS_OUTLINE_PATH_MARGIN_CELLS,
    cellSize: Dp = LEAF_PIXEL_CELL_DP.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    PixelFramedBox(
        modifier = modifier,
        interiorMarginCells = pathMarginCells,
        cellSize = cellSize,
        drawInteriorFill = TASKS_HEADER_DRAWS_OWN_BACKGROUND,
        buildBorderGrid = { cols, rows ->
            rasterizeTasksLeafBorderGrid(
                totalColumns = cols,
                totalRows = rows,
                flyweightFactory = flyweightFactory,
                pathMarginCells = pathMarginCells,
                seed = seed,
            )
        },
        content = content,
    )
}

@Composable
private fun PixelFramedBox(
    modifier: Modifier,
    interiorMarginCells: Int,
    cellSize: Dp,
    drawInteriorFill: Boolean = true,
    buildBorderGrid: (cols: Int, rows: Int) -> IntArray,
    content: @Composable BoxScope.() -> Unit,
) {
    val interiorPadding = if (drawInteriorFill) cellSize * interiorMarginCells else 0.dp
    Box(modifier = modifier) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val cellPx = cellSize.toPx().coerceAtLeast(1f)
            val cols = (size.width / cellPx).roundToInt().coerceAtLeast(interiorMarginCells * 2 + 2)
            val rows = (size.height / cellPx).roundToInt().coerceAtLeast(interiorMarginCells * 2 + 2)
            val stepX = size.width / cols
            val stepY = size.height / rows

            if (drawInteriorFill) {
                val innerLeft = (interiorMarginCells * stepX).roundToInt().toFloat()
                val innerTop = (interiorMarginCells * stepY).roundToInt().toFloat()
                val innerRight = ((cols - interiorMarginCells) * stepX).roundToInt().toFloat()
                val innerBottom = ((rows - interiorMarginCells) * stepY).roundToInt().toFloat()

                drawRect(
                    color = Color(AutumnPalette.UI_MENU_BROWN_FILL),
                    topLeft = Offset(innerLeft, innerTop),
                    size = Size(
                        width = (innerRight - innerLeft).coerceAtLeast(0f),
                        height = (innerBottom - innerTop).coerceAtLeast(0f),
                    ),
                )
            }

            val borderGrid = buildBorderGrid(cols, rows)
            for (row in 0 until rows) {
                val y0 = (row * stepY).roundToInt().toFloat()
                val y1 = ((row + 1) * stepY).roundToInt().toFloat()
                val cellHeight = (y1 - y0).coerceAtLeast(1f)
                val rowOffset = row * cols
                for (col in 0 until cols) {
                    val argb = borderGrid[rowOffset + col]
                    if (argb != 0) {
                        val x0 = (col * stepX).roundToInt().toFloat()
                        val x1 = ((col + 1) * stepX).roundToInt().toFloat()
                        drawRect(
                            color = Color(argb),
                            topLeft = Offset(x0, y0),
                            size = Size((x1 - x0).coerceAtLeast(1f), cellHeight),
                        )
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(interiorPadding),
            content = content,
        )
    }
}

private fun toLogicalPoint(offset: Offset, size: IntSize): Pair<Float, Float>? {
    if (size.width <= 0 || size.height <= 0) return null
    val scaleX = size.width.toFloat() / PixelBuffer.VIRTUAL_WIDTH
    val scaleY = size.height.toFloat() / PixelBuffer.VIRTUAL_HEIGHT
    if (scaleX <= 0f || scaleY <= 0f) return null
    val lx = offset.x / scaleX
    val ly = offset.y / scaleY
    return lx to ly
}

/**
 * Draws [buffer] filling the entire viewport with horizontal run-length scanline batching
 * snapped to integer screen coordinates so scaled pixel blocks remain sharp with no side bars.
 */
private fun DrawScope.drawPixelBuffer(buffer: PixelBuffer) {
    val scaleX = size.width / buffer.width.toFloat()
    val scaleY = size.height / buffer.height.toFloat()
    if (scaleX <= 0f || scaleY <= 0f) return

    val pixels = buffer.pixels

    for (y in 0 until buffer.height) {
        val yTop = (y * scaleY).roundToInt().toFloat()
        val yBottom = ((y + 1) * scaleY).roundToInt().toFloat()
        val rowHeight = (yBottom - yTop).coerceAtLeast(1f)
        val rowOffset = y * buffer.width

        var x = 0
        while (x < buffer.width) {
            val argb = pixels[rowOffset + x]
            var runEnd = x + 1
            while (runEnd < buffer.width && pixels[rowOffset + runEnd] == argb) {
                runEnd++
            }
            val xLeft = (x * scaleX).roundToInt().toFloat()
            val xRight = (runEnd * scaleX).roundToInt().toFloat()
            drawRect(
                color = Color(argb),
                topLeft = Offset(xLeft, yTop),
                size = Size((xRight - xLeft).coerceAtLeast(1f), rowHeight),
            )
            x = runEnd
        }
    }
}
