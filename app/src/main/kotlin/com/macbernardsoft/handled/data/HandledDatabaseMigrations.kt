package com.macbernardsoft.handled.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Prompt H3: Complete, non-destructive Room migration chain (v1 -> v8).
 * Every schema change preserves all existing tables and rows; fallbackToDestructiveMigration
 * is permanently removed so captured activities never vanish across app updates.
 */
object HandledDatabaseMigrations {

    internal fun hasColumn(db: SupportSQLiteDatabase, tableName: String, columnName: String): Boolean {
        db.query("PRAGMA table_info(`$tableName`)").use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIdx >= 0 && cursor.getString(nameIdx) == columnName) {
                    return true
                }
            }
        }
        return false
    }

    internal fun addColumnIfMissing(
        db: SupportSQLiteDatabase,
        tableName: String,
        columnName: String,
        columnDefinition: String,
    ) {
        if (!hasColumn(db, tableName, columnName)) {
            db.execSQL("ALTER TABLE `$tableName` ADD COLUMN `$columnName` $columnDefinition")
        }
    }

    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `captured_signals` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `package` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `sender` TEXT NOT NULL,
                    `text` TEXT NOT NULL,
                    `posted_at` INTEGER NOT NULL,
                    `is_group` INTEGER NOT NULL,
                    `processed` INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_captured_signals_posted_at` ON `captured_signals` (`posted_at`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_captured_signals_processed` ON `captured_signals` (`processed`)")
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `allowed_packages` (
                    `package_name` TEXT NOT NULL,
                    `label` TEXT NOT NULL,
                    `enabled` INTEGER NOT NULL,
                    `is_default_sms` INTEGER NOT NULL,
                    PRIMARY KEY(`package_name`)
                )
                """.trimIndent(),
            )
        }
    }

    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `extraction_log` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `signal_id` INTEGER,
                    `package_name` TEXT NOT NULL,
                    `sender` TEXT NOT NULL,
                    `input_text` TEXT NOT NULL,
                    `engine_name` TEXT NOT NULL,
                    `candidate_person` TEXT NOT NULL,
                    `candidate_action` TEXT NOT NULL,
                    `candidate_date_time` INTEGER,
                    `confidence` REAL NOT NULL,
                    `tier` TEXT NOT NULL,
                    `outcome` TEXT NOT NULL,
                    `reasoning` TEXT NOT NULL,
                    `scheduled_entry_id` INTEGER,
                    `created_at` INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_extraction_log_signal_id` ON `extraction_log` (`signal_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_extraction_log_created_at` ON `extraction_log` (`created_at`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `scheduled_entries` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `title` TEXT NOT NULL,
                    `person` TEXT NOT NULL,
                    `scheduled_for` INTEGER NOT NULL,
                    `duration_minutes` INTEGER NOT NULL DEFAULT 60,
                    `location` TEXT,
                    `source_signal_id` INTEGER,
                    `status` TEXT NOT NULL,
                    `reminder_state` TEXT NOT NULL DEFAULT 'PENDING',
                    `confidence` REAL NOT NULL DEFAULT 1.0,
                    `has_conflict` INTEGER NOT NULL DEFAULT 0,
                    `conflict_summary` TEXT,
                    `created_at` INTEGER NOT NULL,
                    `updated_at` INTEGER NOT NULL,
                    `is_manual_capture` INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_scheduled_entries_scheduled_for` ON `scheduled_entries` (`scheduled_for`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_scheduled_entries_status` ON `scheduled_entries` (`status`)")
        }
    }

    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addColumnIfMissing(db, "extraction_log", "chosen_option", "TEXT")
            addColumnIfMissing(db, "extraction_log", "ai_recommendation", "TEXT")
            addColumnIfMissing(db, "scheduled_entries", "duration_minutes", "INTEGER NOT NULL DEFAULT 60")
            addColumnIfMissing(db, "scheduled_entries", "location", "TEXT")
            addColumnIfMissing(db, "scheduled_entries", "has_conflict", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "scheduled_entries", "conflict_summary", "TEXT")
            addColumnIfMissing(db, "scheduled_entries", "is_manual_capture", "INTEGER NOT NULL DEFAULT 0")
        }
    }

    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `user_calendar_events` (
                    `event_key` TEXT NOT NULL,
                    `calendar_event_id` INTEGER NOT NULL,
                    `title` TEXT NOT NULL,
                    `start_millis` INTEGER NOT NULL,
                    `end_millis` INTEGER NOT NULL,
                    `location` TEXT,
                    `source` TEXT NOT NULL,
                    `synced_at` INTEGER NOT NULL,
                    PRIMARY KEY(`event_key`)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_calendar_events_start_millis` ON `user_calendar_events` (`start_millis`)")
        }
    }

    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addColumnIfMissing(db, "extraction_log", "draft_channel", "TEXT")
            addColumnIfMissing(db, "extraction_log", "recipient_hash", "TEXT")
            addColumnIfMissing(db, "extraction_log", "drafted_at", "INTEGER")
            addColumnIfMissing(db, "extraction_log", "draft_outcome", "TEXT")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `expenses` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `merchant` TEXT NOT NULL,
                    `amount_cents` INTEGER NOT NULL,
                    `currency` TEXT NOT NULL,
                    `expense_date_millis` INTEGER NOT NULL,
                    `category` TEXT NOT NULL,
                    `raw_ocr_text` TEXT NOT NULL,
                    `receipt_vault_file_id` INTEGER,
                    `linked_activity_id` INTEGER,
                    `notes` TEXT,
                    `created_at` INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_expense_date_millis` ON `expenses` (`expense_date_millis`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_expenses_category` ON `expenses` (`category`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `vault_files` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `display_name` TEXT NOT NULL,
                    `mime_type` TEXT NOT NULL,
                    `encrypted_file_name` TEXT NOT NULL,
                    `size_bytes` INTEGER NOT NULL,
                    `category` TEXT NOT NULL,
                    `linked_activity_id` INTEGER,
                    `linked_activity_title` TEXT,
                    `created_at` INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_vault_files_linked_activity_id` ON `vault_files` (`linked_activity_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_vault_files_created_at` ON `vault_files` (`created_at`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `contacts` (
                    `contact_key` TEXT NOT NULL,
                    `display_name` TEXT NOT NULL,
                    `package_name` TEXT NOT NULL,
                    `app_label` TEXT NOT NULL,
                    `last_interaction_at` INTEGER NOT NULL,
                    `interaction_count` INTEGER NOT NULL,
                    `notes` TEXT NOT NULL,
                    `updated_at` INTEGER NOT NULL,
                    PRIMARY KEY(`contact_key`)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_contacts_last_interaction_at` ON `contacts` (`last_interaction_at`)")
        }
    }

    val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `travel_itineraries` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `linked_activity_id` INTEGER,
                    `trip_title` TEXT NOT NULL,
                    `origin` TEXT NOT NULL,
                    `destination` TEXT NOT NULL,
                    `departure_millis` INTEGER NOT NULL,
                    `return_millis` INTEGER,
                    `is_flight` INTEGER NOT NULL,
                    `holds_scheduled` INTEGER NOT NULL,
                    `created_at` INTEGER NOT NULL,
                    `updated_at` INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_travel_itineraries_linked_activity_id` ON `travel_itineraries` (`linked_activity_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_travel_itineraries_departure_millis` ON `travel_itineraries` (`departure_millis`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `travel_legs` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `itinerary_id` INTEGER NOT NULL,
                    `leg_index` INTEGER NOT NULL,
                    `label` TEXT NOT NULL,
                    `origin` TEXT NOT NULL,
                    `destination` TEXT NOT NULL,
                    `depart_millis` INTEGER NOT NULL,
                    `estimated_drive_minutes` INTEGER NOT NULL,
                    `arrival_buffer_minutes` INTEGER NOT NULL,
                    `hold_trigger_millis` INTEGER NOT NULL,
                    `hold_scheduled` INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_travel_legs_itinerary_id` ON `travel_legs` (`itinerary_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_travel_legs_depart_millis` ON `travel_legs` (`depart_millis`)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `travel_checklist_items` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `itinerary_id` INTEGER NOT NULL,
                    `category` TEXT NOT NULL,
                    `label` TEXT NOT NULL,
                    `checked` INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_travel_checklist_items_itinerary_id` ON `travel_checklist_items` (`itinerary_id`)")
        }
    }

    /**
     * Prompt H1 + H2 schema upgrade (v7 -> v8):
     * - `captured_signals.is_self` for self-sent outgoing message tracking
     * - `scheduled_entries.heads_up_posted` to guarantee each provisional item's instant heads-up posts at most once
     */
    val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addColumnIfMissing(db, "captured_signals", "is_self", "INTEGER NOT NULL DEFAULT 0")
            addColumnIfMissing(db, "scheduled_entries", "heads_up_posted", "INTEGER NOT NULL DEFAULT 0")
        }
    }

    /**
     * Prompt S1 + S2 schema upgrade (v8 -> v9):
     * - `scheduled_entries.source_package`, `sender_identifier`, `source_uri` for direct source deep links
     * - `extraction_log.alert_type`, `alert_offset_minutes`, `alert_fired_at`, `alert_user_action` for pre-alarm telemetry
     */
    val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addColumnIfMissing(db, "scheduled_entries", "source_package", "TEXT")
            addColumnIfMissing(db, "scheduled_entries", "sender_identifier", "TEXT")
            addColumnIfMissing(db, "scheduled_entries", "source_uri", "TEXT")
            addColumnIfMissing(db, "extraction_log", "alert_type", "TEXT")
            addColumnIfMissing(db, "extraction_log", "alert_offset_minutes", "INTEGER")
            addColumnIfMissing(db, "extraction_log", "alert_fired_at", "INTEGER")
            addColumnIfMissing(db, "extraction_log", "alert_user_action", "TEXT")
        }
    }

    /**
     * Prompt W1 schema upgrade (v9 -> v10):
     * - `captured_signals.sender_key` & `scheduled_entries.sender_key` storing Android Person.getKey()
     *   (e.g. WhatsApp phone JIDs like `2348012345678@s.whatsapp.net` or `s:+2348012345678`)
     *   so WhatsApp/SMS deep links resolve directly to the sender's chat.
     */
    val MIGRATION_9_10 = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            addColumnIfMissing(db, "captured_signals", "sender_key", "TEXT")
            addColumnIfMissing(db, "scheduled_entries", "sender_key", "TEXT")
        }
    }

    val ALL_MIGRATIONS: Array<Migration> = arrayOf(
        MIGRATION_1_2,
        MIGRATION_2_3,
        MIGRATION_3_4,
        MIGRATION_4_5,
        MIGRATION_5_6,
        MIGRATION_6_7,
        MIGRATION_7_8,
        MIGRATION_8_9,
        MIGRATION_9_10,
    )
}
