package com.macbernardsoft.handled.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.macbernardsoft.handled.data.CapturedSignalEntity
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.records.ReceiptOcrEngine
import com.macbernardsoft.handled.records.ReceiptParser
import com.macbernardsoft.handled.schedule.QuickCaptureMatcher
import com.macbernardsoft.handled.ui.theme.ConfidenceHighDot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ReceiptCaptureSubmission(
    val merchant: String,
    val amountCents: Long,
    val currency: String,
    val expenseDateMillis: Long,
    val category: String,
    val rawOcrText: String,
    val notes: String,
    val receiptImageUri: Uri?,
    val saveToVault: Boolean,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickCaptureDialog(
    initialReceiptMode: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (title: String, person: String, scheduledForMillis: Long, linkedSignal: CapturedSignalEntity?) -> Unit,
    onSaveReceipt: (ReceiptCaptureSubmission) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val zone = remember { ZoneId.systemDefault() }
    val now = remember { ZonedDateTime.now(zone) }
    val defaultTime = remember(now) { now.plusHours(1) }

    var isReceiptMode by remember(initialReceiptMode) { mutableStateOf(initialReceiptMode) }

    // Commitment capture state
    var title by remember { mutableStateOf("") }
    var person by remember { mutableStateOf("") }
    var dayOffset by remember { mutableIntStateOf(0) }
    var recentSignals by remember { mutableStateOf<List<CapturedSignalEntity>>(emptyList()) }

    val timePickerState = rememberTimePickerState(
        initialHour = defaultTime.hour,
        initialMinute = defaultTime.minute,
        is24Hour = false,
    )

    // Prompt G3: Photo receipt OCR state
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var capturedReceiptUri by remember { mutableStateOf<Uri?>(null) }
    var isRunningOcr by remember { mutableStateOf(false) }
    var ocrStatus by remember { mutableStateOf<String?>(null) }
    var rawOcrText by remember { mutableStateOf("") }
    var merchant by remember { mutableStateOf("") }
    var amountInput by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf("NGN") }
    var category by remember { mutableStateOf("Other") }
    var expenseDateMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var expenseNotes by remember { mutableStateOf("") }
    var saveToVault by remember { mutableStateOf(true) }

    fun runReceiptOcr(uri: Uri) {
        capturedReceiptUri = uri
        isRunningOcr = true
        ocrStatus = "Reading receipt on-device…"
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                ReceiptOcrEngine.recognizeText(context, uri)
            }
            val parsed = ReceiptParser.parse(text)
            rawOcrText = parsed.rawText
            if (parsed.merchant.isNotBlank() && parsed.merchant != "Receipt") {
                merchant = parsed.merchant
            }
            if (parsed.amountCents > 0L) {
                amountInput = String.format(Locale.US, "%.2f", parsed.amountCents / 100.0)
            }
            currency = parsed.currency
            category = parsed.categoryGuess
            expenseDateMillis = parsed.expenseDateMillis
            isRunningOcr = false
            ocrStatus = if (text.isBlank()) {
                "No readable text detected — you can type the receipt details below."
            } else {
                "Extracted on-device (${parsed.categoryGuess}). Review and tap Save."
            }
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            runReceiptOcr(uri)
        }
    }

    val pickImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            runReceiptOcr(uri)
        }
    }

    LaunchedEffect(Unit) {
        val since = System.currentTimeMillis() - (72L * 60L * 60L * 1000L)
        recentSignals = withContext(Dispatchers.IO) {
            HandledDatabase.getInstance(context).capturedSignalDao().getRecentSince(since, limit = 50)
        }
    }

    val matchedSignal = remember(person, title, recentSignals) {
        QuickCaptureMatcher.findBestMatchingSignal(person, title, recentSignals)
    }

    val receiptDateLabel = remember(expenseDateMillis) {
        DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
            .withZone(zone)
            .format(Instant.ofEpochMilli(expenseDateMillis))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = {
            Text(
                text = if (isReceiptMode) "Quick capture · Receipt OCR" else "Quick capture",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HandledChip(
                        text = "Commitment",
                        dotColor = if (!isReceiptMode) ConfidenceHighDot else null,
                        onClick = { isReceiptMode = false },
                    )
                    HandledChip(
                        text = "Receipt (OCR)",
                        dotColor = if (isReceiptMode) ConfidenceHighDot else null,
                        onClick = { isReceiptMode = true },
                    )
                }

                if (!isReceiptMode) {
                    Text(
                        text = "Logs a missed commitment by hand and links it back to a recent notification when found.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("What is the commitment?") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = person,
                        onValueChange = { person = it },
                        label = { Text("Person (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (matchedSignal != null) {
                        HandledCard(contentPadding = 12.dp, cornerRadius = 16.dp) {
                            Text(
                                text = "Linked to recent signal #${matchedSignal.id} (${matchedSignal.sender})",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = matchedSignal.text,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(selected = dayOffset == 0, onClick = { dayOffset = 0 }, label = { Text("Today") })
                        FilterChip(selected = dayOffset == 1, onClick = { dayOffset = 1 }, label = { Text("Tomorrow") })
                    }

                    TimePicker(state = timePickerState)
                } else {
                    Text(
                        text = "Snap or pick a receipt photo. On-device OCR extracts merchant, date, total, and category — nothing leaves your phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HandledPrimaryButton(
                            text = "Snap photo",
                            onClick = {
                                val (_, uri) = ReceiptOcrEngine.createTempCaptureUri(context)
                                pendingCameraUri = uri
                                takePictureLauncher.launch(uri)
                            },
                            modifier = Modifier.weight(1f),
                        )
                        HandledSecondaryButton(
                            text = "Pick photo",
                            onClick = { pickImageLauncher.launch("image/*") },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    if (isRunningOcr) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.height(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = ocrStatus.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else if (!ocrStatus.isNullOrBlank()) {
                        Text(
                            text = ocrStatus.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    OutlinedTextField(
                        value = merchant,
                        onValueChange = { merchant = it },
                        label = { Text("Merchant") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = amountInput,
                        onValueChange = { amountInput = it },
                        label = { Text("Total amount ($currency)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf("NGN", "USD", "GBP", "EUR").forEach { cur ->
                            HandledChip(
                                text = cur,
                                dotColor = if (currency == cur) ConfidenceHighDot else null,
                                onClick = { currency = cur },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ReceiptParser.CATEGORIES.forEach { cat ->
                            HandledChip(
                                text = cat,
                                dotColor = if (category == cat) ConfidenceHighDot else null,
                                onClick = { category = cat },
                            )
                        }
                    }

                    Text(
                        text = "Detected date: $receiptDateLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    OutlinedTextField(
                        value = expenseNotes,
                        onValueChange = { expenseNotes = it },
                        label = { Text("Notes (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (capturedReceiptUri != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(top = 2.dp),
                        ) {
                            Checkbox(
                                checked = saveToVault,
                                onCheckedChange = { saveToVault = it },
                            )
                            Text(
                                text = "Encrypt and save receipt photo in Files Vault",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                }
            }
        },
        confirmButton = {
            if (!isReceiptMode) {
                TextButton(
                    enabled = title.trim().isNotEmpty(),
                    onClick = {
                        val targetDate = LocalDate.now(zone).plusDays(dayOffset.toLong())
                        val millis = ZonedDateTime.of(
                            targetDate,
                            LocalTime.of(timePickerState.hour, timePickerState.minute),
                            zone,
                        ).toInstant().toEpochMilli()
                        onSave(
                            title.trim(),
                            person.trim().ifEmpty { matchedSignal?.sender ?: "Self" },
                            millis,
                            matchedSignal,
                        )
                    },
                ) {
                    Text("Save")
                }
            } else {
                TextButton(
                    enabled = !isRunningOcr && merchant.trim().isNotEmpty(),
                    onClick = {
                        onSaveReceipt(
                            ReceiptCaptureSubmission(
                                merchant = merchant.trim(),
                                amountCents = ReceiptParser.parseUserAmountToCents(amountInput),
                                currency = currency,
                                expenseDateMillis = expenseDateMillis,
                                category = category,
                                rawOcrText = rawOcrText,
                                notes = expenseNotes.trim(),
                                receiptImageUri = capturedReceiptUri,
                                saveToVault = saveToVault && capturedReceiptUri != null,
                            ),
                        )
                    },
                ) {
                    Text("Save expense")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
