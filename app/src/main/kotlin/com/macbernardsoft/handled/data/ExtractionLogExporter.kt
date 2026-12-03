package com.macbernardsoft.handled.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class JsonlExportResult(
    val success: Boolean,
    val displayLocation: String,
    val recordCount: Int,
    val errorMessage: String? = null,
)

/**
 * Offline JSONL exporter for `extraction_log` and veto history into the device Downloads folder.
 */
object ExtractionLogExporter {
    fun formatAsJsonl(logs: List<ExtractionLogEntity>): String {
        return logs.joinToString(separator = "\n") { log ->
            val recordType = when (log.outcome) {
                ExtractionLogEntity.OUTCOME_VETOED -> "veto"
                ExtractionLogEntity.OUTCOME_PRE_ALARM -> "pre_alarm"
                ExtractionLogEntity.OUTCOME_DRAFT_SENT,
                ExtractionLogEntity.OUTCOME_DRAFT_HANDED_OFF,
                ExtractionLogEntity.OUTCOME_DRAFT_EDITED,
                ExtractionLogEntity.OUTCOME_DRAFT_DISCARDED,
                ExtractionLogEntity.OUTCOME_DRAFT_ABANDONED,
                -> "draft"
                else -> "extraction"
            }
            buildString {
                append('{')
                append("\"record_type\":\"").append(recordType).append("\",")
                append("\"id\":").append(log.id).append(',')
                append("\"signal_id\":").append(log.signalId?.toString() ?: "null").append(',')
                append("\"package_name\":\"").append(escapeJson(log.packageName)).append("\",")
                append("\"sender\":\"").append(escapeJson(log.sender)).append("\",")
                append("\"input_text\":\"").append(escapeJson(log.inputText)).append("\",")
                append("\"engine_name\":\"").append(escapeJson(log.engineName)).append("\",")
                append("\"candidate_person\":\"").append(escapeJson(log.candidatePerson)).append("\",")
                append("\"candidate_action\":\"").append(escapeJson(log.candidateAction)).append("\",")
                append("\"candidate_date_time\":").append(log.candidateDateTime?.toString() ?: "null").append(',')
                append("\"confidence\":").append(log.confidence).append(',')
                append("\"tier\":\"").append(escapeJson(log.tier)).append("\",")
                append("\"outcome\":\"").append(escapeJson(log.outcome)).append("\",")
                append("\"reasoning\":\"").append(escapeJson(log.reasoning)).append("\",")
                append("\"scheduled_entry_id\":").append(log.scheduledEntryId?.toString() ?: "null").append(',')
                append("\"activity_id\":").append(log.scheduledEntryId?.toString() ?: "null").append(',')
                append("\"chosen_option\":")
                if (log.chosenOption != null) append('"').append(escapeJson(log.chosenOption)).append('"') else append("null")
                append(',')
                append("\"ai_recommendation\":")
                if (log.aiRecommendation != null) append('"').append(escapeJson(log.aiRecommendation)).append('"') else append("null")
                append(',')
                append("\"channel\":")
                if (log.draftChannel != null) append('"').append(escapeJson(log.draftChannel)).append('"') else append("null")
                append(',')
                append("\"recipient_hash\":")
                if (log.recipientHash != null) append('"').append(escapeJson(log.recipientHash)).append('"') else append("null")
                append(',')
                append("\"drafted_at\":").append(log.draftedAt?.toString() ?: "null").append(',')
                append("\"draft_outcome\":")
                if (log.draftOutcome != null) append('"').append(escapeJson(log.draftOutcome)).append('"') else append("null")
                append(',')
                append("\"alert_type\":")
                if (log.alertType != null) append('"').append(escapeJson(log.alertType)).append('"') else append("null")
                append(',')
                append("\"alert_offset_minutes\":").append(log.alertOffsetMinutes?.toString() ?: "null").append(',')
                append("\"alert_fired_at\":").append(log.alertFiredAt?.toString() ?: "null").append(',')
                append("\"alert_user_action\":")
                if (log.alertUserAction != null) append('"').append(escapeJson(log.alertUserAction)).append('"') else append("null")
                append(',')
                append("\"created_at\":").append(log.createdAt)
                append('}')
            }
        }
    }

    fun exportToDownloads(
        context: Context,
        logs: List<ExtractionLogEntity>,
        nowMillis: Long = System.currentTimeMillis(),
    ): JsonlExportResult {
        val timestamp = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(nowMillis))
        val fileName = "handled_extraction_log_$timestamp.jsonl"
        val payload = formatAsJsonl(logs)

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/x-ndjson")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return JsonlExportResult(
                        success = false,
                        displayLocation = "",
                        recordCount = 0,
                        errorMessage = "Could not create file in Downloads.",
                    )
                resolver.openOutputStream(uri)?.use { out ->
                    out.write(payload.toByteArray(Charsets.UTF_8))
                }
                val finalizeValues = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                resolver.update(uri, finalizeValues, null, null)
                JsonlExportResult(
                    success = true,
                    displayLocation = "Downloads/$fileName",
                    recordCount = logs.size,
                )
            } else {
                @Suppress("DEPRECATION")
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    ?.takeIf { it.exists() || it.mkdirs() }
                    ?: context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                    ?: context.filesDir
                val target = File(dir, fileName)
                target.writeText(payload, Charsets.UTF_8)
                JsonlExportResult(
                    success = true,
                    displayLocation = target.absolutePath,
                    recordCount = logs.size,
                )
            }
        } catch (t: Throwable) {
            JsonlExportResult(
                success = false,
                displayLocation = "",
                recordCount = 0,
                errorMessage = t.message ?: "Export failed",
            )
        }
    }

    internal fun escapeJson(raw: String): String {
        val sb = StringBuilder(raw.length + 8)
        raw.forEach { ch ->
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append(String.format("\\u%04x", ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        return sb.toString()
    }
}
