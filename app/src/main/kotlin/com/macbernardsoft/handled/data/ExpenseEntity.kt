package com.macbernardsoft.handled.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Prompt G3: Local encrypted expense record extracted from receipt OCR or manual entry.
 */
@Entity(
    tableName = "expenses",
    indices = [
        Index(value = ["expense_date_millis"]),
        Index(value = ["category"]),
    ],
)
data class ExpenseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "merchant") val merchant: String,
    @ColumnInfo(name = "amount_cents") val amountCents: Long,
    @ColumnInfo(name = "currency") val currency: String = "NGN",
    @ColumnInfo(name = "expense_date_millis") val expenseDateMillis: Long,
    @ColumnInfo(name = "category") val category: String,
    @ColumnInfo(name = "raw_ocr_text") val rawOcrText: String = "",
    @ColumnInfo(name = "receipt_vault_file_id") val receiptVaultFileId: Long? = null,
    @ColumnInfo(name = "linked_activity_id") val linkedActivityId: Long? = null,
    @ColumnInfo(name = "notes") val notes: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

@Dao
interface ExpenseDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(expense: ExpenseEntity): Long

    @Query("SELECT * FROM expenses ORDER BY expense_date_millis DESC, id DESC")
    fun observeAll(): Flow<List<ExpenseEntity>>

    @Query("SELECT * FROM expenses ORDER BY expense_date_millis DESC, id DESC")
    suspend fun getAll(): List<ExpenseEntity>

    @Query("DELETE FROM expenses WHERE id = :id")
    suspend fun deleteById(id: Long)
}
