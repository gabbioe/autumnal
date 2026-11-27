package autumn.time

import java.time.LocalTime

/**
 * JVM desktop implementation reading the system local wall-clock time.
 */
actual fun currentLocalMinuteOfDay(): Int {
    val now = LocalTime.now()
    return now.hour * 60 + now.minute
}
