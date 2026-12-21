package com.specktest.chat.ui.chat

/**
 * Pure numeric contract for the history drawer exit transition.
 *
 * progress: 1f = fully open (panel in place, scrim opaque)
 *           0f = fully closed (panel translated off screen to the left, scrim transparent)
 */
object DrawerExitTransition {
    const val DURATION_MILLIS: Int = 220

    fun panelTranslationFraction(progress: Float): Float {
        val normalized = normalize(progress)
        return -(1f - normalized)
    }

    fun scrimAlpha(progress: Float): Float = normalize(progress)

    fun shouldAnimate(animationsEnabled: Boolean): Boolean = animationsEnabled

    private fun normalize(progress: Float): Float =
        if (progress.isNaN()) 0f else progress.coerceIn(0f, 1f)
}
