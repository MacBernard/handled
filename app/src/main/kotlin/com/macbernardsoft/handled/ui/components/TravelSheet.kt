package com.macbernardsoft.handled.ui.components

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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.macbernardsoft.handled.data.TravelChecklistItemEntity
import com.macbernardsoft.handled.data.TravelItineraryEntity
import com.macbernardsoft.handled.data.TravelLegEntity
import com.macbernardsoft.handled.schedule.HandledNotifier
import com.macbernardsoft.handled.ui.theme.ConfidenceHighDot

enum class TravelSheetTab(val index: Int, val label: String) {
    ITINERARY(0, "Itinerary"),
    HOLDS(1, "Travel holds"),
    CHECKLIST(2, "Prep checklist"),
}

/**
 * Prompt G2: Interactive Travel & Logistics sheet for building structured legs,
 * scheduling traffic-aware AlarmManager holds (including return home), checking off
 * Documents / Tickets / Packing, opening external booking deep links, and routing
 * edits through the F1 reschedule sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TravelLogisticsSheet(
    itinerary: TravelItineraryEntity,
    legs: List<TravelLegEntity>,
    checklist: List<TravelChecklistItemEntity>,
    initialTab: TravelSheetTab = TravelSheetTab.ITINERARY,
    hasLinkedEntryForF1Reschedule: Boolean,
    onDismiss: () -> Unit,
    onSaveDetails: (origin: String, destination: String, isFlight: Boolean) -> Unit,
    onToggleHolds: (Boolean) -> Unit,
    onToggleChecklistItem: (itemId: Long, checked: Boolean) -> Unit,
    onOpenBookingSite: () -> Unit,
    onOpenF1Reschedule: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var activeTab by remember(itinerary.id, initialTab) { mutableIntStateOf(initialTab.index) }
    var origin by remember(itinerary) { mutableStateOf(itinerary.origin) }
    var destination by remember(itinerary) { mutableStateOf(itinerary.destination) }
    var isFlight by remember(itinerary) { mutableStateOf(itinerary.isFlight) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = itinerary.tripTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                HandledChip(text = "Travel", dotColor = ConfidenceHighDot)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TravelSheetTab.entries.forEach { tab ->
                    HandledChip(
                        text = tab.label,
                        dotColor = if (activeTab == tab.index) ConfidenceHighDot else null,
                        onClick = { activeTab = tab.index },
                    )
                }
            }

            when (activeTab) {
                // 0: Structured itinerary & legs
                0 -> {
                    OutlinedTextField(
                        value = origin,
                        onValueChange = { origin = it },
                        label = { Text("Origin") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = destination,
                        onValueChange = { destination = it },
                        label = { Text("Destination") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Flight itinerary",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Adds 90-minute airport check-in buffer & Google Flights deep link.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = isFlight, onCheckedChange = { isFlight = it })
                    }

                    HandledPrimaryButton(
                        text = "Save itinerary & rebuild legs",
                        onClick = { onSaveDetails(origin, destination, isFlight) },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Text(
                        text = "Structured legs",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    legs.forEach { leg ->
                        HandledCard(contentPadding = 14.dp, cornerRadius = 18.dp) {
                            Text(
                                text = leg.label,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Departs ${HandledNotifier.formatHumanTime(leg.departMillis)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Leave by ${HandledNotifier.formatHumanTime(leg.holdTriggerMillis)} (${leg.estimatedDriveMinutes}m drive + ${leg.arrivalBufferMinutes}m buffer)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // 1: Travel holds (AlarmManager per leg including return home)
                1 -> {
                    HandledCard(contentPadding = 16.dp, cornerRadius = 18.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "AlarmManager travel holds",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "One exact hold alarm per leg — including return home — based on peak/off-peak drive time at that hour.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = itinerary.holdsScheduled,
                                onCheckedChange = onToggleHolds,
                            )
                        }
                    }

                    legs.forEach { leg ->
                        HandledCard(contentPadding = 14.dp, cornerRadius = 18.dp) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = leg.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                HandledChip(
                                    text = if (leg.holdScheduled) "Scheduled" else "Off",
                                    dotColor = if (leg.holdScheduled) ConfidenceHighDot else null,
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Hold fires at: ${HandledNotifier.formatHumanTime(leg.holdTriggerMillis)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Est. drive ${leg.estimatedDriveMinutes} min + ${leg.arrivalBufferMinutes} min buffer for ${HandledNotifier.formatHumanTime(leg.departMillis)} departure",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // 2: Prep checklist (Documents, Tickets, Packing)
                else -> {
                    val doneCount = checklist.count { it.checked }
                    Text(
                        text = "$doneCount of ${checklist.size} prep items ready",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    val grouped = checklist.groupBy { it.category }
                    grouped.forEach { (category, items) ->
                        HandledCard(contentPadding = 14.dp, cornerRadius = 18.dp) {
                            Text(
                                text = category,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            items.forEach { item ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = item.checked,
                                        onCheckedChange = { checked ->
                                            onToggleChecklistItem(item.id, checked)
                                        },
                                    )
                                    Text(
                                        text = item.label,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // External booking + F1 reschedule actions
            HandledCard(contentPadding = 14.dp, cornerRadius = 18.dp) {
                Text(
                    text = "Book on merchant site · Handled never transacts",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HandledPrimaryButton(
                        text = if (isFlight) "Book on Google Flights" else "Open booking site",
                        onClick = onOpenBookingSite,
                        modifier = Modifier.weight(1f),
                    )
                    if (hasLinkedEntryForF1Reschedule) {
                        HandledSecondaryButton(
                            text = "Reschedule (F1)",
                            onClick = onOpenF1Reschedule,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Close", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
