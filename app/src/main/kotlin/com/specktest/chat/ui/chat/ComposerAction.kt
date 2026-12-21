package com.specktest.chat.ui.chat

enum class ComposerAction {
    SEND_DISABLED,
    SEND,
    STOP,
}

fun composerAction(state: ChatUiState): ComposerAction = when {
    state.isGenerating || state.isCompacting -> ComposerAction.STOP
    state.canSend -> ComposerAction.SEND
    else -> ComposerAction.SEND_DISABLED
}
