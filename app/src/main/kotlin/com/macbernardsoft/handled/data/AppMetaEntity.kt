package com.macbernardsoft.handled.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Minimal metadata table to verify Room + KSP + SQLCipher wiring in the scaffold.
 * Feature tables (captured signals, extraction log, scheduled entries) are added in later steps.
 */
@Entity(tableName = "app_meta")
data class AppMetaEntity(
    @PrimaryKey val key: String,
    val value: String,
)
