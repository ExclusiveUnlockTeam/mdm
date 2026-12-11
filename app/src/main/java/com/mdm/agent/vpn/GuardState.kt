package com.mdm.agent.vpn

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
    val domainsLoaded: Int = 0,
    val blockedAppsCount: Int = 0,
    val lastBlockedDomain: String? = null,
    val lastError: String? = null,
    val upstreamInUse: String = "",
    val recentLogs: List<String> = emptyList()
)

object GuardState {
    val active = AtomicBoolean(false)
    val queries = AtomicLong(0)
    val blocked = AtomicLong(0)
    @Volatile var mode: VpnMode = VpnMode.DNS_GUARD
    @Volatile var activeNetworkLabel: String = "Sin red"
    @Volatile var domainsLoaded: Int = 0
    @Volatile var blockedAppsCount: Int = 0
    @Volatile var lastBlockedDomain: String? = null
    @Volatile var lastError: String? = null
    @Volatile var startedAt: Long = 0L
    @Volatile var upstreamInUse: String = ""

    private val recentLogsLock = Any()
    private val recentLogsList = ArrayDeque<String>(25)

    private val _snapshot = MutableStateFlow(GuardSnapshot())
    val snapshot: StateFlow<GuardSnapshot> = _snapshot.asStateFlow()

    fun recordLog(entry: String) {
        synchronized(recentLogsLock) {
            if (recentLogsList.size >= 25) recentLogsList.removeLast()
            recentLogsList.addFirst(entry)
        }
        publish()
    }

    fun publish() {
        val logsCopy = synchronized(recentLogsLock) { recentLogsList.toList() }
        _snapshot.value = GuardSnapshot(
            active = active.get(),
            mode = mode,
            activeNetworkLabel = activeNetworkLabel,
            queries = queries.get(),
            blocked = blocked.get(),
            domainsLoaded = domainsLoaded,
            blockedAppsCount = blockedAppsCount,
            lastBlockedDomain = lastBlockedDomain,
            lastError = lastError,
            upstreamInUse = upstreamInUse,
            recentLogs = logsCopy
        )
    }
}
