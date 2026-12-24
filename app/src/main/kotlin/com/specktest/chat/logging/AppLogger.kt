package com.specktest.chat.logging

import android.util.Log

interface AppLogger {
    fun event(name: String, fields: Map<String, Any?> = emptyMap())
    fun error(name: String, throwable: Throwable? = null, fields: Map<String, Any?> = emptyMap())
}

object RedactingLogger {
    private val allowedKeys = setOf(
        "conversationId",
        "messageId",
        "status",
        "code",
        "durationMs",
        "errorType",
        "source",
        "messageCount",
        "coveredCount",
        "chunkCount",
        "usagePercent",
        "fallback",
        "phase",
        "updateCount",
        "toolName",
        "stepCount",
        "planId",
        "taskId",
    )

    fun format(name: String, fields: Map<String, Any?> = emptyMap()): String {
        val safeFields = fields.entries
            .filter { it.key in allowedKeys && it.value != null }
            .joinToString(" ") { "${it.key}=${it.value}" }
        return if (safeFields.isEmpty()) "event=$name" else "event=$name $safeFields"
    }
}

object AndroidAppLogger : AppLogger {
    private const val TAG = "SpeckTest"

    override fun event(name: String, fields: Map<String, Any?>) {
        Log.i(TAG, RedactingLogger.format(name, fields))
    }

    override fun error(name: String, throwable: Throwable?, fields: Map<String, Any?>) {
        Log.e(TAG, RedactingLogger.format(name, fields), throwable)
    }
}
