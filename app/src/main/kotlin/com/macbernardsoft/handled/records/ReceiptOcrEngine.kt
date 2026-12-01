package com.macbernardsoft.handled.records

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume

/**
 * Prompt G3: 100% on-device receipt OCR using the bundled ML Kit Latin model.
 * Zero network calls (INTERNET permission is removed from the merged manifest).
 */
object ReceiptOcrEngine {
    fun createTempCaptureUri(context: Context): Pair<File, Uri> {
        val dir = File(context.cacheDir, "receipt_captures").apply { mkdirs() }
        val file = File(dir, "receipt_${UUID.randomUUID()}.jpg")
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        return file to uri
    }

    suspend fun recognizeText(context: Context, imageUri: Uri): String {
        val inputImage = runCatching {
            InputImage.fromFilePath(context, imageUri)
        }.getOrNull() ?: return ""

        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            suspendCancellableCoroutine { cont ->
                recognizer.process(inputImage)
                    .addOnSuccessListener { result ->
                        if (cont.isActive) cont.resume(result.text.orEmpty())
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume("")
                    }
            }
        } finally {
            runCatching { recognizer.close() }
        }
    }
}
