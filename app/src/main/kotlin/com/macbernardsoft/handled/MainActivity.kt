package com.macbernardsoft.handled

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.macbernardsoft.handled.ui.theme.HandledTheme

class MainActivity : ComponentActivity() {
    private var pendingEditEntryId by mutableStateOf<Long?>(null)
    private var openQuickCapture by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        consumeLaunchIntent(intent)

        enableEdgeToEdge()
        setContent {
            HandledTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    MainNavigation(
                        pendingEditEntryId = pendingEditEntryId,
                        onClearPendingEdit = { pendingEditEntryId = null },
                        openQuickCapture = openQuickCapture,
                        onClearQuickCapture = { openQuickCapture = false },
                    )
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
        if (editId > 0L) {
            pendingEditEntryId = editId
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_QUICK_CAPTURE, false)) {
            openQuickCapture = true
        }
    }

    companion object {
        const val EXTRA_EDIT_ENTRY_ID = "com.macbernardsoft.handled.EXTRA_EDIT_ENTRY_ID"
        const val EXTRA_OPEN_QUICK_CAPTURE = "com.macbernardsoft.handled.EXTRA_OPEN_QUICK_CAPTURE"
    }
}
