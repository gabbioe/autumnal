package autumn.time

/**
 * Four coarse phases of the local day controlling sky gradients, sun visibility/placement,
 * and night star rendering.
 */
enum class TimeOfDay {
    MORNING,
    DAY,
    EVENING,
    NIGHT,
    ;

    companion object {
        private const val MINUTES_PER_DAY = 1440

        /**
         * Maps minutes since local midnight (normalized modulo 1440) into [TimeOfDay]:
         * - Morning: 05:00–09:59
         * - Day: 10:00–16:59
         * - Evening: 17:00–19:59
         * - Night: 20:00–04:59
         */
        fun fromMinuteOfDay(minuteOfDay: Int): TimeOfDay {
            val normalized = ((minuteOfDay % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
            return when {
                normalized < 5 * 60 -> NIGHT
                normalized < 10 * 60 -> MORNING
                normalized < 17 * 60 -> DAY
                normalized < 20 * 60 -> EVENING
                else -> NIGHT
            }
        }
    }
}
