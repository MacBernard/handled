package com.macbernardsoft.handled

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.macbernardsoft.handled.data.OnboardingPreferences
import com.macbernardsoft.handled.ui.debug.DebugSignalsScreen
import com.macbernardsoft.handled.ui.diagnostics.DiagnosticsScreen
import com.macbernardsoft.handled.ui.main.MainScreen
import com.macbernardsoft.handled.ui.onboarding.OnboardingScreen

@Composable
fun MainNavigation() {
    val context = LocalContext.current
    val initialKey = remember(context) {
        if (OnboardingPreferences(context).isOnboardingCompleted()) Main else Onboarding
    }
    val backStack = rememberNavBackStack(initialKey)

    NavDisplay(
        backStack = backStack,
        onBack = {
            if (backStack.size > 1) {
                backStack.removeLastOrNull()
            }
        },
        entryProvider = entryProvider {
            entry<Onboarding> {
                OnboardingScreen(
                    onFinished = {
                        backStack.clear()
                        backStack.add(Main)
                    },
                )
            }
            entry<Main> {
                MainScreen(
                    onItemClick = { navKey ->
                        if (backStack.lastOrNull() != navKey) {
                            backStack.add(navKey)
                        }
                    },
                )
            }
            entry<Diagnostics> {
                DiagnosticsScreen(
                    onBack = {
                        if (backStack.size > 1) {
                            backStack.removeLastOrNull()
                        }
                    },
                    onRestartOnboarding = {
                        backStack.clear()
                        backStack.add(Onboarding)
                    },
                )
            }
            entry<DebugSignals> {
                DebugSignalsScreen(
                    onBack = {
                        if (backStack.size > 1) {
                            backStack.removeLastOrNull()
                        }
                    },
                )
            }
        },
    )
}
