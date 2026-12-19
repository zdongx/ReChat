package com.specktest.chat.ui.conversations

import com.specktest.chat.FakeChatRepository
import com.specktest.chat.MainDispatcherRule
import com.specktest.chat.NoopLogger
import com.specktest.chat.domain.models.Conversation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ConversationListViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `load exposes conversations sorted by updatedAt descending`() = runTest {
        val repo = FakeChatRepository()
        repo.addConversation(Conversation(1L, "旧标题", 1_000L, 1_000L))
        repo.addConversation(Conversation(2L, "新标题", 2_000L, 2_000L))
        repo.activeIdFlow.value = 2L
        val vm = ConversationListViewModel(repo, NoopLogger)

        vm.onIntent(ConversationListIntent.Load)

        val state = vm.uiState.value
        assertTrue(state.isLoaded)
        assertEquals(listOf(2L, 1L), state.conversations.map { it.id })
        assertEquals("新标题", state.conversations.first().title)
        assertEquals(2L, state.activeConversationId)
    }

    @Test
    fun `new conversation creates selects and requests navigation`() = runTest {
        val repo = FakeChatRepository()
        val vm = ConversationListViewModel(repo, NoopLogger)
        vm.onIntent(ConversationListIntent.Load)

        vm.onIntent(ConversationListIntent.NewConversation)

        val state = vm.uiState.value
        assertEquals(1L, state.pendingNavigationId)
        assertEquals(1L, state.activeConversationId)
        assertEquals(1L, repo.activeIdFlow.value)
        assertEquals(1, repo.createConversationCalls)
        assertEquals(listOf(1L), state.conversations.map { it.id })

        vm.onIntent(ConversationListIntent.NavigationHandled)
        assertNull(vm.uiState.value.pendingNavigationId)
    }

    @Test
    fun `open conversation stores active selection and requests navigation`() = runTest {
        val repo = FakeChatRepository()
        repo.addConversation(Conversation(7L, "会话七", 1_000L, 1_000L))
        val vm = ConversationListViewModel(repo, NoopLogger)
        vm.onIntent(ConversationListIntent.Load)

        vm.onIntent(ConversationListIntent.OpenConversation(7L))

        val state = vm.uiState.value
        assertEquals(7L, state.pendingNavigationId)
        assertEquals(7L, state.activeConversationId)
        assertEquals(7L, repo.activeIdFlow.value)

        vm.onIntent(ConversationListIntent.NavigationHandled)
        assertNull(vm.uiState.value.pendingNavigationId)
    }
}
