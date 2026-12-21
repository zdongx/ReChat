package com.specktest.chat.ui.chat

/**
 * Pure pacing controller for streaming typewriter reveal.
 *
 * Units are grapheme clusters. [advance] keeps a fractional accumulator so low base rates advance
 * smoothly at high frame rates; a growing backlog increases speed up to [maxUnitsPerSecond].
 * When [draining] is true (stream completed), the remaining backlog finishes within roughly
 * [drainWindowSeconds].
 */
class TypewriterReveal(
    val baseUnitsPerSecond: Double = DEFAULT_BASE_UNITS_PER_SECOND,
    val maxUnitsPerSecond: Double = DEFAULT_MAX_UNITS_PER_SECOND,
    val accelerationPerUnit: Double = DEFAULT_ACCELERATION_PER_UNIT,
    val drainWindowSeconds: Double = DEFAULT_DRAIN_WINDOW_SECONDS,
    val backlogDeadZoneUnits: Double = DEFAULT_BACKLOG_DEAD_ZONE_UNITS,
) {
    init {
        require(baseUnitsPerSecond > 0.0) { "baseUnitsPerSecond must be positive" }
        require(maxUnitsPerSecond >= baseUnitsPerSecond) {
            "maxUnitsPerSecond must not be below baseUnitsPerSecond"
        }
        require(accelerationPerUnit >= 0.0) { "accelerationPerUnit must not be negative" }
        require(drainWindowSeconds > 0.0) { "drainWindowSeconds must be positive" }
        require(backlogDeadZoneUnits >= 0.0) { "backlogDeadZoneUnits must not be negative" }
    }

    private var accumulatedUnits: Double = 0.0
    private var drainRate: Double = 0.0

    fun advance(
        displayedUnits: Int,
        targetUnits: Int,
        dtSeconds: Double,
        draining: Boolean = false,
    ): Int {
        if (targetUnits <= displayedUnits) return targetUnits
        if (dtSeconds <= 0.0) return displayedUnits

        val backlog = (targetUnits - displayedUnits).toDouble()
        val rate = if (draining) {
            if (drainRate == 0.0) {
                drainRate = maxOf(
                    baseUnitsPerSecond,
                    backlog / drainWindowSeconds * DRAIN_SAFETY_FACTOR,
                )
            }
            drainRate
        } else {
            val accelerationBacklog = (backlog - backlogDeadZoneUnits).coerceAtLeast(0.0)
            minOf(
                maxUnitsPerSecond,
                baseUnitsPerSecond + accelerationBacklog * accelerationPerUnit,
            )
        }
        accumulatedUnits += rate * dtSeconds
        val whole = accumulatedUnits.toInt()
        if (whole <= 0) return displayedUnits
        accumulatedUnits -= whole
        val next = displayedUnits + whole
        return if (next >= targetUnits) {
            accumulatedUnits = 0.0
            drainRate = 0.0
            targetUnits
        } else {
            next
        }
    }

    fun reset() {
        accumulatedUnits = 0.0
        drainRate = 0.0
    }

    companion object {
        const val DEFAULT_BASE_UNITS_PER_SECOND: Double = 15.0
        const val DEFAULT_MAX_UNITS_PER_SECOND: Double = 30.0
        const val DEFAULT_ACCELERATION_PER_UNIT: Double = 1.5
        const val DEFAULT_DRAIN_WINDOW_SECONDS: Double = 0.5
        const val DEFAULT_BACKLOG_DEAD_ZONE_UNITS: Double = 12.0
        private const val DRAIN_SAFETY_FACTOR: Double = 1.05
    }
}
