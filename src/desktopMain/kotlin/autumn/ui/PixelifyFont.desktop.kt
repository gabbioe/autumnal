package autumn.ui

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font

actual fun pixelifySansFontFamily(): FontFamily = FontFamily(
    Font(resource = PIXELIFY_SANS_RESOURCE_PATH, weight = FontWeight.Normal),
    Font(resource = PIXELIFY_SANS_RESOURCE_PATH, weight = FontWeight.Medium),
    Font(resource = PIXELIFY_SANS_RESOURCE_PATH, weight = FontWeight.SemiBold),
    Font(resource = PIXELIFY_SANS_RESOURCE_PATH, weight = FontWeight.Bold),
)

actual fun isPixelifySansFontBundled(): Boolean {
    val stream = Thread.currentThread().contextClassLoader
        ?.getResourceAsStream(PIXELIFY_SANS_RESOURCE_PATH)
        ?: object {}.javaClass.classLoader?.getResourceAsStream(PIXELIFY_SANS_RESOURCE_PATH)
        ?: return false

    val bytes = stream.use { it.readBytes() }
    if (bytes.size <= 10_000) return false
    return containsAsciiOrUtf16Be(bytes, "Pixelify")
}

private fun containsAsciiOrUtf16Be(haystack: ByteArray, needle: String): Boolean {
    val ascii = needle.encodeToByteArray()
    val utf16Be = ByteArray(ascii.size * 2) { idx ->
        if (idx % 2 == 0) 0 else ascii[idx / 2]
    }
    return containsSubarray(haystack, ascii) || containsSubarray(haystack, utf16Be)
}

private fun containsSubarray(haystack: ByteArray, needle: ByteArray): Boolean {
    if (needle.isEmpty() || haystack.size < needle.size) return false
    outer@ for (start in 0..(haystack.size - needle.size)) {
        for (i in needle.indices) {
            if (haystack[start + i] != needle[i]) continue@outer
        }
        return true
    }
    return false
}
