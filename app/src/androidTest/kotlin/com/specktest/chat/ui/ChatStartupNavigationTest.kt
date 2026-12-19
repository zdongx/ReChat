package com.specktest.chat.ui

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.specktest.chat.MainActivity
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatStartupNavigationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun waitForTag(tag: String, timeoutMs: Long = 10_000) {
        composeRule.waitUntil(timeoutMillis = timeoutMs) {
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun appStartsDirectlyInChatWithoutStandaloneConversationListPage() {
        waitForTag("history_button")
        waitForTag("new_conversation_button")
        waitForTag("chat_input")

        composeRule.onNodeWithTag("history_button").assertExists()
        composeRule.onNodeWithTag("new_conversation_button").assertExists()
        composeRule.onNodeWithText("返回").assertDoesNotExist()
        composeRule.onNodeWithTag("conversation_empty_state").assertDoesNotExist()
        composeRule.onNodeWithText("还没有会话，点击“新建会话”开始对话").assertDoesNotExist()
    }

    @Test
    fun systemBackClosesHistoryPanelBeforeLeavingChat() {
        waitForTag("history_button")
        waitForTag("chat_input")
        composeRule.onNodeWithTag("history_button").performClick()
        waitForTag("history_panel")

        composeRule.runOnIdle {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("history_panel").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag("history_button").assertExists()
        composeRule.onNodeWithTag("chat_input").assertExists()
        assertFalse(composeRule.activity.isFinishing)
    }
}
