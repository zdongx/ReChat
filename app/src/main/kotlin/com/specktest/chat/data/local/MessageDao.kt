package com.specktest.chat.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.specktest.chat.data.local.entities.MessageEntity
import com.specktest.chat.domain.models.MessageStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE conversation_id = :conversationId ORDER BY id ASC")
    fun observeMessages(conversationId: Long): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversation_id = :conversationId ORDER BY id ASC")
    suspend fun getMessages(conversationId: Long): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): MessageEntity?

    @Query("SELECT * FROM messages WHERE conversation_id = :conversationId ORDER BY id DESC LIMIT 1")
    suspend fun getLastMessage(conversationId: Long): MessageEntity?

    @Insert
    suspend fun insert(entity: MessageEntity): Long

    @Query("UPDATE messages SET content = :content, status = :status, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateContentAndStatus(
        id: Long,
        content: String,
        status: MessageStatus?,
        updatedAt: Long,
    )

    @Query("UPDATE messages SET status = :status, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateStatus(id: Long, status: MessageStatus, updatedAt: Long)

    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE messages SET status = 'INTERRUPTED', updated_at = :now WHERE status = 'GENERATING'")
    suspend fun markGeneratingAsInterrupted(now: Long): Int
}
