package com.macbernardsoft.handled.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/**
 * Local encrypted Room database backed by SQLCipher.
 * Key is generated on first launch by [DatabaseKeyManager] and stored in app-private storage.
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
    ],
    version = 7,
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

    companion object {
        const val DATABASE_NAME = "handled.db"

        @Volatile
        private var instance: HandledDatabase? = null

        fun getInstance(context: Context): HandledDatabase {
            return instance ?: synchronized(this) {
                instance ?: create(
                    context = context.applicationContext,
                    passphrase = DatabaseKeyManager(context.applicationContext).getOrCreatePassphrase(),
                ).also { instance = it }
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
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
        }
    }
}
