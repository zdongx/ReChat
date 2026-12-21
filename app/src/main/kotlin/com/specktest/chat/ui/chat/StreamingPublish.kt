package com.specktest.chat.ui.chat

enum class StreamingDeadlineDecision {
    PUBLISH_TRAILING,
    CLOSE_WINDOW,
}

/**
 * Pure streaming UI publish window.
 *
 * Leading edge: the first chunk after an idle window publishes immediately and opens a window.
 * Trailing edge: while the window is active, chunks only mark it dirty; each window deadline
 * publishes the latest accumulated content at most once, keeping the window open for continuous
 * streams and closing it after an idle deadline.
 */
class StreamingPublishWindow(
    val intervalMs: Long = DEFAULT_INTERVAL_MS,
) {
    init {
        require(intervalMs > 0) { "intervalMs must be positive" }
    }

    private var windowActive: Boolean = false
    private var dirty: Boolean = false

    val isWindowActive: Boolean
        get() = windowActive

    val hasPendingContent: Boolean
        get() = dirty

    /** Returns true when the chunk must be published immediately (leading edge). */
    fun onChunk(): Boolean {
        if (!windowActive) {
            windowActive = true
            dirty = false
            return true
        }
        dirty = true
        return false
    }

    /** Called when the active window expires. */
    fun onWindowDeadline(): StreamingDeadlineDecision {
        if (!windowActive) return StreamingDeadlineDecision.CLOSE_WINDOW
        if (!dirty) {
            windowActive = false
            return StreamingDeadlineDecision.CLOSE_WINDOW
        }
        dirty = false
        return StreamingDeadlineDecision.PUBLISH_TRAILING
    }

    fun reset() {
        windowActive = false
        dirty = false
    }

    companion object {
        const val DEFAULT_INTERVAL_MS: Long = 50L
    }
}
