package com.specktest.chat.domain.tools

class ToolCallAccumulator {
    private data class MutableCall(
        var id: String? = null,
        var name: String? = null,
        val arguments: StringBuilder = StringBuilder(),
    )

    private val calls = sortedMapOf<Int, MutableCall>()

    fun onDelta(
        index: Int,
        id: String? = null,
        name: String? = null,
        argumentsDelta: String? = null,
    ) {
        val entry = calls.getOrPut(index) { MutableCall() }
        if (!id.isNullOrBlank()) entry.id = id
        if (!name.isNullOrBlank()) entry.name = name
        if (!argumentsDelta.isNullOrEmpty()) entry.arguments.append(argumentsDelta)
    }

    fun hasCallFragments(): Boolean = calls.isNotEmpty()

    fun finish(): List<ToolCall> =
        calls.entries.mapNotNull { (_, entry) ->
            val id = entry.id?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val name = entry.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            ToolCall(id = id, name = name, argumentsJson = entry.arguments.toString())
        }

    fun reset() {
        calls.clear()
    }
}
