package com.macbernardsoft.handled.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.macbernardsoft.handled.data.CapturedSignalEntity
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.schedule.QuickCaptureMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickCaptureDialog(
    onDismiss: () -> Unit,
    onSave: (title: String, person: String, scheduledForMillis: Long, linkedSignal: CapturedSignalEntity?) -> Unit,
) {
    val context = LocalContext.current
    val zone = remember { ZoneId.systemDefault() }
    val now = remember { ZonedDateTime.now(zone) }
    val defaultTime = remember(now) { now.plusHours(1) }

    var title by remember { mutableStateOf("") }
    var person by remember { mutableStateOf("") }
    var dayOffset by remember { mutableIntStateOf(0) }
    var recentSignals by remember { mutableStateOf<List<CapturedSignalEntity>>(emptyList()) }

    val timePickerState = rememberTimePickerState(
        initialHour = defaultTime.hour,
        initialMinute = defaultTime.minute,
        is24Hour = false,
    )

    LaunchedEffect(Unit) {
        val since = System.currentTimeMillis() - (72L * 60L * 60L * 1000L)
        recentSignals = withContext(Dispatchers.IO) {
            HandledDatabase.getInstance(context).capturedSignalDao().getRecentSince(since, limit = 50)
        }
    }

    val matchedSignal = remember(person, title, recentSignals) {
        QuickCaptureMatcher.findBestMatchingSignal(person, title, recentSignals)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quick capture (backup)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Linked to recent signal #${matchedSignal.id} (${matchedSignal.sender})",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Text(
                                text = matchedSignal.text,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 2,
                            )
                        }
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
            }
        },
        confirmButton = {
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
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
