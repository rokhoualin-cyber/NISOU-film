package com.example.core.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Shared launch-time sync flag so the UI can show progress and avoid duplicate imports. */
object BuiltInCatalogSyncState {
    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    fun setSyncing(value: Boolean) {
        _isSyncing.value = value
    }
}
