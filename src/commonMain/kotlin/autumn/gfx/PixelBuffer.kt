package autumn.gfx

/**
 * Platform-agnostic, low-resolution ARGB pixel framebuffer.
 *
 * Using an explicit virtual resolution of 240x135 ensures crisp pixel-art proportions
 * and avoids hyper-resolution rendering regardless of the host display density.
 */
class PixelBuffer(
    val width: Int = VIRTUAL_WIDTH,
    val height: Int = VIRTUAL_HEIGHT,
) {
    /** Packed 0xAARRGGBB pixel array in row-major order. */
    val pixels: IntArray = IntArray(width * height)

    /** Clears the entire framebuffer to [argb]. */
    fun clear(argb: Int) {
        pixels.fill(argb)
    }

    /**
     * Writes [argb] at ([x], [y]) if inside bounds and non-transparent (alpha != 0).
     */
    fun setPixel(x: Int, y: Int, argb: Int) {
        if (x !in 0 until width || y !in 0 until height) return
        if ((argb ushr 24) == 0) return
        pixels[y * width + x] = argb
    }

    /** Returns the packed ARGB value at ([x], [y]), or 0 if out of bounds. */
    fun getPixel(x: Int, y: Int): Int {
        if (x !in 0 until width || y !in 0 until height) return 0
        return pixels[y * width + x]
    }

    /** Fills an axis-aligned rectangle clipped to the buffer bounds. */
    fun fillRect(x: Int, y: Int, w: Int, h: Int, argb: Int) {
        if ((argb ushr 24) == 0) return
        val x0 = x.coerceAtLeast(0)
        val y0 = y.coerceAtLeast(0)
        val x1 = (x + w).coerceAtMost(width)
        val y1 = (y + h).coerceAtMost(height)
        for (py in y0 until y1) {
            val rowOffset = py * width
            for (px in x0 until x1) {
                pixels[rowOffset + px] = argb
            }
        }
    }

    /**
     * Blits an immutable sprite array centered at ([dstCenterX], [dstCenterY]),
     * skipping transparent pixels so sprites compose cleanly onto the pixel grid.
     */
    fun blitSprite(
        spritePixels: IntArray,
        spriteWidth: Int,
        spriteHeight: Int,
        dstCenterX: Int,
        dstCenterY: Int,
    ) {
        val originX = dstCenterX - spriteWidth / 2
        val originY = dstCenterY - spriteHeight / 2
        for (sy in 0 until spriteHeight) {
            val dy = originY + sy
            if (dy !in 0 until height) continue
            val srcRow = sy * spriteWidth
            val dstRow = dy * width
            for (sx in 0 until spriteWidth) {
                val argb = spritePixels[srcRow + sx]
                if ((argb ushr 24) == 0) continue
                val dx = originX + sx
                if (dx in 0 until width) {
                    pixels[dstRow + dx] = argb
                }
            }
        }
    }

    companion object {
        const val VIRTUAL_WIDTH: Int = 240
        const val VIRTUAL_HEIGHT: Int = 135
    }
}
