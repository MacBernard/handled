package com.macbernardsoft.handled.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/**
 * Local encrypted Room database backed by SQLCipher.
 * Key generation and storage are wired in Step 04.
 */
@Database(
    entities = [AppMetaEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class HandledDatabase : RoomDatabase() {
    abstract fun appMetaDao(): AppMetaDao

    companion object {
        const val DATABASE_NAME = "handled.db"

        fun create(context: Context, passphrase: ByteArray): HandledDatabase {
            System.loadLibrary("sqlcipher")
            val factory = SupportOpenHelperFactory(passphrase)
            return Room.databaseBuilder(
                context.applicationContext,
                HandledDatabase::class.java,
                DATABASE_NAME,
            )
                .openHelperFactory(factory)
                .build()
        }
    }
}
