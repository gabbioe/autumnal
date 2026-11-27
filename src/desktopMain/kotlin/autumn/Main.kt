package autumn

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import autumn.ui.AutumnForestApp

/**
 * Desktop JVM entry point launching an integer-scaled (4x of 240x135) pixel-art window.
 */
fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "Autumn Forest — Pixel Art Simulation",
        state = rememberWindowState(width = 960.dp, height = 540.dp),
    ) {
        AutumnForestApp()
    }
}
