package com.macbernardsoft.handled.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.macbernardsoft.handled.DebugSignals
import com.macbernardsoft.handled.Diagnostics
import com.macbernardsoft.handled.R
import com.macbernardsoft.handled.data.DefaultDataRepository
import com.macbernardsoft.handled.data.OnboardingPreferences
import com.macbernardsoft.handled.signals.HandledPermissionInspector
import com.macbernardsoft.handled.signals.PRIVACY_PROMISE_VERBATIM
import com.macbernardsoft.handled.ui.theme.HandledTheme

@Composable
fun MainScreen(
    onItemClick: (NavKey) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MainScreenViewModel = viewModel { MainScreenViewModel(DefaultDataRepository()) },
) {
    val context = LocalContext.current
    val preferences = remember(context) { OnboardingPreferences(context) }
    var snapshot by remember {
        mutableStateOf(
            HandledPermissionInspector.inspect(context, preferences.getSkippedPermissions()),
        )
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        snapshot = HandledPermissionInspector.inspect(context, preferences.getSkippedPermissions())
    }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    when (val state = uiState) {
        MainScreenUiState.Loading -> {
            Box(
                modifier = modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        }
        is MainScreenUiState.Success -> {
            MainScreen(
                data = state.data,
                isDegraded = snapshot.isDegraded,
                missingPermissionsCount = snapshot.missingCount,
                onOpenDiagnostics = { onItemClick(Diagnostics) },
                onOpenDebugSignals = { onItemClick(DebugSignals) },
                modifier = modifier,
            )
        }
        is MainScreenUiState.Error -> {
            Text("Error loading data: ${state.throwable.message}")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MainScreen(
    data: List<String>,
    modifier: Modifier = Modifier,
    isDegraded: Boolean = false,
    missingPermissionsCount: Int = 0,
    onOpenDiagnostics: () -> Unit = {},
    onOpenDebugSignals: () -> Unit = {},
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    TextButton(onClick = onOpenDiagnostics) {
                        Text("Diagnostics")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (isDegraded) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                ),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (isDegraded) {
                            "Running in degraded mode"
                        } else {
                            "Offline and ready"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isDegraded) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                    )
                    Text(
                        text = if (isDegraded) {
                            "$missingPermissionsCount permission(s) are not active. Open Diagnostics to see what is degraded and fix it."
                        } else {
                            "All permissions are active. Zero-entry signal capture and scheduling will appear here."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isDegraded) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                    )
                    Button(onClick = onOpenDiagnostics) {
                        Text(if (isDegraded) "Open Diagnostics" else "View Permission Diagnostics")
                    }
                }
            }

            Button(
                onClick = onOpenDebugSignals,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Debug: Last 50 Captured Signals")
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
            ) {
                Text(
                    text = PRIVACY_PROMISE_VERBATIM,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }

            if (data.isNotEmpty() && data.firstOrNull() != "Android") {
                data.forEach { Greeting(it) }
            }
        }
    }
}

@Composable
fun Greeting(name: String, modifier: Modifier = Modifier) {
    Text(
        text = "Hello $name!",
        modifier = modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        style = MaterialTheme.typography.bodyLarge,
    )
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
fun MainScreenPreview() {
    HandledTheme {
        MainScreen(
            data = emptyList(),
            isDegraded = true,
            missingPermissionsCount = 2,
        )
    }
}
