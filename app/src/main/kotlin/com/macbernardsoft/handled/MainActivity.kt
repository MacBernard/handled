package com.macbernardsoft.handled

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.macbernardsoft.handled.data.DatabaseKeyLostException
import com.macbernardsoft.handled.data.HandledDatabase
import com.macbernardsoft.handled.ui.components.HandledCard
import com.macbernardsoft.handled.ui.components.HandledPrimaryButton
import com.macbernardsoft.handled.ui.theme.FlagshipError
import com.macbernardsoft.handled.ui.theme.HandledTheme

class MainActivity : ComponentActivity() {
    private var pendingEditEntryId by mutableStateOf<Long?>(null)
    private var pendingConflictEntryId by mutableStateOf<Long?>(null)
    private var pendingDetailEntryId by mutableStateOf<Long?>(null)
    private var pendingConfirmProvisionalEntryId by mutableStateOf<Long?>(null)
    private var pendingPreAlarmEntryId by mutableStateOf<Long?>(null)
    private var pendingPreAlarmOffset by mutableStateOf(30)
    private var pendingPreAlarmFiredAt by mutableStateOf(0L)
    private var openQuickCapture by mutableStateOf(false)
    private var openRecordsDigest by mutableStateOf(false)
    private var databaseKeyLostError by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        consumeLaunchIntent(intent)

        // Prompt H3: Verify database key before mounting UI; NEVER silently wipe an existing DB.
        try {
            HandledDatabase.getInstance(this)
            databaseKeyLostError = null
        } catch (e: DatabaseKeyLostException) {
            databaseKeyLostError = e.message
                ?: "Your local encryption key could not be unlocked while an existing database file is present."
        }

        enableEdgeToEdge()
        setContent {
            HandledTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    val keyError = databaseKeyLostError
                    if (keyError != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            HandledCard(borderColor = FlagshipError.copy(alpha = 0.6f)) {
                                Text(
                                    text = "Encrypted database locked",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = FlagshipError,
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = keyError,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "Handled stopped rather than silently creating a blank database. Your encrypted database file is untouched on this device. Restart the phone and retry unlock; if the Keystore key was permanently cleared by a system reset, you can explicitly reset storage below.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                HandledPrimaryButton(
                                    text = "Retry unlock",
                                    onClick = {
                                        try {
                                            HandledDatabase.getInstance(this@MainActivity)
                                            databaseKeyLostError = null
                                        } catch (e: DatabaseKeyLostException) {
                                            databaseKeyLostError = e.message
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    } else {
                        MainNavigation(
                            pendingEditEntryId = pendingEditEntryId,
                            onClearPendingEdit = { pendingEditEntryId = null },
                            pendingConflictEntryId = pendingConflictEntryId,
                            onClearPendingConflict = { pendingConflictEntryId = null },
                            pendingDetailEntryId = pendingDetailEntryId,
                            onClearPendingDetail = { pendingDetailEntryId = null },
                            pendingConfirmProvisionalEntryId = pendingConfirmProvisionalEntryId,
                            onClearPendingConfirmProvisional = { pendingConfirmProvisionalEntryId = null },
                            pendingPreAlarmEntryId = pendingPreAlarmEntryId,
                            pendingPreAlarmOffsetMinutes = pendingPreAlarmOffset,
                            pendingPreAlarmFiredAtMillis = pendingPreAlarmFiredAt,
                            onClearPendingPreAlarm = { pendingPreAlarmEntryId = null },
                            openQuickCapture = openQuickCapture,
                            onClearQuickCapture = { openQuickCapture = false },
                            openRecordsDigest = openRecordsDigest,
                            onClearOpenRecordsDigest = { openRecordsDigest = false },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeLaunchIntent(intent)
    }

    private fun consumeLaunchIntent(intent: Intent?) {
        if (intent == null) return
        val editId = intent.getLongExtra(EXTRA_EDIT_ENTRY_ID, -1L)
        if (editId > 0L) pendingEditEntryId = editId

        val conflictId = intent.getLongExtra(EXTRA_CONFLICT_ENTRY_ID, -1L)
        if (conflictId > 0L) pendingConflictEntryId = conflictId

        val detailId = intent.getLongExtra(EXTRA_DETAIL_ENTRY_ID, -1L)
        if (detailId > 0L) pendingDetailEntryId = detailId

        val confirmProvisionalId = intent.getLongExtra(EXTRA_CONFIRM_PROVISIONAL_ENTRY_ID, -1L)
        if (confirmProvisionalId > 0L) {
            pendingConfirmProvisionalEntryId = confirmProvisionalId
            // Prompt H2: Allow full-screen confirmation prompt to surface on a locked screen.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                setShowWhenLocked(true)
                setTurnScreenOn(true)
            }
        }

        val preAlarmId = intent.getLongExtra(EXTRA_PRE_ALARM_ENTRY_ID, -1L)
        if (preAlarmId > 0L) {
            pendingPreAlarmEntryId = preAlarmId
            pendingPreAlarmOffset = intent.getIntExtra(EXTRA_PRE_ALARM_OFFSET, 30)
            pendingPreAlarmFiredAt = intent.getLongExtra(EXTRA_PRE_ALARM_FIRED_AT, System.currentTimeMillis())
            // Prompt S1: Wake sleeping/locked screen with executive-dark full-screen activity alarm card.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                setShowWhenLocked(true)
                setTurnScreenOn(true)
            }
        }

        if (intent.getBooleanExtra(EXTRA_OPEN_QUICK_CAPTURE, false)) {
            openQuickCapture = true
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_RECORDS_DIGEST, false)) {
            openRecordsDigest = true
        }
    }

    companion object {
        const val EXTRA_EDIT_ENTRY_ID = "com.macbernardsoft.handled.EXTRA_EDIT_ENTRY_ID"
        const val EXTRA_CONFLICT_ENTRY_ID = "com.macbernardsoft.handled.EXTRA_CONFLICT_ENTRY_ID"
        const val EXTRA_DETAIL_ENTRY_ID = "com.macbernardsoft.handled.EXTRA_DETAIL_ENTRY_ID"
        const val EXTRA_CONFIRM_PROVISIONAL_ENTRY_ID = "com.macbernardsoft.handled.EXTRA_CONFIRM_PROVISIONAL_ENTRY_ID"
        const val EXTRA_PRE_ALARM_ENTRY_ID = "com.macbernardsoft.handled.EXTRA_PRE_ALARM_ENTRY_ID"
        const val EXTRA_PRE_ALARM_OFFSET = "com.macbernardsoft.handled.EXTRA_PRE_ALARM_OFFSET"
        const val EXTRA_PRE_ALARM_FIRED_AT = "com.macbernardsoft.handled.EXTRA_PRE_ALARM_FIRED_AT"
        const val EXTRA_OPEN_QUICK_CAPTURE = "com.macbernardsoft.handled.EXTRA_OPEN_QUICK_CAPTURE"
        const val EXTRA_OPEN_RECORDS_DIGEST = "com.macbernardsoft.handled.EXTRA_OPEN_RECORDS_DIGEST"
    }
}
