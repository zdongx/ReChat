package com.specktest.chat.ui.chat

object SuggestedPrompts {
    val defaults: List<String> = listOf(
        "帮我规划一次南京两日游",
        "用通俗的话解释什么是上下文窗口",
        "把这段英文翻译成自然的中文",
        "写一段 Kotlin 示例代码并解释",
    )
}

fun shouldShowWelcome(isLoaded: Boolean, messageCount: Int): Boolean =
    isLoaded && messageCount == 0
