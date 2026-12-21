package com.specktest.chat.ui.chat

/**
 * Decides whether the message list should follow newly streamed content.
 *
 * User scrolling away from the bottom pauses following; returning to the bottom, loading a
 * session or sending a new message resumes it. Programmatic scrolls and content growth never
 * change the followed state by themselves.
 */
class AutoFollowPolicy(initiallyFollowing: Boolean = true) {
    var following: Boolean = initiallyFollowing
        private set

    fun onSessionLoaded() {
        following = true
    }

    fun onNewMessageSent() {
        following = true
    }

    fun onUserScrolled(atBottom: Boolean) {
        following = atBottom
    }

    fun onProgrammaticScroll() = Unit

    fun onContentGrew(): Boolean = following

    fun reset() {
        following = true
    }
}

fun isNearBottom(distanceToBottomPx: Float, thresholdPx: Float): Boolean =
    distanceToBottomPx <= thresholdPx
