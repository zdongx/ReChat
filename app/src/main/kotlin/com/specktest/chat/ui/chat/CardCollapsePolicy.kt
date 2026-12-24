package com.specktest.chat.ui.chat

/**
 * Shared default-collapse rules for task-plan and tool/result cards.
 * Cards start collapsed, only user interaction toggles them, and content/state
 * updates never expand or collapse a card automatically.
 */
object CardCollapsePolicy {
    const val DEFAULT_EXPANDED: Boolean = false

    fun toggled(current: Boolean): Boolean = !current

    fun afterContentUpdate(current: Boolean): Boolean = current
}
