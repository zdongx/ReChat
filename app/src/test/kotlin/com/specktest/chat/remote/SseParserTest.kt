package com.specktest.chat.remote

import com.specktest.chat.data.remote.SseParseException
import com.specktest.chat.data.remote.SseParser
import com.specktest.chat.data.remote.SsePayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SseParserTest {

    @Test
    fun `single data line is emitted when event ends with blank line`() {
        val parser = SseParser()
        assertTrue(parser.onLine("data: {\"choices\":[{\"delta\":{\"content\":\"你\"}}]}").isEmpty())
        val payloads = parser.onLine("")
        assertEquals(listOf(SsePayload.Content("你")), payloads)
    }

    @Test
    fun `carriage return and multiple events preserve order`() {
        val parser = SseParser()
        val collected = mutableListOf<SsePayload>()
        collected += parser.onLine("data: {\"choices\":[{\"delta\":{\"content\":\"A\"}}]}\r")
        collected += parser.onLine("\r")
        collected += parser.onLine("data: {\"choices\":[{\"delta\":{\"content\":\"B\"}}]}")
        collected += parser.onLine("")
        assertEquals(
            listOf(SsePayload.Content("A"), SsePayload.Content("B")),
            collected,
        )
    }

    @Test
    fun `comments event id and retry fields are ignored`() {
        val parser = SseParser()
        val collected = mutableListOf<SsePayload>()
        collected += parser.onLine(": keep-alive")
        collected += parser.onLine("event: message")
        collected += parser.onLine("id: 42")
        collected += parser.onLine("retry: 1000")
        collected += parser.onLine("data: {\"choices\":[{\"delta\":{\"content\":\"hi\"}}]}")
        collected += parser.onLine("")
        assertEquals(listOf(SsePayload.Content("hi")), collected)
    }

    @Test
    fun `valid multi line data is decoded as one event`() {
        val parser = SseParser()
        val collected = mutableListOf<SsePayload>()
        collected += parser.onLine("data: {\"choices\":[{\"delta\":")
        collected += parser.onLine("data: {\"content\":\"joined\"}}]}")
        collected += parser.onLine("")
        // Joining inserts a newline inside JSON whitespace position; this is valid JSON.
        assertEquals(listOf(SsePayload.Content("joined")), collected)
    }

    @Test
    fun `done sentinel is recognized`() {
        val parser = SseParser()
        parser.onLine("data: [DONE]")
        assertEquals(listOf(SsePayload.Done), parser.onLine(""))
    }

    @Test
    fun `done sentinel with surrounding whitespace is recognized`() {
        val parser = SseParser()
        parser.onLine("data:  [DONE] ")
        assertEquals(listOf(SsePayload.Done), parser.onLine(""))
    }

    @Test
    fun `error payload is reported`() {
        val parser = SseParser()
        parser.onLine("data: {\"error\":{\"message\":\"bad request\",\"type\":\"invalid_request\"}}")
        assertEquals(listOf(SsePayload.Error), parser.onLine(""))
    }

    @Test
    fun `empty content and missing delta are ignored`() {
        val parser = SseParser()
        val results = mutableListOf<SsePayload>()
        parser.onLine("data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}")
        results += parser.onLine("")
        parser.onLine("data: {\"choices\":[{\"delta\":{\"content\":null}}]}")
        results += parser.onLine("")
        parser.onLine("data: {\"choices\":[{\"delta\":{\"content\":\"\"}}]}")
        results += parser.onLine("")
        parser.onLine("data: {\"choices\":[{\"delta\":{\"content\":\"ok\"}}]}")
        results += parser.onLine("")
        assertEquals(
            listOf(SsePayload.Ignore, SsePayload.Ignore, SsePayload.Ignore, SsePayload.Content("ok")),
            results,
        )
    }

    @Test
    fun `malformed json throws SseParseException`() {
        val parser = SseParser()
        parser.onLine("data: {not-json}")
        val error = runCatching { parser.onLine("") }.exceptionOrNull()
        assertTrue(error is SseParseException)
    }

    @Test
    fun `non object json throws SseParseException`() {
        val parser = SseParser()
        parser.onLine("data: [1,2,3]")
        val error = runCatching { parser.onLine("") }.exceptionOrNull()
        assertTrue(error is SseParseException)
    }
}
