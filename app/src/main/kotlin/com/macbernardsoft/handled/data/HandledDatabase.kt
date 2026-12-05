package com.macbernardsoft.handled.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/**
 * Local encrypted Room database backed by SQLCipher.
 *
 * Prompt H3 invariants:
 * - ZERO fallbackToDestructiveMigration: every schema upgrade uses real non-destructive Migrations.
 * - Passphrase is persisted via Android Keystore in [DatabaseKeyManager] and is NEVER regenerated
 *   while an existing database file is present.
 * - Database file is never deleted or recreated outside an explicit user action in Settings.
 */
@Database(
    entities = [
        AppMetaEntity::class,
        CapturedSignalEntity::class,
        AllowedPackageEntity::class,
        ExtractionLogEntity::class,
        ScheduledEntryEntity::class,
        CalendarEventEntity::class,
        ExpenseEntity::class,
        VaultFileEntity::class,
        ContactEntity::class,
        TravelItineraryEntity::class,
        TravelLegEntity::class,
        TravelChecklistItemEntity::class,
        EmailAccountEntity::class,
        EmailMessageEntity::class,
    ],
    version = 12,
    exportSchema = false,
)
abstract class HandledDatabase : RoomDatabase() {
    abstract fun appMetaDao(): AppMetaDao
    abstract fun capturedSignalDao(): CapturedSignalDao
    abstract fun allowedPackageDao(): AllowedPackageDao
    abstract fun extractionLogDao(): ExtractionLogDao
    abstract fun scheduledEntryDao(): ScheduledEntryDao
    abstract fun calendarEventDao(): CalendarEventDao
    abstract fun expenseDao(): ExpenseDao
    abstract fun vaultFileDao(): VaultFileDao
    abstract fun contactDao(): ContactDao
    abstract fun travelDao(): TravelDao
    abstract fun emailDao(): EmailDao

    companion object {
        const val DATABASE_NAME = "handled.db"

        @Volatile
        private var instance: HandledDatabase? = null

        @Volatile
        var keyLostMessage: String? = null
            private set

        fun getInstance(context: Context): HandledDatabase {
            return instance ?: synchronized(this) {
                instance ?: try {
                    val passphrase = DatabaseKeyManager(context.applicationContext).getOrCreatePassphrase()
                    keyLostMessage = null
                    create(
                        context = context.applicationContext,
                        passphrase = passphrase,
                    ).also { instance = it }
                } catch (e: DatabaseKeyLostException) {
                    keyLostMessage = e.message
                    throw e
                }
            }
        }

        fun tryGetInstance(context: Context): HandledDatabase? {
            return try {
                getInstance(context)
            } catch (_: DatabaseKeyLostException) {
                null
            }
        }

        fun create(context: Context, passphrase: ByteArray): HandledDatabase {
            System.loadLibrary("sqlcipher")
            val factory = SupportOpenHelperFactory(passphrase)
            return Room.databaseBuilder(
                context.applicationContext,
                HandledDatabase::class.java,
                DATABASE_NAME,
            )
                .openHelperFactory(factory)
                .addMigrations(*HandledDatabaseMigrations.ALL_MIGRATIONS)
                .build()
        }

        /**
         * Explicit user-initiated wipe from Settings ONLY (Prompt H3 rule 5).
         * Never invoked automatically during startup, migration, or key errors.
         */
        @Synchronized
        fun resetLocalDatabaseExplicitly(context: Context) {
            val appCtx = context.applicationContext
            runCatching { instance?.close() }
            instance = null
            appCtx.deleteDatabase(DATABASE_NAME)
            DatabaseKeyManager(appCtx).clearPassphraseForExplicitReset()
            keyLostMessage = null
        }
    }
}
