package com.specktest.chat.ui.chat

const val CONTEXT_NEAR_LIMIT_PERCENT = 80

fun contextProgress(usagePercent: Int): Float = usagePercent.coerceIn(0, 100) / 100f

fun isContextNearLimit(usagePercent: Int): Boolean = usagePercent >= CONTEXT_NEAR_LIMIT_PERCENT

fun contextCapsuleLabel(status: ContextStatus, usagePercent: Int): String = when (status) {
    ContextStatus.NORMAL -> "上下文 $usagePercent%"
    ContextStatus.COMPACTING -> "正在整理上下文…"
    ContextStatus.COMPACTED -> "上下文已压缩 · $usagePercent%"
}
