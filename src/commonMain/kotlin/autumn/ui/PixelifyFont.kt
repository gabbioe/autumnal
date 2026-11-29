package autumn.ui

import androidx.compose.ui.text.font.FontFamily

const val PIXELIFY_SANS_RESOURCE_PATH: String = "fonts/PixelifySans.ttf"

/**
 * Loads Google's Pixelify Sans font family bundled with the application.
 */
expect fun pixelifySansFontFamily(): FontFamily

/**
 * Verifies that the bundled Pixelify Sans font asset is present and valid.
 */
expect fun isPixelifySansFontBundled(): Boolean
