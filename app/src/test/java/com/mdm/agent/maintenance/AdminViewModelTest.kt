package com.mdm.agent.maintenance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdminViewModelTest {

    @Test
    fun `state transitions update immutable AdminUiState`() {
        val vm = AdminViewModel()
        assertFalse(vm.uiState.value.maintenanceUnlocked)
        assertEquals(0, vm.uiState.value.selectedTab)
        assertEquals(0, vm.uiState.value.refreshTick)

        vm.unlockMaintenance()
        vm.selectTab(3)
        vm.bumpRefresh()
        vm.setSyncing(true)
        vm.setCheckingUpdate(true)
        vm.setShowEnrollmentDialog(true)

        val state = vm.uiState.value
        assertTrue(state.maintenanceUnlocked)
        assertEquals(3, state.selectedTab)
        assertEquals(1, state.refreshTick)
        assertTrue(state.isSyncing)
        assertTrue(state.isCheckingUpdate)
        assertTrue(state.showEnrollmentDialog)
    }
}
