package com.macbernardsoft.handled.records

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.macbernardsoft.handled.data.ExpenseEntity
import com.macbernardsoft.handled.data.ExtractionLogExporter
import com.macbernardsoft.handled.data.JsonlExportResult
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Prompt G3: Offline CSV & JSON expense exporters to Downloads (export only on user tap).
 */
object RecordsExporter {
    fun formatExpensesCsv(
        expenses: List<ExpenseEntity>,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val dateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US).withZone(zoneId)
        val header = "id,date,merchant,category,currency,amount,notes"
        if (expenses.isEmpty()) return header
        val rows = expenses.map { e ->
            val date = dateFmt.format(Instant.ofEpochMilli(e.expenseDateMillis))
            val amount = String.format(Locale.US, "%.2f", e.amountCents / 100.0)
            listOf(
                e.id.toString(),
                date,
                escapeCsv(e.merchant),
                escapeCsv(e.category),
                escapeCsv(e.currency),
                amount,
                escapeCsv(e.notes.orEmpty()),
            ).joinToString(",")
        }
        return (listOf(header) + rows).joinToString("\n")
    }

    fun formatExpensesJson(
        expenses: List<ExpenseEntity>,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val dateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US).withZone(zoneId)
        val monthly = ReceiptParser.summarizeMonthly(expenses, zoneId)
        return buildString {
            append("{\n")
            append("  \"export_type\": \"handled_expenses\",\n")
            append("  \"count\": ").append(expenses.size).append(",\n")
            append("  \"monthly_summary\": [\n")
            monthly.forEachIndexed { idx, m ->
                append("    {\"month\":\"").append(m.yearMonth).append("\",\"count\":").append(m.count).append(",\"totals\":{")
                m.currencyTotalsCents.entries.forEachIndexed { cIdx, (cur, cents) ->
                    if (cIdx > 0) append(',')
                    append('"').append(ExtractionLogExporter.escapeJson(cur)).append("\":")
                        .append(String.format(Locale.US, "%.2f", cents / 100.0))
                }
                append("}}")
                if (idx < monthly.lastIndex) append(',')
                append('\n')
            }
            append("  ],\n")
            append("  \"expenses\": [\n")
            expenses.forEachIndexed { idx, e ->
                val date = dateFmt.format(Instant.ofEpochMilli(e.expenseDateMillis))
                append("    {")
                append("\"id\":").append(e.id).append(',')
                append("\"date\":\"").append(date).append("\",")
                append("\"merchant\":\"").append(ExtractionLogExporter.escapeJson(e.merchant)).append("\",")
                append("\"category\":\"").append(ExtractionLogExporter.escapeJson(e.category)).append("\",")
                append("\"currency\":\"").append(ExtractionLogExporter.escapeJson(e.currency)).append("\",")
                append("\"amount\":").append(String.format(Locale.US, "%.2f", e.amountCents / 100.0)).append(',')
                append("\"linked_activity_id\":").append(e.linkedActivityId?.toString() ?: "null").append(',')
                append("\"receipt_vault_file_id\":").append(e.receiptVaultFileId?.toString() ?: "null").append(',')
                append("\"notes\":\"").append(ExtractionLogExporter.escapeJson(e.notes.orEmpty())).append("\"")
                append('}')
                if (idx < expenses.lastIndex) append(',')
                append('\n')
            }
            append("  ]\n")
            append('}')
        }
    }

    fun exportCsvToDownloads(
        context: Context,
        expenses: List<ExpenseEntity>,
        nowMillis: Long = System.currentTimeMillis(),
    ): JsonlExportResult {
        val stamp = timestamp(nowMillis)
        return writeToDownloads(
            context = context,
            fileName = "handled_expenses_$stamp.csv",
            mimeType = "text/csv",
            payload = formatExpensesCsv(expenses),
            recordCount = expenses.size,
        )
    }

    fun exportJsonToDownloads(
        context: Context,
        expenses: List<ExpenseEntity>,
        nowMillis: Long = System.currentTimeMillis(),
    ): JsonlExportResult {
        val stamp = timestamp(nowMillis)
        return writeToDownloads(
            context = context,
            fileName = "handled_expenses_$stamp.json",
            mimeType = "application/json",
            payload = formatExpensesJson(expenses),
            recordCount = expenses.size,
        )
    }

    private fun timestamp(nowMillis: Long): String =
        DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.US)
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(nowMillis))

    private fun writeToDownloads(
        context: Context,
        fileName: String,
        mimeType: String,
        payload: String,
        recordCount: Int,
    ): JsonlExportResult {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return JsonlExportResult(false, "", 0, "Could not create file in Downloads.")
                resolver.openOutputStream(uri)?.use { out ->
                    out.write(payload.toByteArray(Charsets.UTF_8))
                }
                resolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                    null,
                    null,
                )
                JsonlExportResult(true, "Downloads/$fileName", recordCount)
            } else {
                @Suppress("DEPRECATION")
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    ?.takeIf { it.exists() || it.mkdirs() }
                    ?: context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                    ?: context.filesDir
                val target = File(dir, fileName)
                target.writeText(payload, Charsets.UTF_8)
                JsonlExportResult(true, target.absolutePath, recordCount)
            }
        } catch (t: Throwable) {
            JsonlExportResult(false, "", 0, t.message ?: "Export failed")
        }
    }

    internal fun escapeCsv(raw: String): String {
        val needsQuotes = raw.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuotes) {
            "\"${raw.replace("\"", "\"\"")}\""
        } else {
            raw
        }
    }
}
