package com.macbernardsoft.handled.records

import com.macbernardsoft.handled.data.CapturedSignalEntity
import com.macbernardsoft.handled.data.ContactEntity
import com.macbernardsoft.handled.data.HandledDatabase

/**
 * Prompt G3: Automatically builds and maintains the local contact directory from signal senders,
 * preserving user-authored manual notes across updates.
 */
object ContactDirectorySync {
    suspend fun recordSignalSender(
        database: HandledDatabase,
        sender: String,
        packageName: String,
        timestampMillis: Long,
    ) {
        val cleanName = sender.trim()
        if (cleanName.isEmpty() || cleanName.equals("Unknown", ignoreCase = true)) return

        val key = ContactEntity.buildKey(cleanName, packageName)
        val dao = database.contactDao()
        val existing = dao.getByKey(key)
        val now = System.currentTimeMillis()
        if (existing != null) {
            dao.upsert(
                existing.copy(
                    displayName = cleanName,
                    lastInteractionAt = maxOf(existing.lastInteractionAt, timestampMillis),
                    interactionCount = existing.interactionCount + 1,
                    updatedAt = now,
                ),
            )
        } else {
            dao.upsert(
                ContactEntity(
                    contactKey = key,
                    displayName = cleanName,
                    packageName = packageName,
                    appLabel = ContactEntity.appLabelForPackage(packageName),
                    lastInteractionAt = timestampMillis,
                    interactionCount = 1,
                    notes = "",
                    updatedAt = now,
                ),
            )
        }
    }

    suspend fun backfillFromSignals(database: HandledDatabase) {
        val recent: List<CapturedSignalEntity> = database.capturedSignalDao().getRecentSince(0L, limit = 500)
        if (recent.isEmpty()) return
        val dao = database.contactDao()
        val grouped = recent
            .filter { it.sender.isNotBlank() && !it.sender.equals("Unknown", ignoreCase = true) }
            .groupBy { ContactEntity.buildKey(it.sender, it.packageName) }

        val now = System.currentTimeMillis()
        grouped.forEach { (key, signals) ->
            val latest = signals.maxBy { it.postedAt }
            val existing = dao.getByKey(key)
            if (existing == null) {
                dao.upsert(
                    ContactEntity(
                        contactKey = key,
                        displayName = latest.sender.trim(),
                        packageName = latest.packageName,
                        appLabel = ContactEntity.appLabelForPackage(latest.packageName),
                        lastInteractionAt = latest.postedAt,
                        interactionCount = signals.size,
                        notes = "",
                        updatedAt = now,
                    ),
                )
            } else if (latest.postedAt > existing.lastInteractionAt) {
                dao.upsert(
                    existing.copy(
                        lastInteractionAt = latest.postedAt,
                        interactionCount = maxOf(existing.interactionCount, signals.size),
                        updatedAt = now,
                    ),
                )
            }
        }
    }
}
