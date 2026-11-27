package autumn.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontFamily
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

    Box(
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
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Observe frameTick inside DrawScope so each simulated frame triggers a crisp redraw
            @Suppress("UNUSED_VARIABLE")
            val tick = frameTick
            drawPixelBuffer(pixelBuffer)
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
    val scale = minOf(
        size.width.toFloat() / PixelBuffer.VIRTUAL_WIDTH,
        size.height.toFloat() / PixelBuffer.VIRTUAL_HEIGHT,
    )
    if (scale <= 0f) return null
    val originX = (size.width - PixelBuffer.VIRTUAL_WIDTH * scale) * 0.5f
    val originY = (size.height - PixelBuffer.VIRTUAL_HEIGHT * scale) * 0.5f
    val lx = (offset.x - originX) / scale
    val ly = (offset.y - originY) / scale
    return lx to ly
}

/**
 * Draws [buffer] using horizontal run-length scanline batching snapped to integer screen
 * coordinates so scaled pixel blocks remain sharp with zero subpixel seams.
 */
private fun DrawScope.drawPixelBuffer(buffer: PixelBuffer) {
    val scale = minOf(
        size.width / buffer.width.toFloat(),
        size.height / buffer.height.toFloat(),
    )
    if (scale <= 0f) return

    val originX = (size.width - buffer.width * scale) * 0.5f
    val originY = (size.height - buffer.height * scale) * 0.5f
    val pixels = buffer.pixels

    for (y in 0 until buffer.height) {
        val yTop = originY + (y * scale).roundToInt().toFloat()
        val yBottom = originY + ((y + 1) * scale).roundToInt().toFloat()
        val rowHeight = (yBottom - yTop).coerceAtLeast(1f)
        val rowOffset = y * buffer.width

        var x = 0
        while (x < buffer.width) {
            val argb = pixels[rowOffset + x]
            var runEnd = x + 1
            while (runEnd < buffer.width && pixels[rowOffset + runEnd] == argb) {
                runEnd++
            }
            val xLeft = originX + (x * scale).roundToInt().toFloat()
            val xRight = originX + (runEnd * scale).roundToInt().toFloat()
            drawRect(
                color = Color(argb),
                topLeft = Offset(xLeft, yTop),
                size = Size((xRight - xLeft).coerceAtLeast(1f), rowHeight),
            )
            x = runEnd
        }
    }
}
