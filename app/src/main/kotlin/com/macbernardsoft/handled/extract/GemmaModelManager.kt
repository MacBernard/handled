package com.macbernardsoft.handled.extract

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.macbernardsoft.handled.data.HandledSettingsStore
import java.io.File
import java.security.MessageDigest
import java.util.Locale

data class DeviceRamCheck(
    val eligible: Boolean,
    val maxHeapMb: Long,
    val totalDeviceRamMb: Long,
    val explanation: String,
)

data class InstalledGemmaModel(
    val filePath: String,
    val displayName: String,
    val sizeBytes: Long,
    val sha256Hex: String,
    val importedAtMillis: Long,
)

data class ModelImportResult(
    val success: Boolean,
    val installedModel: InstalledGemmaModel? = null,
    val errorMessage: String? = null,
)

/**
 * Prompt R1: Manages the local Gemma 2 2B IT (int4 quantized) model file inside app-private
 * storage (`filesDir/models/`), checking Runtime.maxMemory + device RAM before enabling
 * and verifying SHA-256 checksum on user-directed import.
 *
 * Handled remains 100% offline (zero INTERNET permission): the user fetches the official
 * Gemma 2 2B IT int4 `.task` / `.bin` model in their browser (with explicit consent & license)
 * and imports it directly into Handled via Android's document picker.
 */
object GemmaModelManager {
    const val MODEL_NAME = "Gemma 2 2B IT (int4 quantized)"
    const val MODEL_SIZE_LABEL = "~1.4 GB"
    const val MODEL_RAM_REQUIREMENT_LABEL = "4 GB+ device RAM (256 MB+ app heap)"
    const val MODEL_FILE_NAME = "gemma2-2b-it-int4.task"
    const val OFFICIAL_MODEL_URL = "https://www.kaggle.com/models/google/gemma-2/tfLite/gemma2-2b-it-cpu-int4"

    const val MIN_RUNTIME_HEAP_MB = 256L
    const val MIN_DEVICE_RAM_MB = 3072L
    private const val MIN_VALID_MODEL_BYTES = 1L * 1024L * 1024L // 1 MB sanity floor

    private const val PREFS_NAME = "handled_gemma_model_meta"
    private const val KEY_SHA256 = "sha256"
    private const val KEY_SIZE_BYTES = "size_bytes"
    private const val KEY_DISPLAY_NAME = "display_name"
    private const val KEY_IMPORTED_AT = "imported_at"
    private const val KEY_LAST_ERROR = "last_runtime_error"

    fun evaluateMemoryEligibility(
        maxHeapBytes: Long,
        totalDeviceRamBytes: Long,
    ): DeviceRamCheck {
        val heapMb = maxHeapBytes / (1024L * 1024L)
        val totalRamMb = totalDeviceRamBytes / (1024L * 1024L)
        val eligible = heapMb >= MIN_RUNTIME_HEAP_MB && (totalRamMb == 0L || totalRamMb >= MIN_DEVICE_RAM_MB)
        val explanation = if (eligible) {
            "This device meets requirements (${totalRamMb} MB RAM, ${heapMb} MB app heap)."
        } else {
            "Insufficient memory for Gemma 2 2B IT (${totalRamMb} MB RAM, ${heapMb} MB heap; needs $MODEL_RAM_REQUIREMENT_LABEL). Handled will keep the fast rules engine active."
        }
        return DeviceRamCheck(
            eligible = eligible,
            maxHeapMb = heapMb,
            totalDeviceRamMb = totalRamMb,
            explanation = explanation,
        )
    }

    fun checkDeviceRam(context: Context): DeviceRamCheck {
        val maxHeapBytes = Runtime.getRuntime().maxMemory()
        val memInfo = ActivityManager.MemoryInfo()
        val am = context.applicationContext.getSystemService(ActivityManager::class.java)
        am?.getMemoryInfo(memInfo)
        return evaluateMemoryEligibility(
            maxHeapBytes = maxHeapBytes,
            totalDeviceRamBytes = memInfo.totalMem,
        )
    }

    fun getInstalledModel(context: Context): InstalledGemmaModel? {
        val appCtx = context.applicationContext
        val file = File(File(appCtx.filesDir, "models"), MODEL_FILE_NAME)
        if (!file.exists() || file.length() < MIN_VALID_MODEL_BYTES) return null
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return InstalledGemmaModel(
            filePath = file.absolutePath,
            displayName = prefs.getString(KEY_DISPLAY_NAME, MODEL_NAME) ?: MODEL_NAME,
            sizeBytes = file.length(),
            sha256Hex = prefs.getString(KEY_SHA256, "").orEmpty(),
            importedAtMillis = prefs.getLong(KEY_IMPORTED_AT, file.lastModified()),
        )
    }

    fun getInstalledModelPath(context: Context): String? = getInstalledModel(context)?.filePath

    fun importAndVerifyModel(
        context: Context,
        sourceUri: Uri,
        expectedSha256Hex: String? = null,
    ): ModelImportResult {
        val appCtx = context.applicationContext
        val ram = checkDeviceRam(appCtx)
        if (!ram.eligible) {
            return ModelImportResult(success = false, errorMessage = ram.explanation)
        }

        val modelsDir = File(appCtx.filesDir, "models").apply { mkdirs() }
        val tempFile = File(modelsDir, "$MODEL_FILE_NAME.tmp")
        val targetFile = File(modelsDir, MODEL_FILE_NAME)

        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            var totalCopied = 0L
            val input = appCtx.contentResolver.openInputStream(sourceUri)
                ?: return ModelImportResult(success = false, errorMessage = "Could not open selected model file.")

            input.use { stream ->
                tempFile.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val read = stream.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        digest.update(buf, 0, read)
                        totalCopied += read
                    }
                }
            }

            if (totalCopied < MIN_VALID_MODEL_BYTES) {
                tempFile.delete()
                return ModelImportResult(
                    success = false,
                    errorMessage = "File is too small (${totalCopied / 1024} KB) to be a valid Gemma .task/.bin model.",
                )
            }

            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            val normalizedExpected = expectedSha256Hex?.trim()?.lowercase(Locale.US).orEmpty()
            if (normalizedExpected.isNotEmpty() && actualSha != normalizedExpected) {
                tempFile.delete()
                return ModelImportResult(
                    success = false,
                    errorMessage = "SHA-256 checksum mismatch. Expected ${normalizedExpected.take(12)}…, got ${actualSha.take(12)}…",
                )
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            val now = System.currentTimeMillis()
            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putString(KEY_SHA256, actualSha)
                .putLong(KEY_SIZE_BYTES, totalCopied)
                .putString(KEY_DISPLAY_NAME, MODEL_NAME)
                .putLong(KEY_IMPORTED_AT, now)
                .remove(KEY_LAST_ERROR)
                .apply()

            HandledSettingsStore(appCtx).setUseOnDeviceModel(true)

            ModelImportResult(
                success = true,
                installedModel = InstalledGemmaModel(
                    filePath = targetFile.absolutePath,
                    displayName = MODEL_NAME,
                    sizeBytes = totalCopied,
                    sha256Hex = actualSha,
                    importedAtMillis = now,
                ),
            )
        } catch (t: Throwable) {
            runCatching { tempFile.delete() }
            ModelImportResult(
                success = false,
                errorMessage = t.message ?: "Model import failed.",
            )
        }
    }

    fun recordAutoDisableReason(context: Context, reason: String) {
        val appCtx = context.applicationContext
        HandledSettingsStore(appCtx).setUseOnDeviceModel(false)
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_ERROR, reason.take(240))
            .apply()
    }

    fun getLastAutoDisableReason(context: Context): String? =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_ERROR, null)

    fun deleteInstalledModel(context: Context) {
        val appCtx = context.applicationContext
        runCatching { File(File(appCtx.filesDir, "models"), MODEL_FILE_NAME).delete() }
        HandledSettingsStore(appCtx).setUseOnDeviceModel(false)
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().clear().apply()
    }

    fun openOfficialDownloadPage(context: Context): Boolean {
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(OFFICIAL_MODEL_URL)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
