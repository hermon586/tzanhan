package io.github.colonelpanic8.freefall.control

/** Only interaction boundaries are observed. Some devices do not deliver them. */
internal class MainScreenTouch(
    private val bootMillis: Long,
) {
    @Volatile private var resumeAt = 0L

    fun started(now: Long) {
        // Don't leave input disabled forever if Android omits the matching end.
        resumeAt = now + 10_000L
    }

    fun ended(now: Long) {
        resumeAt = now + 500L
    }

    /** Frame timestamps use elapsed time, while Skydive compares epoch milliseconds. */
    fun visibleSince(
        sharedSince: Long,
        frameStarted: Long,
    ): Long? {
        val floor = resumeAt
        if (floor == 0L) return sharedSince
        if (frameStarted < floor) return null
        return maxOf(sharedSince, bootMillis + floor)
    }
}
