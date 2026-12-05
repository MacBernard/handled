package com.macbernardsoft.handled.ui.corrections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.macbernardsoft.handled.data.ExtractionLogEntity
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.extract.PrecisionAnalytics
import com.macbernardsoft.handled.ui.components.HandledCard
import com.macbernardsoft.handled.ui.components.HandledChip
import com.macbernardsoft.handled.ui.components.HandledPrimaryButton
import com.macbernardsoft.handled.ui.components.HandledSecondaryButton
import com.macbernardsoft.handled.ui.theme.ConfidenceHighDot
import com.macbernardsoft.handled.ui.theme.ConfidenceLowDot
import com.macbernardsoft.handled.ui.theme.FlagshipError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Prompt P1 #4: Corrections screen under Settings.
 * Two lists:
 * 1) "Caught that was not wanted" — one-tap "Teach: never for this sender"
 * 2) "Missed that should have been caught" — one-tap "Teach: always for this sender"
 * Both write strong evidence directly into `extraction_log` for the P1 trust model.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CorrectionsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember(context) { HandledDatabase.tryGetInstance(context) }
    val logs by remember(db) { db?.extractionLogDao()?.observeLatest(200) }
        ?.collectAsStateWithLifecycle(initialValue = emptyList())
        ?: remember { mutableStateOf(emptyList()) }
    var lastTaughtBanner by remember { mutableStateOf<String?>(null) }

    val caughtNotWanted = remember(logs) {
        logs.filter {
            it.outcome in setOf(
                ExtractionLogEntity.OUTCOME_VETOED,
                ExtractionLogEntity.OUTCOME_PROVISIONAL,
                ExtractionLogEntity.OUTCOME_CONFIRMED,
            ) && it.sender.isNotBlank()
        }.take(25)
    }

    val missedShouldHaveCaught = remember(logs) {
        logs.filter {
            it.outcome in setOf(
                ExtractionLogEntity.OUTCOME_IGNORED,
                ExtractionLogEntity.OUTCOME_MANUAL_CAPTURE,
            ) && it.sender.isNotBlank()
        }.take(25)
    }

    fun teachSender(log: ExtractionLogEntity, always: Boolean) {
        if (db == null) return
        scope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            db.extractionLogDao().insert(
                ExtractionLogEntity(
                    signalId = log.signalId,
                    packageName = log.packageName,
                    sender = log.sender,
                    inputText = log.inputText.take(160),
                    engineName = "p1_user_correction",
                    candidatePerson = log.sender,
                    candidateAction = log.candidateAction.ifBlank { log.inputText.take(60) },
                    candidateDateTime = log.candidateDateTime,
                    confidence = if (always) 1.0f else 0.0f,
                    tier = if (always) "TEACH_ALWAYS" else "TEACH_NEVER",
                    outcome = if (always) {
                        ExtractionLogEntity.OUTCOME_TEACH_ALWAYS
                    } else {
                        ExtractionLogEntity.OUTCOME_TEACH_NEVER
                    },
                    reasoning = if (always) {
                        "User taught: always prioritize ${log.sender} (+${PrecisionAnalytics.MAX_TRUST_WEIGHT})."
                    } else {
                        "User taught: never raise for ${log.sender} (-${PrecisionAnalytics.MAX_TRUST_WEIGHT})."
                    },
                    scheduledEntryId = log.scheduledEntryId,
                    createdAt = now,
                ),
            )
        }
        lastTaughtBanner = if (always) {
            "Taught Handled to prioritize ${log.sender} (+0.15 trust boost)."
        } else {
            "Taught Handled to suppress ${log.sender} (-0.15 trust penalty)."
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Corrections", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Text("Back", color = MaterialTheme.colorScheme.onSurface)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!lastTaughtBanner.isNullOrBlank()) {
                item(key = "taught_banner") {
                    HandledCard(borderColor = MaterialTheme.colorScheme.primary) {
                        Text(
                            text = lastTaughtBanner.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            item(key = "hdr_caught_unwanted") {
                Text(
                    text = "Caught that was not wanted",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Teach Handled to fade out noisy senders instead of nagging you.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (caughtNotWanted.isEmpty()) {
                item(key = "empty_unwanted") {
                    HandledCard {
                        Text(
                            text = "No raised or vetoed signals yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(caughtNotWanted, key = { "unwanted_${it.id}" }) { log ->
                    HandledCard(contentPadding = 16.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            HandledChip(
                                text = "${log.sender} · ${log.packageName.substringAfterLast('.')}",
                                dotColor = if (log.outcome == ExtractionLogEntity.OUTCOME_VETOED) FlagshipError else ConfidenceLowDot,
                            )
                            HandledChip(text = "${(log.confidence * 100f).roundToInt()}%")
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = log.inputText.ifBlank { log.candidateAction },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Why caught (${log.engineName}): ${log.reasoning.ifBlank { log.outcome }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        HandledSecondaryButton(
                            text = "Teach: never for this sender",
                            onClick = { teachSender(log, always = false) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            item(key = "hdr_missed") {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Missed that should have been caught",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Teach Handled to boost trusted senders so they skip Review.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (missedShouldHaveCaught.isEmpty()) {
                item(key = "empty_missed") {
                    HandledCard {
                        Text(
                            text = "No ignored or manual-capture signals logged yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(missedShouldHaveCaught, key = { "missed_${it.id}" }) { log ->
                    HandledCard(contentPadding = 16.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            HandledChip(
                                text = "${log.sender} · ${log.packageName.substringAfterLast('.')}",
                                dotColor = ConfidenceHighDot,
                            )
                            HandledChip(text = "${(log.confidence * 100f).roundToInt()}%")
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = log.inputText.ifBlank { log.candidateAction },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Why missed (${log.engineName}): ${log.reasoning.ifBlank { log.outcome }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        HandledPrimaryButton(
                            text = "Teach: always for this sender",
                            onClick = { teachSender(log, always = true) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            item(key = "bottom_pad") {
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }
}
