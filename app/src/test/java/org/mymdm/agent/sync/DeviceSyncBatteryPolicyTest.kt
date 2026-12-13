package com.mdm.agent.sync

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceSyncBatteryPolicyTest {

    @Test
    fun defaultIntervalUsesBatteryFriendlyFifteenMinutes() {
        val interval = DeviceSyncManager.computeEffectiveSyncIntervalMinutes(
            policyIntervalMinutes = null,
            isPowerSaveMode = false,
            batteryPercent = 85,
            isCharging = false,
            isInteractiveScreenOn = true,
            consecutiveFailures = 0,
        )
        assertEquals(15L, interval)
    }

    @Test
    fun screenOffBackgroundEnforcesMinimumFifteenMinuteIntervalWhenUnplugged() {
        val interval = DeviceSyncManager.computeEffectiveSyncIntervalMinutes(
            policyIntervalMinutes = 2,
            isPowerSaveMode = false,
            batteryPercent = 70,
            isCharging = false,
            isInteractiveScreenOn = false,
            consecutiveFailures = 0,
        )
        assertEquals(15L, interval)
    }

    @Test
    fun lowBatteryExtendsSyncIntervalToThirtyMinutes() {
        val interval = DeviceSyncManager.computeEffectiveSyncIntervalMinutes(
            policyIntervalMinutes = 5,
            isPowerSaveMode = false,
            batteryPercent = 18,
            isCharging = false,
            isInteractiveScreenOn = true,
            consecutiveFailures = 0,
        )
        assertEquals(30L, interval)
    }

    @Test
    fun powerSaveModeExtendsSyncIntervalToFortyFiveMinutes() {
        val interval = DeviceSyncManager.computeEffectiveSyncIntervalMinutes(
            policyIntervalMinutes = 5,
            isPowerSaveMode = true,
            batteryPercent = 50,
            isCharging = false,
            isInteractiveScreenOn = false,
            consecutiveFailures = 0,
        )
        assertEquals(45L, interval)
    }

    @Test
    fun chargingAllowsConfiguredPolicyInterval() {
        val interval = DeviceSyncManager.computeEffectiveSyncIntervalMinutes(
            policyIntervalMinutes = 5,
            isPowerSaveMode = true,
            batteryPercent = 10,
            isCharging = true,
            isInteractiveScreenOn = false,
            consecutiveFailures = 0,
        )
        assertEquals(5L, interval)
    }

    @Test
    fun consecutiveFailuresApplyExponentialBackoffUpToCap() {
        val firstFailure = DeviceSyncManager.computeEffectiveSyncIntervalMinutes(
            policyIntervalMinutes = 15,
            isPowerSaveMode = false,
            batteryPercent = 80,
            isCharging = false,
            isInteractiveScreenOn = false,
            consecutiveFailures = 1,
        )
        val manyFailures = DeviceSyncManager.computeEffectiveSyncIntervalMinutes(
            policyIntervalMinutes = 15,
            isPowerSaveMode = false,
            batteryPercent = 80,
            isCharging = false,
            isInteractiveScreenOn = false,
            consecutiveFailures = 5,
        )
        assertEquals(30L, firstFailure)
        assertEquals(120L, manyFailures)
    }
}
