package com.macbernardsoft.handled.ui.tabs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.macbernardsoft.handled.data.ScheduledEntryEntity
import com.macbernardsoft.handled.schedule.HandledNotifier
import kotlin.math.roundToInt

@Composable
fun ReviewTab(
    provisionalEntries: List<ScheduledEntryEntity>,
    onConfirm: (ScheduledEntryEntity) -> Unit,
    onChangeTime: (ScheduledEntryEntity) -> Unit,
    onDismissVeto: (ScheduledEntryEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (provisionalEntries.isEmpty()) {
            item(key = "empty_review") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "Nothing waiting for review",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Ambiguous messages (between your provisional and auto-confirm thresholds) appear here for a quick Yes, Change, or Dismiss.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(provisionalEntries, key = { it.id }) { entry ->
                ProvisionalEntryCard(
                    entry = entry,
                    onConfirm = { onConfirm(entry) },
                    onChangeTime = { onChangeTime(entry) },
                    onDismissVeto = { onDismissVeto(entry) },
                )
            }
        }
    }
}

@Composable
private fun ProvisionalEntryCard(
    entry: ScheduledEntryEntity,
    onConfirm: () -> Unit,
    onChangeTime: () -> Unit,
    onDismissVeto: () -> Unit,
) {
    val timeLabel = remember(entry.scheduledFor) {
        HandledNotifier.formatHumanTime(entry.scheduledFor)
    }
    val pct = (entry.confidence * 100f).roundToInt()

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${entry.person}, $timeLabel?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = "$pct%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            Text(
                text = entry.title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = onConfirm) {
                    Text("Yes")
                }
                OutlinedButton(onClick = onChangeTime) {
                    Text("Change")
                }
                TextButton(onClick = onDismissVeto) {
                    Text("Dismiss")
                }
            }
        }
    }
}
