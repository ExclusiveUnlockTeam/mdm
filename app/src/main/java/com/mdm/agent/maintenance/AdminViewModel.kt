package com.mdm.agent.maintenance

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Immutable UI state for the maintenance admin screen.
 */
data class AdminUiState(
    val maintenanceUnlocked: Boolean = false,
    val selectedTab: Int = 0,
    val refreshTick: Int = 0,
    val isSyncing: Boolean = false,
    val isCheckingUpdate: Boolean = false,
    val showEnrollmentDialog: Boolean = false,
)

/**
 * ViewModel preserving maintenance admin UI state across configuration changes
 * and separating state transitions from [AdminActivity].
 */
class AdminViewModel : ViewModel() {
    private val _uiState = MutableStateFlow(AdminUiState())
    val uiState: StateFlow<AdminUiState> = _uiState.asStateFlow()

    fun unlockMaintenance() {
        _uiState.update { it.copy(maintenanceUnlocked = true) }
    }

    fun selectTab(tabId: Int) {
        _uiState.update { it.copy(selectedTab = tabId) }
    }

    fun bumpRefresh() {
        _uiState.update { it.copy(refreshTick = it.refreshTick + 1) }
    }

    fun setSyncing(syncing: Boolean) {
        _uiState.update { it.copy(isSyncing = syncing) }
    }

    fun setCheckingUpdate(checking: Boolean) {
        _uiState.update { it.copy(isCheckingUpdate = checking) }
    }

    fun setShowEnrollmentDialog(visible: Boolean) {
        _uiState.update { it.copy(showEnrollmentDialog = visible) }
    }
}
