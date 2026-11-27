package autumn.simulation

import autumn.gfx.AutumnPalette
import autumn.gfx.PixelBuffer
import kotlin.math.PI
import kotlin.math.sin

/**
 * A small pixel-art star in the night sky that gradually fades out and reappears
 * on its own independent cycle timer so stars flutter asynchronously.
 */
class SkyStar(
    val id: Int,
    val x: Int,
    val y: Int,
    val cyclePeriodSeconds: Float,
    var timerSeconds: Float,
    val hasCrossGlint: Boolean,
) {
    /** Advances this star's individual flutter timer modulo its cycle period. */
    fun update(deltaSeconds: Float) {
        if (deltaSeconds <= 0f || cyclePeriodSeconds <= 0f) return
        timerSeconds = (timerSeconds + deltaSeconds) % cyclePeriodSeconds
        if (timerSeconds < 0f) {
            timerSeconds += cyclePeriodSeconds
        }
    }

    /**
     * Maps the current phase of [timerSeconds] into 5 discrete brightness levels:
     * `0` (disappeared) and `1..4` corresponding to [AutumnPalette.starRamp].
     */
    fun brightnessStage(): Int {
        val phase = (timerSeconds / cyclePeriodSeconds) * (2f * PI.toFloat())
        val wave = 0.5f + 0.5f * sin(phase)
        return when {
            wave < 0.20f -> 0
            wave < 0.40f -> 1
            wave < 0.62f -> 2
            wave < 0.84f -> 3
            else -> 4
        }
    }

    /** Draws this star onto [buffer] when its current stage is visible (> 0). */
    fun renderTo(buffer: PixelBuffer) {
        val stage = brightnessStage()
        if (stage == 0) return

        buffer.setPixel(x, y, AutumnPalette.starRamp[stage - 1])
        if (stage == 4 && hasCrossGlint) {
            val glint = AutumnPalette.STAR_YELLOW_FAINT
            buffer.setPixel(x - 1, y, glint)
            buffer.setPixel(x + 1, y, glint)
            buffer.setPixel(x, y - 1, glint)
            buffer.setPixel(x, y + 1, glint)
        }
    }
}
