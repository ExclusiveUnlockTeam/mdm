package com.mdm.agent.admin

import com.mdm.agent.kiosk.DeviceBrandFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AntiBypassPolicyTest {

    @Test
    fun computeWatchdogIntervalMinutes_avoidsBatteryDrainAndBacksOffOnLowBattery() {
        val aggressiveUnplugged = AntiBypassPolicy.computeWatchdogIntervalMinutes(
            isPowerSaveMode = false,
            batteryPercent = 85,
            isCharging = false,
            policySyncMinutes = 5,
        )
        assertEquals(30L, aggressiveUnplugged)

        val lowBattery = AntiBypassPolicy.computeWatchdogIntervalMinutes(
            isPowerSaveMode = false,
            batteryPercent = 15,
            isCharging = false,
            policySyncMinutes = 15,
        )
        assertEquals(60L, lowBattery)

        val powerSave = AntiBypassPolicy.computeWatchdogIntervalMinutes(
            isPowerSaveMode = true,
            batteryPercent = 70,
            isCharging = false,
            policySyncMinutes = 15,
        )
        assertEquals(60L, powerSave)

        val charging = AntiBypassPolicy.computeWatchdogIntervalMinutes(
            isPowerSaveMode = false,
            batteryPercent = 40,
            isCharging = true,
            policySyncMinutes = 5,
        )
        assertEquals(20L, charging)
    }

    @Test
    fun userControlDisabledPackagesFor_keepsAgentProtectedEvenWhenKioskOff() {
        val pkg = "com.mdm.agent"

        assertEquals(
            listOf(pkg),
            AntiBypassPolicy.userControlDisabledPackagesFor(
                ownPackageName = pkg,
                isDeviceOwner = true,
                antiBypassEnabled = true,
                blockForceStopEnabled = true,
                antiResetLockActive = false,
                kioskActive = false,
            )
        )

        assertEquals(
            emptyList<String>(),
            AntiBypassPolicy.userControlDisabledPackagesFor(
                ownPackageName = pkg,
                isDeviceOwner = false,
                antiBypassEnabled = true,
                blockForceStopEnabled = true,
                antiResetLockActive = true,
                kioskActive = true,
            )
        )

        assertEquals(
            emptyList<String>(),
            AntiBypassPolicy.userControlDisabledPackagesFor(
                ownPackageName = pkg,
                isDeviceOwner = true,
                antiBypassEnabled = false,
                blockForceStopEnabled = true,
                antiResetLockActive = false,
                kioskActive = false,
            )
        )
    }

    @Test
    fun evaluate_calculatesHardeningLayersAccurately() {
        val fullDo = AntiBypassPolicy.evaluate(
            AntiBypassCheckInput(
                antiBypassEnabled = true,
                watchdogEnabled = true,
                blockForceStopEnabled = true,
                isDeviceOwner = true,
                batteryOptimizationIgnored = true,
                backgroundRestricted = false,
                dataSaverRestricted = false,
                watchdogScheduled = true,
                jobSyncScheduled = false,
                isEnrolled = false,
                userControlDisabledActive = true,
            )
        )
        assertTrue(fullDo.isFullyHardened)
        assertEquals(5, fullDo.protectedLayers)
        assertEquals(5, fullDo.totalLayers)
        assertEquals(100, fullDo.scorePercent)

        val backgroundRestricted = AntiBypassPolicy.evaluate(
            AntiBypassCheckInput(
                antiBypassEnabled = true,
                watchdogEnabled = true,
                blockForceStopEnabled = true,
                isDeviceOwner = false,
                batteryOptimizationIgnored = true,
                backgroundRestricted = true,
                dataSaverRestricted = false,
                watchdogScheduled = true,
                jobSyncScheduled = true,
                isEnrolled = true,
                userControlDisabledActive = false,
            )
        )
        assertFalse(backgroundRestricted.isFullyHardened)
        assertEquals(4, backgroundRestricted.protectedLayers)
        assertEquals(5, backgroundRestricted.totalLayers)

        val disabled = AntiBypassPolicy.evaluate(
            AntiBypassCheckInput(
                antiBypassEnabled = false,
                watchdogEnabled = false,
                blockForceStopEnabled = false,
                isDeviceOwner = false,
                batteryOptimizationIgnored = true,
                backgroundRestricted = false,
                dataSaverRestricted = false,
                watchdogScheduled = false,
                jobSyncScheduled = false,
                isEnrolled = false,
                userControlDisabledActive = false,
            )
        )
        assertFalse(disabled.isFullyHardened)
        assertEquals(3, disabled.protectedLayers)
        assertEquals(4, disabled.totalLayers)
    }

    @Test
    fun oemPowerSettingsCandidates_coversMajorOems() {
        assertTrue(AntiBypassPolicy.oemPowerSettingsCandidates("Xiaomi", "Redmi").isNotEmpty())
        assertTrue(AntiBypassPolicy.oemPowerSettingsCandidates("samsung").isNotEmpty())
        assertTrue(AntiBypassPolicy.oemPowerSettingsCandidates("HONOR").isNotEmpty())
        assertTrue(AntiBypassPolicy.oemPowerSettingsCandidates("OPPO").isNotEmpty())
        assertTrue(AntiBypassPolicy.oemPowerSettingsCandidates("vivo").isNotEmpty())
        assertTrue(AntiBypassPolicy.oemPowerSettingsCandidates("motorola").isEmpty())
        assertTrue(AntiBypassPolicy.oemInstructionFor(DeviceBrandFamily.SAMSUNG).contains("No restringido"))
    }
}
