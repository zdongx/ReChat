package com.specktest.chat.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.specktest.chat.data.local.entities.ConversationEntity
import com.specktest.chat.data.local.entities.ConversationWithPreview
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {
    @Query(
        "SELECT c.*, (" +
            "SELECT substr(m.content, 1, 200) FROM messages m " +
            "WHERE m.conversation_id = c.id AND m.content != '' " +
            "ORDER BY m.id DESC LIMIT 1" +
            ") AS last_preview " +
            "FROM conversations c ORDER BY c.updated_at DESC, c.id DESC",
    )
    fun observeConversationsWithPreview(): Flow<List<ConversationWithPreview>>

    @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ConversationEntity?

    @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
    fun observeById(id: Long): Flow<ConversationEntity?>

    @Insert
    suspend fun insert(entity: ConversationEntity): Long

    @Query("UPDATE conversations SET title = :title, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateTitleAndUpdatedAt(id: Long, title: String, updatedAt: Long)

    @Query("UPDATE conversations SET updated_at = :updatedAt WHERE id = :id")
    suspend fun updateUpdatedAt(id: Long, updatedAt: Long)
}
