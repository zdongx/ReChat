package com.specktest.chat.data

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.specktest.chat.data.local.AppDatabase
import com.specktest.chat.data.local.MIGRATION_1_2
import com.specktest.chat.data.local.entities.ContextSummaryEntity
import com.specktest.chat.data.local.entities.ConversationEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppDatabaseMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
    )

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun migrate1To2PreservesConversationsAndMessagesAndCreatesSummaryTable() {
        val dbName = "migration-preserve-test.db"
        val v1 = helper.createDatabase(dbName, 1)
        v1.execSQL(
            "INSERT INTO conversations (id, title, created_at, updated_at) VALUES (1, '旧会话', 10, 10)",
        )
        v1.execSQL(
            "INSERT INTO messages (id, conversation_id, role, content, status, created_at, updated_at) " +
                "VALUES (1, 1, 'USER', '旧问题', NULL, 10, 10)",
        )
        v1.execSQL(
            "INSERT INTO messages (id, conversation_id, role, content, status, created_at, updated_at) " +
                "VALUES (2, 1, 'ASSISTANT', '旧回复', 'COMPLETED', 11, 11)",
        )
        v1.close()

        val v2 = helper.runMigrationsAndValidate(dbName, 2, true, MIGRATION_1_2)

        v2.query("SELECT title FROM conversations WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("旧会话", cursor.getString(0))
        }
        v2.query("SELECT COUNT(*) FROM messages WHERE conversation_id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(2, cursor.getInt(0))
        }
        v2.execSQL(
            "INSERT INTO context_summaries (conversation_id, content, covered_through_message_id, updated_at) " +
                "VALUES (1, '摘要正文', 2, 20)",
        )
        v2.query(
            "SELECT content, covered_through_message_id, updated_at FROM context_summaries WHERE conversation_id = 1",
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("摘要正文", cursor.getString(0))
            assertEquals(2L, cursor.getLong(1))
            assertEquals(20L, cursor.getLong(2))
        }
        v2.execSQL("PRAGMA foreign_keys=ON")
        v2.execSQL("DELETE FROM conversations WHERE id = 1")
        v2.query("SELECT COUNT(*) FROM context_summaries").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }
        v2.query("SELECT COUNT(*) FROM messages").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }
        v2.close()
    }

    @Test
    fun contextSummaryDaoUpsertReadObserveAndCascadeDelete() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val conversationId = db.conversationDao().insert(
                ConversationEntity(title = "会话", createdAt = 1L, updatedAt = 1L),
            )
            assertNull(db.contextSummaryDao().getSummary(conversationId))
            assertNull(db.contextSummaryDao().observeSummary(conversationId).first())

            val entity = ContextSummaryEntity(
                conversationId = conversationId,
                content = "旧摘要",
                coveredThroughMessageId = 3L,
                updatedAt = 100L,
            )
            db.contextSummaryDao().upsert(entity)
            assertEquals(entity, db.contextSummaryDao().getSummary(conversationId))
            assertEquals(entity, db.contextSummaryDao().observeSummary(conversationId).first())

            val updated = entity.copy(
                content = "新摘要",
                coveredThroughMessageId = 7L,
                updatedAt = 200L,
            )
            db.contextSummaryDao().upsert(updated)
            assertEquals(updated, db.contextSummaryDao().getSummary(conversationId))

            db.openHelper.writableDatabase.execSQL(
                "DELETE FROM conversations WHERE id = $conversationId",
            )
            assertNull(db.contextSummaryDao().getSummary(conversationId))
        } finally {
            db.close()
        }
    }
}
