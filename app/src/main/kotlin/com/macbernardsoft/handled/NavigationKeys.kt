package com.macbernardsoft.handled

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable data object Onboarding : NavKey

@Serializable data object Main : NavKey

@Serializable data object Diagnostics : NavKey

@Serializable data object DebugSignals : NavKey

@Serializable data object Corrections : NavKey
