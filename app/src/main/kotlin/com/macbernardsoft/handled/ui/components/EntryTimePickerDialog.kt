package com.macbernardsoft.handled.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntryTimePickerDialog(
    entry: ScheduledEntryEntity,
    onDismiss: () -> Unit,
    onConfirmNewTime: (Long) -> Unit,
) {
    val zone = remember { ZoneId.systemDefault() }
    val initialZdt = remember(entry.scheduledFor) {
        Instant.ofEpochMilli(entry.scheduledFor).atZone(zone)
    }
    val today = remember { LocalDate.now(zone) }
    val initialDayOffset = remember(initialZdt, today) {
        when (initialZdt.toLocalDate()) {
            today -> 0
            today.plusDays(1) -> 1
            else -> 2
        }
    }

    var dayOffset by remember(entry.id) { mutableIntStateOf(initialDayOffset) }
    val timePickerState = rememberTimePickerState(
        initialHour = initialZdt.hour,
        initialMinute = initialZdt.minute,
        is24Hour = false,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change time · ${entry.person}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = dayOffset == 0,
                        onClick = { dayOffset = 0 },
                        label = { Text("Today") },
                    )
                    FilterChip(
                        selected = dayOffset == 1,
                        onClick = { dayOffset = 1 },
                        label = { Text("Tomorrow") },
                    )
                    FilterChip(
                        selected = dayOffset == 2,
                        onClick = { dayOffset = 2 },
                        label = { Text("+2 days") },
                    )
                }
                TimePicker(state = timePickerState)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val targetDate = when (dayOffset) {
                        0 -> today
                        1 -> today.plusDays(1)
                        else -> if (initialDayOffset == 2) initialZdt.toLocalDate() else today.plusDays(2)
                    }
                    val targetMillis = ZonedDateTime.of(
                        targetDate,
                        LocalTime.of(timePickerState.hour, timePickerState.minute),
                        zone,
                    ).toInstant().toEpochMilli()
                    onConfirmNewTime(targetMillis)
                },
            ) {
                Text("Save & confirm")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
