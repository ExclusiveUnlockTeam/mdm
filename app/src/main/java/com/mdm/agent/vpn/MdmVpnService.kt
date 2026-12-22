package com.mdm.agent.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.mdm.agent.R
import com.mdm.agent.kiosk.KioskActivity
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

class MdmVpnService : VpnService() {

    private enum class NetTransport(val label: String) {
        WIFI("Wi-Fi"),
        CELLULAR("Datos móviles"),
        OTHER("Otra red"),
        NONE("Sin red")
    }

    private lateinit var prefs: Prefs
    private lateinit var repo: BlocklistRepository
    private lateinit var connectivityManager: ConnectivityManager

    private var tun: ParcelFileDescriptor? = null
    private var engine: DnsEngine? = null
    @Volatile private var currentTransport = NetTransport.NONE
    private var callbackRegistered = false
    private var sessionCallbackRegistered = false
    private val monitorExecutor = Executors.newSingleThreadExecutor()
    private val liveLogCooldownMs = ConcurrentHashMap<String, Long>()
    @Volatile private var protectedHostsCache: Set<String> = emptySet()

    private val sessionCallback = object : PackageInstaller.SessionCallback() {
        override fun onCreated(sessionId: Int) {
            monitorExecutor.execute {
                val info = runCatching { packageManager.packageInstaller.getSessionInfo(sessionId) }.getOrNull()
                MdmPackageDnsMonitor.handleInstallSession(applicationContext, info)
            }
        }

        override fun onBadgingChanged(sessionId: Int) {}
        override fun onActiveChanged(sessionId: Int, active: Boolean) {}
        override fun onProgressChanged(sessionId: Int, progress: Float) {}
        override fun onFinished(sessionId: Int, success: Boolean) {}
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            handleNetworkChanged()
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            handleNetworkChanged()
        }

        override fun onLost(network: Network) {
            handleNetworkChanged()
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        repo = BlocklistRepository(this)
        connectivityManager = getSystemService(ConnectivityManager::class.java)
        MdmDnsLogStore.loadIfNeeded(this)
        createNotificationChannel()
        runCatching {
            packageManager.packageInstaller.registerSessionCallback(
                sessionCallback,
                Handler(Looper.getMainLooper())
            )
            sessionCallbackRegistered = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                prefs.vpnEnabled = false
                stopVpn()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_REBUILD -> {
                if (!prefs.vpnEnabled && !GuardState.active.get()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundCompat()
                registerNetworkMonitor()
                rebuildTunnel()
                return START_STICKY
            }
            else -> {
                prefs.vpnEnabled = true
                startForegroundCompat()
                registerNetworkMonitor()
                rebuildTunnel()
                return START_STICKY
            }
        }
    }

    override fun onRevoke() {
        prefs.vpnEnabled = false
        stopVpn()
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        unregisterNetworkMonitor()
        if (sessionCallbackRegistered) {
            runCatching { packageManager.packageInstaller.unregisterSessionCallback(sessionCallback) }
            sessionCallbackRegistered = false
        }
        monitorExecutor.shutdownNow()
        stopVpn()
        super.onDestroy()
    }

    @Synchronized
    private fun handleNetworkChanged() {
        val next = detectTransport()
        if (next != currentTransport) {
            currentTransport = next
            GuardState.activeNetworkLabel = next.label
            if (GuardState.active.get() && prefs.vpnMode == VpnMode.APP_FIREWALL) {
                rebuildTunnel()
            } else if (GuardState.hasUiSubscribers()) {
                GuardState.publish()
            }
        }
    }

    private fun detectTransport(): NetTransport {
        val active = connectivityManager.activeNetwork ?: return NetTransport.NONE
        val caps = connectivityManager.getNetworkCapabilities(active) ?: return NetTransport.NONE
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetTransport.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetTransport.CELLULAR
            else -> NetTransport.OTHER
        }
    }

    private fun registerNetworkMonitor() {
        currentTransport = detectTransport()
        GuardState.activeNetworkLabel = currentTransport.label
        if (!callbackRegistered) {
            runCatching {
                connectivityManager.registerDefaultNetworkCallback(networkCallback)
                callbackRegistered = true
            }
        }
    }

    private fun unregisterNetworkMonitor() {
        if (callbackRegistered) {
            runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
            callbackRegistered = false
        }
    }

    @Synchronized
    private fun rebuildTunnel() {
        stopEngineOnly()
        val mode = prefs.vpnMode
        GuardState.mode = mode
        GuardState.lastError = null
        currentTransport = detectTransport()
        GuardState.activeNetworkLabel = currentTransport.label

        try {
            repo.reload()
            protectedHostsCache = repo.protectedServerHostsSet()
            val builder = Builder()
                .setSession("MDM-EU ${mode.label}")
                .setMtu(1500)
                .addAddress("10.111.222.1", 32)
                .addAddress("fd00:111:222::1", 128)

            if (mode == VpnMode.DNS_GUARD) {
                builder.addDnsServer("10.111.222.2")
                builder.addRoute("10.111.222.2", 32)
                if (prefs.interceptHardcodedDns) {
                    HARDCODED_DNS_RESOLVERS.forEach { ip ->
                        runCatching { builder.addRoute(ip, 32) }
                    }
                }
                runCatching { builder.addDisallowedApplication(packageName) }
                GuardState.blockedAppsCount = 0
                val pfd = builder.establish() ?: error("No se pudo crear la interfaz VPN (sin permiso VPN)")
                tun = pfd
                val newEngine = DnsEngine(
                    tun = pfd,
                    protectSocket = { sock -> protect(sock) },
                    matcher = { repo.matcher },
                    upstreams = { prefs.upstreamServers() },
                    sinkholeOnly = false,
                    dynamicMdmBlocker = { domain ->
                        val protectedHosts = protectedHostsCache
                        if (MdmDnsThreatPolicy.isMdmOrItAdminDomain(domain, protectedHosts) &&
                            !repo.isMdmDomainAllowed(domain)
                        ) {
                            repo.blockMdmDomains(listOf(domain))
                            recordLiveMdmDomain(domain)
                            true
                        } else {
                            false
                        }
                    },
                    domainEvaluator = { domain -> repo.evaluateDomain(domain) },
                    protectPlainSocket = { sock -> protect(sock) },
                    encryptedTransport = {
                        if (prefs.dnsConfigMode == DnsConfigMode.MANUAL) {
                            null
                        } else {
                            EncryptedDnsConfig(
                                mode = prefs.dnsTransportMode,
                                provider = prefs.dnsProvider
                            )
                        }
                    },
                    onQuery = { domain, blocked ->
                        GuardState.queries.incrementAndGet()
                        if (blocked) {
                            GuardState.blocked.incrementAndGet()
                            val protectedHosts = protectedHostsCache
                            if (MdmDnsThreatPolicy.isMdmOrItAdminDomain(domain, protectedHosts) ||
                                domain in repo.autoMdmDomains()
                            ) {
                                recordLiveMdmDomain(domain)
                            }
                        }
                        if (GuardState.hasUiSubscribers()) {
                            GuardState.publishThrottled()
                        }
                    }
                )
                engine = newEngine
                newEngine.start()
                monitorExecutor.execute {
                    runCatching { MdmPackageDnsMonitor.scanAllPackagesAndSessions(applicationContext) }
                }
            } else {
                val blockedPkgs = blockedPackagesForTransport(currentTransport)
                GuardState.blockedAppsCount = blockedPkgs.size
                if (blockedPkgs.isNotEmpty()) {
                    blockedPkgs.forEach { pkg ->
                        runCatching { builder.addAllowedApplication(pkg) }
                    }
                    builder.addDnsServer("10.111.222.2")
                    builder.addRoute("0.0.0.0", 0)
                    builder.addRoute("::", 0)
                } else {
                    // Keep firewall armed in standby without intercepting allowed apps' traffic.
                    runCatching { builder.addAllowedApplication(packageName) }
                    builder.addRoute("10.111.222.2", 32)
                }
                val pfd = builder.establish() ?: error("No se pudo crear la interfaz VPN (sin permiso VPN)")
                tun = pfd
                val newEngine = DnsEngine(
                    tun = pfd,
                    protectSocket = { sock -> protect(sock) },
                    matcher = { repo.matcher },
                    upstreams = { prefs.upstreamServers() },
                    sinkholeOnly = true,
                    onQuery = { _, _ -> }
                )
                engine = newEngine
                newEngine.start()
            }

            if (GuardState.startedAt == 0L) GuardState.startedAt = System.currentTimeMillis()
            GuardState.active.set(true)
            GuardState.publish()
        } catch (e: Exception) {
            GuardState.active.set(false)
            GuardState.lastError = e.message ?: "Error al iniciar VPN"
            GuardState.publish()
            prefs.vpnEnabled = false
            stopSelf()
        }
    }

    private fun recordLiveMdmDomain(domain: String) {
        val norm = DomainMatcher.normalize(domain) ?: return
        val now = System.currentTimeMillis()
        val last = liveLogCooldownMs[norm] ?: 0L
        if (now - last < 15_000L) return
        liveLogCooldownMs[norm] = now
        monitorExecutor.execute {
            MdmDnsLogStore.record(
                context = applicationContext,
                packageName = null,
                appLabel = "DNS MDM / IT Admin en vivo",
                source = MdmDnsEventSource.LIVE_DNS,
                domains = listOf(norm),
                packageBlocked = false,
                dnsBlocked = true,
                nowMs = now,
            )
        }
    }

    private fun blockedPackagesForTransport(transport: NetTransport): Set<String> {
        val wifi = prefs.wifiBlockedPackages()
        val mobile = prefs.mobileBlockedPackages()
        val selected = when (transport) {
            NetTransport.WIFI -> wifi
            NetTransport.CELLULAR -> mobile
            NetTransport.OTHER -> wifi.intersect(mobile)
            NetTransport.NONE -> wifi.union(mobile)
        }
        return selected.filter { it != packageName }.toSet()
    }

    private fun stopEngineOnly() {
        engine?.stop()
        engine = null
        runCatching { tun?.close() }
        tun = null
    }

    private fun stopVpn() {
        stopEngineOnly()
        GuardState.active.set(false)
        GuardState.startedAt = 0L
        GuardState.publish()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        runCatching { getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID) }
    }

    private fun startForegroundCompat() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(): Notification {
        val launchIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, KioskActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mymdm_logo)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("")
            .setContentIntent(launchIntent)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setLocalOnly(true)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            runCatching { nm.deleteNotificationChannel(LEGACY_CHANNEL_ID) }
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.app_name),
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                setShowBadge(false)
                setSound(null, null)
                enableLights(false)
                enableVibration(false)
                setBypassDnd(false)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setAllowBubbles(false)
                }
                lockscreenVisibility = Notification.VISIBILITY_SECRET
            }
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        const val ACTION_START = "com.mdm.agent.vpn.START"
        const val ACTION_REBUILD = "com.mdm.agent.vpn.REBUILD"
        const val ACTION_STOP = "com.mdm.agent.vpn.STOP"
        private const val LEGACY_CHANNEL_ID = "mdmeu_local_vpn"
        private const val CHANNEL_ID = "mdmeu_vpn_silent"
        private const val NOTIFICATION_ID = 4201

        private val HARDCODED_DNS_RESOLVERS = listOf(
            "8.8.8.8", "8.8.4.4",
            "1.1.1.1", "1.0.0.1",
            "9.9.9.9", "149.112.112.112",
            "94.140.14.14", "94.140.15.15"
        )

        fun startOrRebuild(context: Context) {
            val intent = Intent(context, MdmVpnService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun rebuildIfActive(context: Context) {
            if (!GuardState.active.get() && !Prefs(context).vpnEnabled) return
            val intent = Intent(context, MdmVpnService::class.java).setAction(ACTION_REBUILD)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            Prefs(context).vpnEnabled = false
            if (GuardState.active.get()) {
                runCatching {
                    context.startService(Intent(context, MdmVpnService::class.java).setAction(ACTION_STOP))
                }
            }
        }
    }
}
