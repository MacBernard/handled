package com.macbernardsoft.handled.records

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.macbernardsoft.handled.data.DatabaseKeyManager
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.data.VaultFileEntity
import java.io.File
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Prompt G3: Encrypted Files Vault.
 * Stores user-attached contracts, receipts, and PDFs encrypted with AES-256-GCM inside
 * app-private storage (`filesDir/vault/`), backed by the Keystore-wrapped master key.
 */
class VaultStorageManager(private val context: Context) {
    private val appContext = context.applicationContext
    private val vaultDir: File
        get() = File(appContext.filesDir, VAULT_DIR_NAME).apply { mkdirs() }
    private val previewDir: File
        get() = File(appContext.cacheDir, PREVIEW_DIR_NAME).apply { mkdirs() }

    private fun vaultKeySpec(): SecretKeySpec {
        val raw = DatabaseKeyManager(appContext).getOrCreatePassphrase()
        return SecretKeySpec(raw, "AES")
    }

    suspend fun importAndEncrypt(
        sourceUri: Uri,
        category: String = "Document",
        linkedActivityId: Long? = null,
        linkedActivityTitle: String? = null,
        fallbackName: String? = null,
    ): VaultFileEntity? {
        val resolver = appContext.contentResolver
        val bytes = runCatching {
            resolver.openInputStream(sourceUri)?.use { it.readBytes() }
        }.getOrNull() ?: return null
        if (bytes.isEmpty()) return null

        val displayName = resolveDisplayName(sourceUri)
            ?: fallbackName
            ?: "document_${System.currentTimeMillis()}"
        val mimeType = resolver.getType(sourceUri) ?: guessMimeType(displayName)
        val encryptedName = "${UUID.randomUUID()}.enc"

        val encryptedBytes = encryptBytes(bytes, vaultKeySpec())
        File(vaultDir, encryptedName).writeBytes(encryptedBytes)

        val entity = VaultFileEntity(
            displayName = displayName,
            mimeType = mimeType,
            encryptedFileName = encryptedName,
            sizeBytes = bytes.size.toLong(),
            category = inferCategory(displayName, mimeType, category),
            linkedActivityId = linkedActivityId,
            linkedActivityTitle = linkedActivityTitle,
            createdAt = System.currentTimeMillis(),
        )
        val id = HandledDatabase.getInstance(appContext).vaultFileDao().insert(entity)
        return entity.copy(id = id)
    }

    fun openDecryptedPreview(entity: VaultFileEntity): Boolean {
        val encryptedFile = File(vaultDir, entity.encryptedFileName)
        if (!encryptedFile.exists()) return false

        return runCatching {
            clearOldPreviews()
            val plainBytes = decryptBytes(encryptedFile.readBytes(), vaultKeySpec())
            val safeName = entity.displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val tempFile = File(previewDir, safeName)
            tempFile.writeBytes(plainBytes)

            val uri = FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                tempFile,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, entity.mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(Intent.createChooser(intent, "Open ${entity.displayName}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            true
        }.getOrDefault(false)
    }

    suspend fun deleteVaultFile(entity: VaultFileEntity) {
        runCatching { File(vaultDir, entity.encryptedFileName).delete() }
        HandledDatabase.getInstance(appContext).vaultFileDao().deleteById(entity.id)
    }

    fun clearOldPreviews() {
        runCatching {
            previewDir.listFiles()?.forEach { it.delete() }
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun guessMimeType(name: String): String = when {
        name.endsWith(".pdf", ignoreCase = true) -> "application/pdf"
        name.endsWith(".png", ignoreCase = true) -> "image/png"
        name.endsWith(".jpg", ignoreCase = true) || name.endsWith(".jpeg", ignoreCase = true) -> "image/jpeg"
        else -> "application/octet-stream"
    }

    private fun inferCategory(name: String, mime: String, defaultCategory: String): String = when {
        defaultCategory == "Receipt" -> "Receipt"
        mime == "application/pdf" || name.endsWith(".pdf", ignoreCase = true) -> "PDF"
        name.contains("contract", ignoreCase = true) || name.contains("agreement", ignoreCase = true) -> "Contract"
        name.contains("receipt", ignoreCase = true) || name.contains("invoice", ignoreCase = true) -> "Receipt"
        else -> defaultCategory
    }

    companion object {
        private const val VAULT_DIR_NAME = "vault"
        private const val PREVIEW_DIR_NAME = "vault_preview"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_LENGTH_BYTES = 12
        private const val GCM_TAG_BITS = 128

        fun encryptBytes(plain: ByteArray, key: SecretKeySpec): ByteArray {
            val iv = ByteArray(IV_LENGTH_BYTES).also { SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            val encrypted = cipher.doFinal(plain)
            return iv + encrypted
        }

        fun decryptBytes(payload: ByteArray, key: SecretKeySpec): ByteArray {
            require(payload.size > IV_LENGTH_BYTES) { "Invalid encrypted vault payload" }
            val iv = payload.copyOfRange(0, IV_LENGTH_BYTES)
            val ciphertext = payload.copyOfRange(IV_LENGTH_BYTES, payload.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            return cipher.doFinal(ciphertext)
        }
    }
}
