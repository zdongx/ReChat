package com.specktest.chat.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `context_summaries` (
                `conversation_id` INTEGER NOT NULL,
                `content` TEXT NOT NULL,
                `covered_through_message_id` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                PRIMARY KEY(`conversation_id`),
                FOREIGN KEY(`conversation_id`) REFERENCES `conversations`(`id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
    }
}

val MIGRATION_2_3: Migration = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `tool_invocations` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `conversation_id` INTEGER NOT NULL,
                `message_id` INTEGER NOT NULL,
                `call_id` TEXT NOT NULL,
                `tool_name` TEXT NOT NULL,
                `arguments_json` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `result_content` TEXT,
                `result_summary` TEXT,
                `sources_json` TEXT,
                `error_message` TEXT,
                `step_index` INTEGER NOT NULL,
                `call_order` INTEGER NOT NULL,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                FOREIGN KEY(`conversation_id`) REFERENCES `conversations`(`id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`message_id`) REFERENCES `messages`(`id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_tool_invocations_conversation_id` " +
                "ON `tool_invocations` (`conversation_id`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_tool_invocations_message_id` " +
                "ON `tool_invocations` (`message_id`)",
        )
    }
}


val MIGRATION_3_4: Migration = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `task_plans` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `conversation_id` INTEGER NOT NULL,
                `message_id` INTEGER NOT NULL,
                `goal` TEXT,
                `status` TEXT NOT NULL,
                `replan_count` INTEGER NOT NULL DEFAULT 0,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                FOREIGN KEY(`conversation_id`) REFERENCES `conversations`(`id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`message_id`) REFERENCES `messages`(`id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_task_plans_conversation_id` " +
                "ON `task_plans` (`conversation_id`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_task_plans_message_id` " +
                "ON `task_plans` (`message_id`)",
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `task_steps` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `plan_id` INTEGER NOT NULL,
                `conversation_id` INTEGER NOT NULL,
                `message_id` INTEGER NOT NULL,
                `task_key` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `tool_name` TEXT NOT NULL,
                `arguments_template_json` TEXT NOT NULL,
                `resolved_arguments_json` TEXT,
                `depends_on_json` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `result_content` TEXT,
                `result_summary` TEXT,
                `error_message` TEXT,
                `tool_invocation_id` INTEGER,
                `step_order` INTEGER NOT NULL,
                `parallelizable` INTEGER NOT NULL,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                FOREIGN KEY(`plan_id`) REFERENCES `task_plans`(`id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_task_steps_plan_id` " +
                "ON `task_steps` (`plan_id`)",
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_task_steps_plan_id_task_key` " +
                "ON `task_steps` (`plan_id`, `task_key`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_task_steps_conversation_id` " +
                "ON `task_steps` (`conversation_id`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_task_steps_message_id` " +
                "ON `task_steps` (`message_id`)",
        )
    }
}
