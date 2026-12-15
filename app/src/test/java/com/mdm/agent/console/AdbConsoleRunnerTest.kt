package com.mdm.agent.console

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdbConsoleRunnerTest {

    @Test
    fun normalizeShellCommand_stripsAdbShellPrefixAndWhitespace() {
        assertEquals("getprop ro.product.model", AdbConsoleRunner.normalizeShellCommand("  adb shell getprop ro.product.model  "))
        assertEquals("id", AdbConsoleRunner.normalizeShellCommand("ADB SHELL id"))
        assertEquals("pm list packages -3", AdbConsoleRunner.normalizeShellCommand("pm list packages -3"))
        assertEquals("", AdbConsoleRunner.normalizeShellCommand("adb shell"))
        assertEquals("", AdbConsoleRunner.normalizeShellCommand("   "))
    }

    @Test
    fun execute_handlesBlankAndHelpAndClientAdbCommands() {
        val blank = AdbConsoleRunner.execute("   ", "com.mdm.agent")
        assertEquals(1, blank.exitCode)
        assertEquals("", blank.executedCommand)

        val help = AdbConsoleRunner.execute("help", "com.mdm.agent")
        assertEquals(0, help.exitCode)
        assertEquals("help", help.executedCommand)
        assertTrue(help.output.contains("com.mdm.agent"))
        assertTrue(help.output.contains("getprop"))

        val clientAdb = AdbConsoleRunner.execute("adb devices", "com.mdm.agent")
        assertEquals(2, clientAdb.exitCode)
        assertTrue(clientAdb.output.contains("PC"))
    }

    @Test
    fun execute_blocksControlCharsAndDestructiveCommands() {
        val ctrl = AdbConsoleRunner.execute("id\u0000whoami", "com.mdm.agent")
        assertEquals(1, ctrl.exitCode)

        val wipe = AdbConsoleRunner.execute("rm -rf /", "com.mdm.agent")
        assertEquals(126, wipe.exitCode)
    }

    @Test
    fun buildAdbPresets_includesPackageNameInProvisioningCommands() {
        val pkg = "com.mdm.agent"
        val presets = AdbConsoleRunner.buildAdbPresets(pkg)
        assertTrue(presets.isNotEmpty())
        assertTrue(presets.any { (_, cmd) -> cmd == "adb shell dpm set-device-owner $pkg/.admin.AdminReceiver" })
        assertTrue(presets.any { (_, cmd) -> cmd == "adb shell dumpsys deviceidle whitelist +$pkg" })
        assertTrue(presets.any { (_, cmd) -> cmd == "adb shell cmd appops set $pkg RUN_ANY_IN_BACKGROUND allow" })
        assertTrue(presets.any { (_, cmd) -> cmd == "adb shell am set-standby-bucket $pkg active" })
    }

    @Test
    fun adbVerificationStatus_requiresEnabledAndUnrestrictedPolicy() {
        assertTrue(
            AdbVerificationStatus(
                adbEnabled = true,
                developerOptionsEnabled = true,
                debuggingRestrictedByPolicy = false,
                isDeviceOwner = true,
            ).isReadyForAdb
        )
        assertTrue(
            !AdbVerificationStatus(
                adbEnabled = true,
                developerOptionsEnabled = true,
                debuggingRestrictedByPolicy = true,
                isDeviceOwner = true,
            ).isReadyForAdb
        )
        assertTrue(
            !AdbVerificationStatus(
                adbEnabled = false,
                developerOptionsEnabled = true,
                debuggingRestrictedByPolicy = false,
                isDeviceOwner = true,
            ).isReadyForAdb
        )
    }

    @Test
    fun parseDebloatPackagesFromScript_extractsPackagesFromShellScript() {
        val sample = """
            #!/system/bin/sh
            # comment
            AD_BLOAT_PACKAGES="
            com.miui.msa.global
            com.miui.analytics
            # ignored.comment
            com.ironsource.aura.oobe
            "
            echo done
        """.trimIndent()
        val parsed = AdbConsoleRunner.parseDebloatPackagesFromScript(sample)
        assertEquals(
            listOf(
                "com.miui.msa.global",
                "com.miui.analytics",
                "com.ironsource.aura.oobe",
            ),
            parsed
        )
    }
}
