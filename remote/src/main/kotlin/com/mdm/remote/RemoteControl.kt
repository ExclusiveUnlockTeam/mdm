package com.mdm.remote

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

enum class RemoteControlTier {
    NONE,
    VIEW_ONLY,
    ACCESSIBILITY_INPUT,
}

data class RemoteControlSession(
    val sessionId: String,
    val tier: RemoteControlTier,
    val active: Boolean = false,
)

object RemoteControlTierDetector {
    fun detect(
        screenCaptureAvailable: Boolean,
        accessibilityEnabled: Boolean,
    ): RemoteControlTier = when {
        screenCaptureAvailable && accessibilityEnabled -> RemoteControlTier.ACCESSIBILITY_INPUT
        screenCaptureAvailable -> RemoteControlTier.VIEW_ONLY
        else -> RemoteControlTier.NONE
    }
}

/**
 * Isolated Accessibility surface skeleton for remote input injection.
 * Deliberately NOT registered in :app's AndroidManifest.xml until explicitly enabled.
 */
class InputInjectionService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
}
