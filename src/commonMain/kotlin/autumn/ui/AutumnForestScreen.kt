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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import autumn.gfx.AutumnPalette
import autumn.gfx.PixelBuffer
import autumn.simulation.ForestSimulation
import autumn.simulation.SimulationStats
import kotlinx.coroutines.isActive
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Platform-agnostic root Compose entry point hosting the autumnal pixel-art simulation.
 */
@Composable
fun AutumnForestApp() {
    MaterialTheme {
        AutumnForestScreen()
    }
}

/**
 * Interactive Compose canvas rendering the 240x135 virtual pixel framebuffer with
 * nearest-neighbor scanline batching and pointer-driven wind/rustle gusts.
 */
@Composable
fun AutumnForestScreen() {
    val simulation = remember { ForestSimulation() }
    val pixelBuffer = remember { PixelBuffer() }
    var frameTick by remember { mutableLongStateOf(0L) }
    var stats by remember { mutableStateOf(simulation.stats()) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var showOverlay by remember { mutableStateOf(true) }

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
                stats = simulation.stats()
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

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(AutumnPalette.GROUND_LOAM_DARK))
            .onSizeChanged { canvasSize = it }
            .pointerInput(simulation) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    toLogicalPoint(down.position, canvasSize)?.let { (lx, ly) ->
                        simulation.triggerGustAt(lx, ly)
                    }

                    var lastTriggerPos = down.position
                    var lastPos = down.position
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        if (!change.pressed) break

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
                    ) {
                        // Consume clicks inside the Menu screen so background gusts do not fire through it
                    },
            ) {}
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
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.align(Alignment.Center),
            )
        }

        DiagnosticsOverlay(
            stats = stats,
            expanded = showOverlay,
            onToggle = { showOverlay = !showOverlay },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp),
        )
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
    val borderThickness = cellSize * borderCells
    Box(modifier = modifier) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val cellPx = cellSize.toPx().coerceAtLeast(1f)
            val cols = (size.width / cellPx).roundToInt().coerceAtLeast(borderCells * 2 + 1)
            val rows = (size.height / cellPx).roundToInt().coerceAtLeast(borderCells * 2 + 1)
            val stepX = size.width / cols
            val stepY = size.height / rows

            val innerLeft = (borderCells * stepX).roundToInt().toFloat()
            val innerTop = (borderCells * stepY).roundToInt().toFloat()
            val innerRight = ((cols - borderCells) * stepX).roundToInt().toFloat()
            val innerBottom = ((rows - borderCells) * stepY).roundToInt().toFloat()

            drawRect(
                color = Color(AutumnPalette.UI_MENU_BROWN_FILL),
                topLeft = Offset(innerLeft, innerTop),
                size = Size(
                    width = (innerRight - innerLeft).coerceAtLeast(0f),
                    height = (innerBottom - innerTop).coerceAtLeast(0f),
                ),
            )

            for (row in 0 until rows) {
                val y0 = (row * stepY).roundToInt().toFloat()
                val y1 = ((row + 1) * stepY).roundToInt().toFloat()
                val cellHeight = (y1 - y0).coerceAtLeast(1f)
                for (col in 0 until cols) {
                    val argb = oakBarkBorderColorAt(
                        cellX = col,
                        cellY = row,
                        totalColumns = cols,
                        totalRows = rows,
                        borderCells = borderCells,
                        seed = seed,
                    )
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
                .padding(borderThickness),
            content = content,
        )
    }
}

@Composable
private fun DiagnosticsOverlay(
    stats: SimulationStats,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = Color(0xAA241712),
        shape = RoundedCornerShape(6.dp),
        modifier = modifier.clickable(onClick = onToggle),
    ) {
        if (!expanded) {
            Text(
                text = "Info",
                color = Color(0xFFEBD2B7),
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        } else {
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                val normalizedMinute = ((stats.minuteOfDay % 1440) + 1440) % 1440
                val hh = (normalizedMinute / 60).toString().padStart(2, '0')
                val mm = (normalizedMinute % 60).toString().padStart(2, '0')
                Text(
                    text = "${PixelBuffer.VIRTUAL_WIDTH}x${PixelBuffer.VIRTUAL_HEIGHT} Pixel Grid | Click/Drag: Wind Gust",
                    color = Color(0xFFF6C58D),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    text = "Time: ${stats.timeOfDay} ($hh:$mm)",
                    color = Color(0xFFF6C58D),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    text = "Leaves: ${stats.fallingLeafCount} falling, ${stats.landedLeafCount} on ground (20s TTL)",
                    color = Color(0xFFEBD2B7),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    text = "Flyweights: ${stats.cachedFlyweights} shared sprites (${stats.flyweightCacheHits}/${stats.totalSpriteLookups} hits)",
                    color = Color(0xFFD9A778),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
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
