package com.macbernardsoft.handled.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AllowedPackageDao {
    @Query("SELECT * FROM allowed_packages ORDER BY label ASC")
    fun observeAll(): Flow<List<AllowedPackageEntity>>

    @Query("SELECT package_name FROM allowed_packages WHERE enabled = 1")
    suspend fun getEnabledPackageNames(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entries: List<AllowedPackageEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: AllowedPackageEntity)

    @Query("UPDATE allowed_packages SET enabled = :enabled WHERE package_name = :packageName")
    suspend fun setEnabled(packageName: String, enabled: Boolean)

    @Query("DELETE FROM allowed_packages WHERE package_name = :packageName")
    suspend fun deleteByPackageName(packageName: String)
}
