package com.mdm.agent.vpn

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class GuardSnapshot(
    val active: Boolean = false,
    val mode: VpnMode = VpnMode.DNS_GUARD,
    val activeNetworkLabel: String = "Sin red",
    val queries: Long = 0L,
    val blocked: Long = 0L,
    val blockedAppsCount: Int = 0,
    val hashedDomainsCount: Int = 0,
    val deviceBlockedDomainsCount: Int = 0,
    val customRulesCount: Int = 0,
    val lastError: String? = null,
)

object GuardState {
    private const val QUERY_PUBLISH_THROTTLE_MS = 450L

    val active = AtomicBoolean(false)
    val queries = AtomicLong(0)
    val blocked = AtomicLong(0)
    @Volatile var mode: VpnMode = VpnMode.DNS_GUARD
    @Volatile var activeNetworkLabel: String = "Sin red"
    @Volatile var blockedAppsCount: Int = 0
    @Volatile var hashedDomainsCount: Int = 0
    @Volatile var deviceBlockedDomainsCount: Int = 0
    @Volatile var customRulesCount: Int = 0
    @Volatile var lastError: String? = null
    @Volatile var startedAt: Long = 0L
    @Volatile private var lastQueryPublishAtMs: Long = 0L

    private val _snapshot = MutableStateFlow(GuardSnapshot())
    val snapshot: StateFlow<GuardSnapshot> = _snapshot.asStateFlow()

    fun hasUiSubscribers(): Boolean = _snapshot.subscriptionCount.value > 0

    fun publishThrottled() {
        if (!hasUiSubscribers()) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastQueryPublishAtMs >= QUERY_PUBLISH_THROTTLE_MS) {
            lastQueryPublishAtMs = now
            publish()
        }
    }

    fun publish() {
        _snapshot.value = GuardSnapshot(
            active = active.get(),
            mode = mode,
            activeNetworkLabel = activeNetworkLabel,
            queries = queries.get(),
            blocked = blocked.get(),
            blockedAppsCount = blockedAppsCount,
            hashedDomainsCount = hashedDomainsCount,
            deviceBlockedDomainsCount = deviceBlockedDomainsCount,
            customRulesCount = customRulesCount,
            lastError = lastError,
        )
    }
}
