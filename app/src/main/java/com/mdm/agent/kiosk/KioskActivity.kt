package com.mdm.agent.kiosk

import android.app.ActivityOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.net.VpnService
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import com.mdm.agent.R
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog as ComposeAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import com.mdm.agent.admin.LocalPolicyController
import com.mdm.agent.admin.PermissionHelper
import com.mdm.agent.admin.PermissionStep
import com.mdm.agent.admin.PolicyManager
import com.mdm.agent.admin.ProvisioningExtrasStore
import com.mdm.agent.admin.ProvisioningRunner
import com.mdm.agent.api.MyMDMApi
import com.mdm.agent.api.models.LibraryItem
import com.mdm.agent.api.models.Policy
import com.mdm.agent.enrollment.EnrollmentManager
import com.mdm.agent.enrollment.EnrollmentRecord
import com.mdm.agent.library.DeviceLibraryManager
import com.mdm.agent.maintenance.AdminActivity
import com.mdm.agent.maintenance.PinAttemptPolicy
import com.mdm.agent.maintenance.PinAttemptStore
import com.mdm.agent.maintenance.PinVerifier
import com.mdm.agent.storage.SecureStorage
import com.mdm.agent.sync.DeviceSyncManager
import com.mdm.agent.sync.DeviceSyncService
import androidx.compose.runtime.LaunchedEffect
import com.mdm.agent.ui.components.BrandEnrollmentLoadingScreen
import com.mdm.agent.ui.components.BrandLaunchSplashScreen
import com.mdm.agent.ui.components.EnrollmentCard
import com.mdm.agent.ui.components.UnenrollPinDialog
import com.mdm.agent.ui.components.UnifiedPermissionsDialog
import com.mdm.agent.ui.screens.AgentDashboardScreen
import com.mdm.agent.ui.screens.AppsFirewallSubScreen
import com.mdm.agent.ui.screens.CuratedHomeLauncherScreen
import com.mdm.agent.ui.screens.DnsSubScreen
import com.mdm.agent.ui.screens.KioskAppEntry
import com.mdm.agent.ui.screens.KioskAppsListScreen
import com.mdm.agent.ui.screens.KioskLauncherItem
import com.mdm.agent.ui.screens.KioskLauncherScreen
import com.mdm.agent.ui.screens.KioskTopHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.mdm.agent.ui.theme.MdmeuTheme
import com.mdm.agent.ui.theme.PgBg
import com.mdm.agent.ui.theme.PgDanger
import com.mdm.agent.ui.theme.PgMuted
import com.mdm.agent.ui.theme.PgSurface
import com.mdm.agent.vpn.BlocklistRepository
import com.mdm.agent.vpn.MdmOverlayNotificationGuard
import com.mdm.agent.vpn.MdmVpnService
import com.mdm.agent.vpn.Prefs
import java.io.File
import java.lang.ref.WeakReference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

class KioskActivity : ComponentActivity() {
    private var resumed = false
    private var exiting = false
    private var renderedPolicy: Policy? = null
    private var currentWebView: WebView? = null
    private var autoLaunchPending = true
    private lateinit var storage: SecureStorage
    private lateinit var policyManager: PolicyManager
    private lateinit var syncManager: DeviceSyncManager
    private lateinit var enrollmentManager: EnrollmentManager
    private lateinit var prefs: Prefs
    private lateinit var exitPinAttempts: PinAttemptStore

    private var clockTextState by mutableStateOf(currentClockString())
    private var batteryPercentState by mutableStateOf<Int?>(null)
    private var isSyncingState by mutableStateOf(false)
    private var isProvisioningState by mutableStateOf(false)
    private var provisioningCompleteState by mutableStateOf(false)
    private var showLaunchSplashState by mutableStateOf(true)
    private var provisioningErrorState by mutableStateOf<String?>(null)
    private var refreshTick by mutableIntStateOf(0)

    private var showExitDialogState by mutableStateOf(false)
    private var exitPinInput by mutableStateOf("")
    private var showExitPin by mutableStateOf(false)
    private var exitPinError by mutableStateOf<String?>(null)
    private var exitVerifying by mutableStateOf(false)
    private var showMissingPinDialog by mutableStateOf(false)

    private var showUnifiedPermissionsDialog by mutableStateOf(false)
    private var showAppsSectionState by mutableStateOf(false)
    private var showDnsSectionState by mutableStateOf(false)
    private var showEnrollmentDialogState by mutableStateOf(false)
    private var showUnenrollDialogState by mutableStateOf(false)
    private var showDashboardInLauncherMode by mutableStateOf(false)
    private var permissionBatchQueue by mutableStateOf<List<PermissionStep>>(emptyList())
    private var isBatchPermissionFlow by mutableStateOf(false)
    private var startupPermissionsRequested = false

    private val foregroundPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshTick++
        onPermissionStepFinished()
    }

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        refreshTick++
        onPermissionStepFinished()
    }

    private val batteryOptimizationLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        policyManager.restoreKioskPolicy(storage.policy())
        refreshTick++
        onPermissionStepFinished()
    }

    private var batteryReceiverRegistered = false
    private val clockHandler = Handler(Looper.getMainLooper())
    private val clockTicker = object : Runnable {
        override fun run() {
            clockTextState = currentClockString()
            clockHandler.postDelayed(this, CLOCK_REFRESH_MS)
        }
    }
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = updateBatteryLabel(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        autoLaunchPending = savedInstanceState?.getBoolean("auto_launch_pending", true) ?: true
        startupPermissionsRequested = savedInstanceState?.getBoolean("startup_permissions_requested", false) ?: false
        val splashAlreadyShown = savedInstanceState?.getBoolean("launch_splash_shown", false) ?: false
        storage = SecureStorage(this)
        prefs = Prefs(this)
        prefs.resetStaleCuratedLauncherOnce()
        exitPinAttempts = PinAttemptStore(this, "kiosk_exit")
        policyManager = PolicyManager(this)
        enrollmentManager = EnrollmentManager(this)
        val homeRequested = intent?.hasCategory(Intent.CATEGORY_HOME) == true
        val openLauncherRequested = intent?.getBooleanExtra(EXTRA_OPEN_LAUNCHER, false) == true
        showLaunchSplashState = !splashAlreadyShown && !homeRequested && !openLauncherRequested
        if (openLauncherRequested) {
            showAppsSectionState = false
            showDnsSectionState = false
            showDashboardInLauncherMode = false
        }
        if (!homeRequested) {
            policyManager.resumeKiosk()
        }
        val initialPolicy = storage.policy()
        val initialActiveKiosk = storage.hasEnrollment() &&
            initialPolicy != null &&
            initialPolicy.kioskEnabled &&
            initialPolicy.hasTarget &&
            !exiting &&
            !policyManager.isPaused()
        val shouldBeHome = MultiBrandLauncherHelper.shouldActAsHomeLauncher(
            kioskActive = initialActiveKiosk,
            curatedLauncherEnabled = prefs.curatedLauncherEnabled
        )
        MultiBrandLauncherHelper.syncHomeComponentEnabled(this, shouldBeHome)
        if (homeRequested && !shouldBeHome) {
            policyManager.clearPersistentHome()
            val launchedFallback = MultiBrandLauncherHelper.findOriginalHomeIntent(this)?.let { originalHome ->
                runCatching {
                    startActivity(originalHome)
                    true
                }.getOrDefault(false)
            } ?: false
            if (launchedFallback) {
                finish()
                return
            }
        }
        if (initialPolicy == null && !shouldBeHome) {
            policyManager.clearPersistentHome()
        }
        syncManager = DeviceSyncManager(this)

        updateBatteryLabel(registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))

        setContent {
            MdmeuTheme {
                KioskRootContent()
            }
        }

        if (!storage.hasEnrollment() && ProvisioningExtrasStore.load(this) != null) {
            isProvisioningState = true
            provisioningCompleteState = false
            provisioningErrorState = null
            showLaunchSplashState = false
            thread {
                try {
                    ProvisioningRunner.runIfNeeded(this)
                    runOnUiThread {
                        provisioningCompleteState = true
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        isProvisioningState = false
                        provisioningCompleteState = false
                        provisioningErrorState = MyMDMApi.cleanExceptionMessage(e, "Error en aprovisionamiento")
                        render()
                    }
                }
            }
            return
        }

        DeviceSyncService.start(this)
        prefetchRemoteDnsBlacklist()
        thread {
            if (initialPolicy != null) {
                policyManager.apply(initialPolicy, launchKiosk = false)
            }
            if (policyManager.isDeviceOwner()) {
                com.mdm.agent.admin.AntiResetGuard.enforceIfActive(applicationContext)
            }
            runOnUiThread {
                if (!isFinishing && !isDestroyed) refreshTick++
            }
        }
        render()
        scheduleStartupPermissionCheck()
    }

    private fun prefetchRemoteDnsBlacklist() {
        val prefs = Prefs(this)
        if (!prefs.remoteDnsEnabled) return
        val elapsed = System.currentTimeMillis() - prefs.remoteDnsLastSyncAt
        if (prefs.remoteDnsLastSyncAt > 0L && elapsed < 30 * 60 * 1000L) return
        thread {
            val res = BlocklistRepository(applicationContext).syncRemoteJson(prefs.remoteDnsUrl)
            if (res.ok) {
                MdmVpnService.rebuildIfActive(applicationContext)
            }
        }
    }

    @Composable
    private fun KioskRootContent() {
        // Trigger recomposition when refreshTick increments
        val tick = refreshTick
        val hasEnrollment = remember(tick) { storage.hasEnrollment() }
        val policy = remember(tick) { storage.policy() }
        val record: EnrollmentRecord? = remember(tick) { enrollmentManager.currentRecord() }
        val isDeviceOwner = remember(tick) { policyManager.isDeviceOwner() }
        val isWorkProfileActive = remember(tick) { com.mdm.agent.admin.WorkProfileHelper.isWorkProfileActive(this@KioskActivity) }
        val isPaused = remember(tick) { policyManager.isPaused() }
        val activeKiosk = hasEnrollment && policy != null && policy.kioskEnabled && policy.hasTarget && !exiting && !isPaused
        val curatedLauncherEnabled = remember(tick) { prefs.curatedLauncherEnabled }
        val brandFamily = remember { MultiBrandLauncherHelper.currentBrandFamily() }
        var curatedApps by remember { mutableStateOf<List<CuratedLauncherApp>>(emptyList()) }

        LaunchedEffect(tick, curatedLauncherEnabled, activeKiosk) {
            if (!activeKiosk && curatedLauncherEnabled) {
                curatedApps = withContext(Dispatchers.IO) {
                    MultiBrandLauncherHelper.loadAllowedApps(this@KioskActivity, prefs)
                }
            }
        }

        val hasQrProvisioningExtras = remember(tick) { ProvisioningExtrasStore.load(this@KioskActivity) != null }
        val isManualCodeUnlocked = remember(tick) { storage.isManualCodeUnlocked() }
        val requireManualCodeGate = !isProvisioningState && EnrollmentManager.shouldRequireManualCodeGate(
            isDeviceOwner = isDeviceOwner,
            hasEnrollment = hasEnrollment,
            hasQrProvisioningExtras = hasQrProvisioningExtras,
            isManualCodeUnlocked = isManualCodeUnlocked,
            enrolledViaQr = record?.enrolledViaQr == true
        )

        if (activeKiosk) {
            BackHandler(enabled = true) {
                if (!policy!!.isAppMode) {
                    navigateWebViewBack()
                }
            }
        } else if (requireManualCodeGate) {
            BackHandler(enabled = true) {
                moveTaskToBack(true)
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
        if (requireManualCodeGate) {
            ManualActivationGateScreen(
                onUnlocked = {
                    renderedPolicy = null
                    refreshTick++
                    render()
                }
            )
        } else {
        val showCleanLauncher = !activeKiosk &&
            curatedLauncherEnabled &&
            !showDashboardInLauncherMode &&
            !showAppsSectionState &&
            !showDnsSectionState &&
            !isProvisioningState

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(PgBg)
        ) {
            if (!showCleanLauncher) {
            KioskTopHeader(
                organizationName = policy?.organizationName.orEmpty(),
                clockText = clockTextState,
                batteryPercent = batteryPercentState,
                isSyncing = isSyncingState,
                hasEnrollment = hasEnrollment,
                kioskActive = activeKiosk,
                onWifiClick = { openWifiSettings() },
                onSyncClick = { synchronizeNow() },
                onOpenMaintenance = {
                    startActivity(Intent(this@KioskActivity, AdminActivity::class.java))
                },
                isWorkProfileActive = isWorkProfileActive,
                onOpenWorkProfile = {
                    val message = when (
                        val result = com.mdm.agent.admin.WorkProfileHelper.tryLaunchWorkProfileSetup(this@KioskActivity)
                    ) {
                        is com.mdm.agent.core.Outcome.Success -> result.value
                        is com.mdm.agent.core.Outcome.Failure -> result.reason
                    }
                    Toast.makeText(this@KioskActivity, message, Toast.LENGTH_LONG).show()
                },
                onOpenAppsFirewall = {
                    if (activeKiosk) {
                        startActivity(
                            Intent(this@KioskActivity, AdminActivity::class.java)
                                .putExtra(AdminActivity.EXTRA_OPEN_APPS, true)
                        )
                    } else {
                        showDnsSectionState = false
                        showAppsSectionState = true
                    }
                },
                onOpenDns = {
                    if (activeKiosk) {
                        startActivity(
                            Intent(this@KioskActivity, AdminActivity::class.java)
                                .putExtra(AdminActivity.EXTRA_OPEN_DNS, true)
                        )
                    } else {
                        showAppsSectionState = false
                        showDnsSectionState = true
                    }
                },
                onOpenEnrollment = {
                    showEnrollmentDialogState = true
                },
                onOpenDashboard = if (curatedLauncherEnabled && !activeKiosk && !showDashboardInLauncherMode) {
                    {
                        showAppsSectionState = false
                        showDnsSectionState = false
                        showDashboardInLauncherMode = true
                    }
                } else {
                    null
                },
                curatedLauncherEnabled = curatedLauncherEnabled,
                onToggleLauncher = {
                    if (curatedLauncherEnabled) {
                        showAppsSectionState = false
                        showDnsSectionState = false
                        showDashboardInLauncherMode = false
                    } else {
                        setStandaloneLauncherEnabled(true)
                    }
                },
                onRequestUnenroll = { showUnenrollDialogState = true },
                onRequestExit = { showExitDialog() }
            )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when {
                    isProvisioningState -> {
                        ProvisioningInProgressView()
                    }

                    showAppsSectionState && !activeKiosk -> {
                        val controller = remember(this@KioskActivity) { LocalPolicyController(this@KioskActivity) }
                        AppsFirewallSubScreen(
                            controller = controller,
                            onBack = { showAppsSectionState = false }
                        )
                    }

                    showDnsSectionState && !activeKiosk -> {
                        val controller = remember(this@KioskActivity) { LocalPolicyController(this@KioskActivity) }
                        DnsSubScreen(
                            controller = controller,
                            onBack = { showDnsSectionState = false }
                        )
                    }

                    !activeKiosk && curatedLauncherEnabled && !showDashboardInLauncherMode -> {
                        CuratedHomeLauncherScreen(
                            apps = curatedApps,
                            brandFamily = brandFamily,
                            clockText = clockTextState,
                            batteryPercent = batteryPercentState,
                            onLaunchApp = { launchCuratedLauncherApp(it) },
                            onOpenDashboard = {
                                showAppsSectionState = false
                                showDnsSectionState = false
                                showDashboardInLauncherMode = true
                            }
                        )
                    }

                    !hasEnrollment -> {
                        BackHandler(enabled = curatedLauncherEnabled && showDashboardInLauncherMode) {
                            showDashboardInLauncherMode = false
                        }
                        val hasQrProvisioning = ProvisioningExtrasStore.load(this@KioskActivity) != null
                        val subtitle = provisioningErrorState?.let {
                            if (hasQrProvisioning) {
                                "Aprovisionamiento QR pendiente ($it). Reintenta vincular con el servidor."
                            } else {
                                "Aprovisionamiento pendiente ($it). Puedes activar el dispositivo con tu código de 12 caracteres."
                            }
                        } ?: if (hasQrProvisioning) {
                            "Aprovisionamiento QR detectado. Completa la vinculación con el servidor MDM-EU."
                        } else {
                            "Vincula este dispositivo con el servidor MDM-EU usando un token de enrolamiento."
                        }
                        AgentDashboardScreen(
                            isDeviceOwner = isDeviceOwner,
                            enrollmentRecord = null,
                            policy = null,
                            statusTitle = "Dispositivo sin vincular",
                            statusSubtitle = subtitle,
                            isSyncing = isSyncingState,
                            onEnrollmentChanged = {
                                renderedPolicy = null
                                render()
                            },
                            onSyncNow = { synchronizeNow() },
                            curatedLauncherEnabled = curatedLauncherEnabled,
                            onSetLauncherEnabled = { setStandaloneLauncherEnabled(it) },
                            onOpenLauncher = { showDashboardInLauncherMode = false },
                            onLauncherAppsChanged = { refreshTick++ }
                        )
                    }

                    policy == null || !policy.kioskEnabled -> {
                        BackHandler(enabled = curatedLauncherEnabled && showDashboardInLauncherMode) {
                            showDashboardInLauncherMode = false
                        }
                        AgentDashboardScreen(
                            isDeviceOwner = isDeviceOwner,
                            enrollmentRecord = record,
                            policy = policy,
                            statusTitle = "Agente enrolado",
                            statusSubtitle = "El modo kiosco está desactivado actualmente en la política del servidor.",
                            isSyncing = isSyncingState,
                            onEnrollmentChanged = {
                                renderedPolicy = null
                                render()
                            },
                            onSyncNow = { synchronizeNow() },
                            curatedLauncherEnabled = curatedLauncherEnabled,
                            onSetLauncherEnabled = { setStandaloneLauncherEnabled(it) },
                            onOpenLauncher = { showDashboardInLauncherMode = false },
                            onLauncherAppsChanged = { refreshTick++ }
                        )
                    }

                    !policy.hasTarget -> {
                        BackHandler(enabled = curatedLauncherEnabled && showDashboardInLauncherMode) {
                            showDashboardInLauncherMode = false
                        }
                        AgentDashboardScreen(
                            isDeviceOwner = isDeviceOwner,
                            enrollmentRecord = record,
                            policy = policy,
                            statusTitle = "Kiosco sin objetivo",
                            statusSubtitle = "El kiosco está activado pero falta asignar una app, archivo o URL válida.",
                            isSyncing = isSyncingState,
                            onEnrollmentChanged = {
                                renderedPolicy = null
                                render()
                            },
                            onSyncNow = { synchronizeNow() },
                            curatedLauncherEnabled = curatedLauncherEnabled,
                            onSetLauncherEnabled = { setStandaloneLauncherEnabled(it) },
                            onOpenLauncher = { showDashboardInLauncherMode = false },
                            onLauncherAppsChanged = { refreshTick++ }
                        )
                    }

                    policy.isAppMode && Build.VERSION.SDK_INT < Build.VERSION_CODES.R -> {
                        BackHandler(enabled = curatedLauncherEnabled && showDashboardInLauncherMode) {
                            showDashboardInLauncherMode = false
                        }
                        AgentDashboardScreen(
                            isDeviceOwner = isDeviceOwner,
                            enrollmentRecord = record,
                            policy = policy,
                            statusTitle = "Android 11 requerido",
                            statusSubtitle = "El modo kiosco de aplicaciones requiere Android 11 o superior.",
                            isSyncing = isSyncingState,
                            onEnrollmentChanged = {
                                renderedPolicy = null
                                render()
                            },
                            onSyncNow = { synchronizeNow() },
                            curatedLauncherEnabled = curatedLauncherEnabled,
                            onSetLauncherEnabled = { setStandaloneLauncherEnabled(it) },
                            onOpenLauncher = { showDashboardInLauncherMode = false },
                            onLauncherAppsChanged = { refreshTick++ }
                        )
                    }

                    policy.isAppMode && policy.kioskType == "launcher" -> {
                        val bgColor = remember(policy.launcherBackgroundColor) {
                            runCatching {
                                Color(AndroidColor.parseColor(policy.launcherBackgroundColor))
                            }.getOrDefault(Color(0xFF0E1620))
                        }
                        val bgBitmap = remember(policy.launcherBackground?.sha256) {
                            policy.launcherBackground?.let { item ->
                                val file = DeviceLibraryManager.cachedFile(this@KioskActivity, item)
                                if (file.isFile) decodeLauncherBackground(file) else null
                            }
                        }
                        val items = remember(policy, tick) { buildLauncherItems(policy, tick) }
                        KioskLauncherScreen(
                            backgroundColor = bgColor,
                            backgroundBitmap = bgBitmap,
                            items = items,
                            clockText = clockTextState,
                            batteryPercent = batteryPercentState,
                            organizationName = policy.organizationName
                        )
                    }

                    policy.isAppMode -> {
                        val apps = remember(policy, tick) { buildAppEntries(policy, tick) }
                        KioskAppsListScreen(
                            singleAppMode = policy.kioskType == "app",
                            apps = apps,
                            onLaunchApp = { launchAllowedApp(it) },
                            onCloseApp = { pkg ->
                                runCatching {
                                    check(storage.policy()?.allowedApps?.contains(pkg) == true && !policyManager.isPaused())
                                    policyManager.setAppClosed(pkg, true)
                                    Toast.makeText(
                                        this@KioskActivity,
                                        "Aplicación cerrada. Tócala para volver a abrirla.",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }.onFailure {
                                    Toast.makeText(this@KioskActivity, it.message, Toast.LENGTH_LONG).show()
                                }
                            }
                        )
                    }

                    else -> {
                        AndroidView(
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.allowFileAccess = false
                                    settings.allowContentAccess = false
                                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                    settings.setSupportMultipleWindows(false)
                                    settings.javaScriptCanOpenWindowsAutomatically = false
                                    webViewClient = KioskWebViewClient(policy)
                                    loadUrl(policy.url)
                                    currentWebView = this
                                }
                            },
                            update = { webView ->
                                currentWebView = webView
                                webView.webViewClient = KioskWebViewClient(policy)
                                if (webView.url.isNullOrBlank()) {
                                    webView.loadUrl(policy.url)
                                }
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .windowInsetsPadding(WindowInsets.navigationBars)
                        )
                    }
                }
            }
        }
        }

            if (isProvisioningState) {
                BrandEnrollmentLoadingScreen(
                    isComplete = provisioningCompleteState,
                    statusText = "Enrolando dispositivo en MDM-EU…",
                    onReachedHundred = {
                        isProvisioningState = false
                        provisioningCompleteState = false
                        render()
                        scheduleStartupPermissionCheck()
                    }
                )
            }

            AnimatedVisibility(
                visible = showLaunchSplashState && !isProvisioningState,
                exit = fadeOut()
            ) {
                BrandLaunchSplashScreen(
                    statusText = "Iniciando Exclusive Unlock…",
                    onFinished = { showLaunchSplashState = false }
                )
            }
        }

        if (showUnenrollDialogState) {
            UnenrollPinDialog(
                isDeviceOwner = isDeviceOwner,
                onDismiss = { showUnenrollDialogState = false },
                onAuthorized = { clearDeviceOwner ->
                    showUnenrollDialogState = false
                    performUnenroll(clearDeviceOwner)
                }
            )
        }

        if (showExitDialogState) {
            ComposeAlertDialog(
                onDismissRequest = {
                    if (!exitVerifying) {
                        showExitDialogState = false
                        exitPinInput = ""
                        exitPinError = null
                    }
                },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Salir del kiosco")
                    }
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Ingresa el código PIN de mantenimiento para salir temporalmente del modo kiosco.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedTextField(
                            value = exitPinInput,
                            onValueChange = {
                                exitPinInput = it
                                exitPinError = null
                            },
                            label = { Text("Código PIN") },
                            singleLine = true,
                            isError = exitPinError != null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            visualTransformation = if (showExitPin) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showExitPin = !showExitPin }) {
                                    Icon(
                                        imageVector = if (showExitPin) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "Mostrar u ocultar PIN"
                                    )
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (exitPinError != null) {
                            Text(
                                text = exitPinError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = PgDanger
                            )
                        }
                    }
                },
                dismissButton = {
                    TextButton(
                        enabled = !exitVerifying,
                        onClick = {
                            showExitDialogState = false
                            exitPinInput = ""
                            exitPinError = null
                        }
                    ) {
                        Text("Cancelar")
                    }
                },
                confirmButton = {
                    Button(
                        enabled = !exitVerifying,
                        onClick = { verifyAndExitKiosk() }
                    ) {
                        Text(if (exitVerifying) "Verificando…" else "Salir")
                    }
                }
            )
        }

        if (showMissingPinDialog) {
            ComposeAlertDialog(
                onDismissRequest = { showMissingPinDialog = false },
                title = { Text("Código de salida faltante") },
                text = { Text("Configura un PIN de mantenimiento desde el panel de MDM-EU para poder salir del kiosco.") },
                confirmButton = {
                    TextButton(onClick = { showMissingPinDialog = false }) { Text("OK") }
                }
            )
        }

        if (showEnrollmentDialogState) {
            ComposeAlertDialog(
                onDismissRequest = { showEnrollmentDialogState = false },
                containerColor = PgSurface,
                title = { Text("Enrollment") },
                text = {
                    EnrollmentCard(
                        record = record,
                        onEnrollmentChanged = {
                            renderedPolicy = null
                            render()
                            showEnrollmentDialogState = false
                        }
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = { showEnrollmentDialogState = false },
                        modifier = Modifier.testTag("close_enrollment_dialog_button")
                    ) {
                        Text("Cerrar")
                    }
                }
            )
        }

        if (showUnifiedPermissionsDialog) {
            val permissionItems = PermissionHelper.collectPermissionStatuses(this@KioskActivity, isDeviceOwner)
            UnifiedPermissionsDialog(
                items = permissionItems,
                isDeviceOwner = isDeviceOwner,
                onAuthorizeAll = {
                    showUnifiedPermissionsDialog = false
                    startAllPermissionsFlow()
                },
                onAuthorizeSingle = { step ->
                    showUnifiedPermissionsDialog = false
                    startSinglePermissionStep(step)
                },
                onDismiss = {
                    showUnifiedPermissionsDialog = false
                    permissionBatchQueue = emptyList()
                    isBatchPermissionFlow = false
                }
            )
        }
    }

    @Composable
    private fun ManualActivationGateScreen(onUnlocked: () -> Unit) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(PgBg)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .imePadding()
                .testTag("manual_activation_gate_screen"),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.exclusive_unlock_logo),
                    contentDescription = "Exclusive Unlock",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth(0.72f)
                        .height(64.dp)
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Activación requerida",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Instalación manual detectada. Ingresa tu código alfanumérico de 12 caracteres una sola vez para acceder a la app.",
                        style = MaterialTheme.typography.bodySmall,
                        color = PgMuted,
                        textAlign = TextAlign.Center
                    )
                }
                EnrollmentCard(
                    record = null,
                    manualGateMode = true,
                    onEnrollmentChanged = onUnlocked
                )
            }
        }
    }

    @Composable
    private fun ProvisioningInProgressView() {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = PgSurface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(36.dp))
                    Text("Enrolando dispositivo en MDM-EU…", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Aplicando configuración inicial y descargando políticas.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    private fun buildLauncherItems(policy: Policy, @Suppress("UNUSED_PARAMETER") tick: Int): List<KioskLauncherItem> {
        val libraryApps = policy.libraryItems
            .filter { it.type in listOf("app", "android_app") && !it.packageName.isNullOrBlank() }
        val configuredApps = if (libraryApps.isNotEmpty()) {
            libraryApps.map { it.packageName!! to it.name }
        } else {
            policy.allowedApps.map { it to "" }
        }
        val items = configuredApps.map { (pkg, configuredName) ->
            val info = runCatching { packageManager.getApplicationInfo(pkg, 0) }.getOrNull()
            val launchable = packageManager.getLaunchIntentForPackage(pkg) != null ||
                (info != null && policyManager.isAppClosed(pkg))
            KioskLauncherItem(
                id = "app:$pkg",
                label = configuredName.ifBlank {
                    info?.let { packageManager.getApplicationLabel(it).toString() } ?: pkg
                },
                detail = if (launchable) null else "Instalación pendiente",
                packageName = pkg,
                mimeType = null,
                enabled = launchable,
                onClick = { launchAllowedApp(pkg) }
            )
        }.toMutableList()

        policy.libraryItems.filter { it.type == "file" }.forEach { item ->
            val downloaded = DeviceLibraryManager.cachedFile(this, item).isFile
            items += KioskLauncherItem(
                id = "file:${item.sha256}",
                label = item.name,
                detail = if (downloaded) null else "Descargando…",
                packageName = null,
                mimeType = item.mimeType,
                enabled = downloaded,
                onClick = { openLibraryFile(item) }
            )
        }
        return items
    }

    private fun buildAppEntries(policy: Policy, @Suppress("UNUSED_PARAMETER") tick: Int): List<KioskAppEntry> {
        val libraryApps = policy.libraryItems.filter { it.type in listOf("app", "android_app") && !it.packageName.isNullOrBlank() }
        val appEntries = if (libraryApps.isNotEmpty()) {
            libraryApps.map { it.packageName!! to it.name }
        } else {
            policy.allowedApps.map { it to it }
        }
        return appEntries.map { (pkg, configuredName) ->
            val info = runCatching { packageManager.getApplicationInfo(pkg, 0) }.getOrNull()
            val launchable = packageManager.getLaunchIntentForPackage(pkg) != null ||
                (info != null && policyManager.isAppClosed(pkg))
            KioskAppEntry(
                packageName = pkg,
                label = configuredName.ifBlank {
                    info?.let { packageManager.getApplicationLabel(it).toString() } ?: pkg
                },
                launchable = launchable,
                canClose = policy.kioskType == "launcher" && launchable
            )
        }
    }

    override fun onStart() {
        super.onStart()
        clockHandler.removeCallbacks(clockTicker)
        clockHandler.post(clockTicker)
        if (!batteryReceiverRegistered) {
            registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            batteryReceiverRegistered = true
        }
    }

    override fun onStop() {
        clockHandler.removeCallbacks(clockTicker)
        if (batteryReceiverRegistered) {
            unregisterReceiver(batteryReceiver)
            batteryReceiverRegistered = false
        }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        currentActivity = WeakReference(this)
        val policy = storage.policy()
        val activeKiosk = storage.hasEnrollment() &&
            policy != null &&
            policy.kioskEnabled &&
            policy.hasTarget &&
            !exiting &&
            !policyManager.isPaused()
        val shouldBeHome = MultiBrandLauncherHelper.shouldActAsHomeLauncher(
            kioskActive = activeKiosk,
            curatedLauncherEnabled = prefs.curatedLauncherEnabled
        )
        MultiBrandLauncherHelper.syncHomeComponentEnabled(this, shouldBeHome)
        if (!shouldBeHome) {
            policyManager.clearPersistentHome()
        }
        if (activeKiosk) {
            policyManager.enterLockTask(this)
        }
        MdmOverlayNotificationGuard.applyWindowOverlayProtection(
            this,
            prefs.blockMdmOverlaysAndNotifications && (activeKiosk || prefs.curatedLauncherEnabled)
        )
        if (prefs.blockMdmOverlaysAndNotifications && (activeKiosk || prefs.curatedLauncherEnabled)) {
            MdmOverlayNotificationGuard.enforceAsync(this)
        }
        render()
    }

    override fun onPause() {
        resumed = false
        if (currentActivity.get() === this) currentActivity.clear()
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val homeRequested = intent.hasCategory(Intent.CATEGORY_HOME)
        if (intent.hasCategory(Intent.CATEGORY_LAUNCHER) || homeRequested) autoLaunchPending = true
        if (!homeRequested || intent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
            policyManager.resumeKiosk()
        }
        val policy = storage.policy()
        if (policy != null) {
            thread { policyManager.apply(policy, launchKiosk = false) }
        }
        val activeKiosk = storage.hasEnrollment() &&
            policy != null &&
            policy.kioskEnabled &&
            policy.hasTarget &&
            !exiting &&
            !policyManager.isPaused()
        val shouldBeHome = MultiBrandLauncherHelper.shouldActAsHomeLauncher(
            kioskActive = activeKiosk,
            curatedLauncherEnabled = prefs.curatedLauncherEnabled
        )
        MultiBrandLauncherHelper.syncHomeComponentEnabled(this, shouldBeHome)
        if (!shouldBeHome) {
            policyManager.clearPersistentHome()
        }
        if (homeRequested && !shouldBeHome) {
            MultiBrandLauncherHelper.findOriginalHomeIntent(this)?.let { originalHome ->
                runCatching { startActivity(originalHome) }
            }
            finish()
            return
        }
        val openLauncherRequested = intent.getBooleanExtra(EXTRA_OPEN_LAUNCHER, false)
        if ((homeRequested || openLauncherRequested) && prefs.curatedLauncherEnabled) {
            showAppsSectionState = false
            showDnsSectionState = false
            showDashboardInLauncherMode = false
        }
        render()
        if (homeRequested) {
            if (policy != null && policy.kioskEnabled && !policy.isAppMode && policy.hasTarget) {
                currentWebView?.stopLoading()
                currentWebView?.loadUrl(policy.url)
            }
        }
        if (intent.getBooleanExtra("request_exit", false)) showExitDialog()
    }

    private fun setStandaloneLauncherEnabled(enabled: Boolean) {
        prefs.curatedLauncherEnabled = enabled
        if (enabled && policyManager.isPaused()) {
            runCatching { policyManager.resumeKiosk() }
        }
        policyManager.syncCuratedLauncherHome(enabled)
        showAppsSectionState = false
        showDnsSectionState = false
        showDashboardInLauncherMode = !enabled
        if (enabled) {
            MdmOverlayNotificationGuard.applyWindowOverlayProtection(
                this,
                prefs.blockMdmOverlaysAndNotifications
            )
            if (prefs.blockMdmOverlaysAndNotifications) {
                MdmOverlayNotificationGuard.enforceAsync(this)
            }
        } else {
            MdmOverlayNotificationGuard.applyWindowOverlayProtection(this, false)
        }
        if (enabled &&
            !policyManager.isDeviceOwner() &&
            !MultiBrandLauncherHelper.isDefaultHomeLauncher(this)
        ) {
            MultiBrandLauncherHelper.buildDefaultHomeSetupIntent(this)?.let { intent ->
                runCatching { startActivity(intent) }
            }
        }
        refreshTick++
    }

    private fun launchCuratedLauncherApp(app: CuratedLauncherApp) {
        MultiBrandLauncherHelper.launchApp(this, app, lockTaskMode = false)
            .onFailure { error ->
                Toast.makeText(
                    this,
                    error.message ?: "No se pudo abrir ${app.label}",
                    Toast.LENGTH_LONG
                ).show()
            }
    }

    private fun navigateWebViewBack(): Boolean {
        val webView = currentWebView ?: return false
        val policy = storage.policy() ?: return false
        val history = webView.copyBackForwardList()
        for (index in history.currentIndex - 1 downTo 0) {
            val url = history.getItemAtIndex(index).url
            if (WebNavigationPolicy.allows(url, policy.url, policy.kioskType, policy.allowedOrigins)) {
                webView.goBackOrForward(index - history.currentIndex)
                return true
            }
        }
        return false
    }

    @Deprecated("Kept for the Android settings panel result callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_WIFI_SETTINGS) {
            policyManager.restoreKioskPolicy(storage.policy())
            render()
        }
        if (requestCode == REQUEST_INSTALL_SOURCE_SETTINGS) {
            policyManager.restoreKioskPolicy(storage.policy())
            refreshTick++
            onPermissionStepFinished()
        }
    }

    private fun showExitDialog() {
        if (showExitDialogState || exiting) return
        val stored = storage.policy()?.adminPinHash
        if (stored.isNullOrBlank()) {
            showMissingPinDialog = true
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        val state = exitPinAttempts.currentState(now)
        exitPinInput = ""
        exitPinError = if (state.isLocked(now)) {
            val wait = PinAttemptPolicy.formatRemainingTime(state.remainingLockMs(now))
            "Demasiados intentos incorrectos. Intenta de nuevo en $wait."
        } else {
            null
        }
        showExitPin = false
        exitVerifying = false
        showExitDialogState = true
    }

    private fun verifyAndExitKiosk() {
        val now = android.os.SystemClock.elapsedRealtime()
        val currentAttempts = exitPinAttempts.currentState(now)
        if (currentAttempts.isLocked(now)) {
            val wait = PinAttemptPolicy.formatRemainingTime(currentAttempts.remainingLockMs(now))
            exitPinError = "Demasiados intentos incorrectos. Intenta de nuevo en $wait."
            exitPinInput = ""
            return
        }
        val stored = storage.policy()?.adminPinHash ?: return
        val entered = exitPinInput
        exitVerifying = true
        thread {
            val valid = PinVerifier.verify(entered, stored)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                exitVerifying = false
                if (!valid || storage.policy()?.adminPinHash != stored) {
                    val failNow = android.os.SystemClock.elapsedRealtime()
                    val nextState = exitPinAttempts.recordFailure(failNow)
                    exitPinError = if (nextState.isLocked(failNow)) {
                        val wait = PinAttemptPolicy.formatRemainingTime(nextState.remainingLockMs(failNow))
                        "Demasiados intentos incorrectos. Bloqueado por $wait."
                    } else {
                        val left = nextState.remainingAttemptsBeforeLock()
                        "Código PIN incorrecto ($left ${if (left == 1) "intento restante" else "intentos restantes"})."
                    }
                    exitPinInput = ""
                } else {
                    exitPinAttempts.reset()
                    try {
                        val originalHome = MultiBrandLauncherHelper.findOriginalHomeIntent(this)
                            ?: error("No hay pantalla de inicio disponible")
                        exiting = true
                        policyManager.pauseKiosk(this)
                        startActivity(originalHome)
                        showExitDialogState = false
                        finishAndRemoveTask()
                    } catch (e: Exception) {
                        exiting = false
                        policyManager.resumeKiosk()
                        storage.policy()?.let { policyManager.apply(it, launchKiosk = false) }
                        policyManager.enterLockTask(this)
                        exitPinError = "No se pudo salir: ${e.message}"
                    }
                }
            }
        }
    }

    private fun performUnenroll(clearDeviceOwner: Boolean) {
        exiting = true
        policyManager.exitLockTask(this)
        MdmOverlayNotificationGuard.applyWindowOverlayProtection(this, false)
        thread {
            val result = enrollmentManager.unenrollDevice(clearDeviceOwner = clearDeviceOwner)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess {
                    exiting = false
                    renderedPolicy = null
                    showAppsSectionState = false
                    showDnsSectionState = false
                    showDashboardInLauncherMode = false
                    refreshTick++
                    Toast.makeText(
                        this,
                        if (clearDeviceOwner) {
                            "Dispositivo desenrolado y Device Owner eliminado."
                        } else {
                            "Dispositivo desenrolado correctamente."
                        },
                        Toast.LENGTH_LONG
                    ).show()
                    if (clearDeviceOwner) {
                        MultiBrandLauncherHelper.findOriginalHomeIntent(this)?.let { originalHome ->
                            runCatching { startActivity(originalHome) }
                        }
                    }
                    render()
                }.onFailure { err ->
                    exiting = false
                    Toast.makeText(
                        this,
                        "No se pudo completar el desenrolamiento: ${err.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        currentWebView?.invalidate()
    }

    override fun onDestroy() {
        currentWebView?.destroy()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("auto_launch_pending", autoLaunchPending)
        outState.putBoolean("startup_permissions_requested", startupPermissionsRequested)
        outState.putBoolean("launch_splash_shown", !showLaunchSplashState)
        super.onSaveInstanceState(outState)
    }

    private fun launchAllowedApp(packageName: String) {
        val latest = storage.policy() ?: return
        if (!latest.kioskEnabled || !latest.isAppMode || packageName !in latest.allowedApps || policyManager.isPaused()) return
        try {
            check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) { "Android 11 mínimo para kiosco de aplicaciones" }
            check(policyManager.isDeviceOwner()) { "MDM-EU debe ser Device Owner" }
            DeviceSyncService.start(this)
            policyManager.setAppClosed(packageName, false)
            val libraryManager = DeviceLibraryManager(this)
            if (latest.launcherAutoGrantPermissions) {
                libraryManager.grantRuntimePermissions(packageName)
            } else {
                libraryManager.releaseRuntimePermissions(packageName)
            }
            val launch = packageManager.getLaunchIntentForPackage(packageName)
                ?: error("Aplicación no instalada o sin pantalla principal")
            val options = ActivityOptions.makeBasic().setLockTaskEnabled(true)
            startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), options.toBundle())
        } catch (e: Exception) {
            Toast.makeText(this, e.message, Toast.LENGTH_LONG).show()
        }
    }

    private fun openLibraryFile(item: LibraryItem) {
        val latest = storage.policy() ?: return
        if (!latest.kioskEnabled || latest.kioskType != "launcher" || latest.libraryItems.none { it.sha256 == item.sha256 } || policyManager.isPaused()) return
        try {
            val file = DeviceLibraryManager.cachedFile(this, item)
            check(file.isFile) { "Archivo en descarga" }
            val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
            val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, item.mimeType)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val component = intent.resolveActivity(packageManager) ?: error("Ninguna aplicación puede abrir este archivo")
            check(policyManager.allowTemporaryPackage(component.packageName)) { "MDM-EU debe ser Device Owner" }
            val options = ActivityOptions.makeBasic().setLockTaskEnabled(true)
            startActivity(intent.setComponent(component), options.toBundle())
        } catch (error: Exception) {
            Toast.makeText(this, error.message, Toast.LENGTH_LONG).show()
        }
    }

    private fun decodeLauncherBackground(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val targetWidth = resources.displayMetrics.widthPixels.coerceAtLeast(1)
        val targetHeight = resources.displayMetrics.heightPixels.coerceAtLeast(1)
        var sampleSize = 1
        while (bounds.outWidth / (sampleSize * 2) >= targetWidth && bounds.outHeight / (sampleSize * 2) >= targetHeight) {
            sampleSize *= 2
        }
        return BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sampleSize })
    }

    private fun maybeLaunchSingleApp(policy: Policy) {
        if (resumed && autoLaunchPending && policy.kioskType == "app" && policy.allowedApps.size == 1 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            autoLaunchPending = false
            launchAllowedApp(policy.allowedApps.single())
        }
    }

    private fun render() {
        if (isFinishing || isDestroyed || exiting || policyManager.isPaused()) return
        val policy = storage.policy()
        refreshTick++
        if (policy != null && renderedPolicy == policy) {
            if (policy.kioskEnabled && policy.isAppMode && policy.hasTarget && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                maybeLaunchSingleApp(policy)
            }
            return
        }
        if (policy == null || policy.isAppMode || !policy.kioskEnabled || !policy.hasTarget) {
            currentWebView?.destroy()
            currentWebView = null
        }
        renderedPolicy = policy
        if (storage.hasEnrollment() && policy != null && policy.kioskEnabled && policy.hasTarget) {
            policyManager.applyActivityPolicy(this, policy)
            if (resumed) policyManager.enterLockTask(this)
            if (policy.isAppMode && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                maybeLaunchSingleApp(policy)
            }
        }
    }

    private fun updateBatteryLabel(intent: Intent?) {
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        batteryPercentState = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else null
    }

    private fun currentClockString(): String =
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

    private fun synchronizeNow() {
        if (isSyncingState) return
        isSyncingState = true
        Toast.makeText(this, "Sincronizando con MDM-EU…", Toast.LENGTH_SHORT).show()
        thread {
            val result = syncManager.syncOnce()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                isSyncingState = false
                if (result.error == null) {
                    if (result.changed) {
                        renderedPolicy = null
                    }
                    render()
                    Toast.makeText(
                        this,
                        if (result.changed) "Configuración aplicada" else "Dispositivo sincronizado",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    Toast.makeText(this, "Error de sincronización: ${result.error}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun openWifiSettings() {
        val intent = Intent(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS)
        val component = intent.resolveActivity(packageManager)
        if (component == null) {
            Toast.makeText(this, "Ajustes Wi-Fi no disponibles", Toast.LENGTH_LONG).show()
            return
        }
        if (policyManager.isDeviceOwner() && !policyManager.beginWifiConfiguration(component.packageName)) {
            Toast.makeText(this, "MDM-EU debe ser Device Owner", Toast.LENGTH_LONG).show()
            return
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent.setComponent(component), REQUEST_WIFI_SETTINGS)
        } catch (error: Exception) {
            policyManager.restoreKioskPolicy(storage.policy())
            Toast.makeText(this, "No se pudo abrir Wi-Fi: ${error.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun scheduleStartupPermissionCheck() {
        if (startupPermissionsRequested) return
        startupPermissionsRequested = true
        val delay = if (policyManager.isDeviceOwner()) ADMIN_SETUP_DELAY_MS else 350L
        clockHandler.postDelayed({ showUnifiedPermissionsIfNeeded() }, delay)
    }

    private fun showUnifiedPermissionsIfNeeded() {
        if (isFinishing || isDestroyed) return
        val isOwner = policyManager.isDeviceOwner()
        if (isOwner && !storage.hasEnrollment()) return
        if (PermissionHelper.pendingStepsForBatch(this, isOwner).isNotEmpty()) {
            showUnifiedPermissionsDialog = true
        }
    }

    private fun startAllPermissionsFlow() {
        val isOwner = policyManager.isDeviceOwner()
        val queue = PermissionHelper.pendingStepsForBatch(this, isOwner)
        if (queue.isEmpty()) {
            Toast.makeText(this, "Todos los permisos autorizados.", Toast.LENGTH_SHORT).show()
            return
        }
        isBatchPermissionFlow = true
        permissionBatchQueue = queue
        launchNextBatchStep()
    }

    private fun startSinglePermissionStep(step: PermissionStep) {
        isBatchPermissionFlow = false
        permissionBatchQueue = listOf(step)
        launchNextBatchStep()
    }

    private fun onPermissionStepFinished() {
        if (permissionBatchQueue.isNotEmpty()) {
            launchNextBatchStep()
            return
        }
        val wasBatch = isBatchPermissionFlow
        isBatchPermissionFlow = false
        val remaining = PermissionHelper.pendingStepsForBatch(this, policyManager.isDeviceOwner())
        if (remaining.isEmpty()) {
            if (wasBatch) {
                Toast.makeText(this, "Todos los permisos autorizados.", Toast.LENGTH_SHORT).show()
            }
        } else {
            showUnifiedPermissionsDialog = true
        }
    }

    private fun launchNextBatchStep() {
        while (permissionBatchQueue.isNotEmpty()) {
            val next = permissionBatchQueue.first()
            permissionBatchQueue = permissionBatchQueue.drop(1)
            when (next) {
                PermissionStep.FOREGROUND_RUNTIME -> {
                    val missing = PermissionHelper.missingForegroundRuntimePermissions(this)
                    if (missing.isNotEmpty()) {
                        foregroundPermissionsLauncher.launch(missing.toTypedArray())
                        return
                    }
                }
                PermissionStep.BATTERY_UNRESTRICTED -> {
                    if (!PermissionHelper.isBatteryUnrestricted(this)) {
                        openBatteryUnrestrictedSettings()
                        return
                    }
                }
                PermissionStep.VPN -> {
                    val vpnIntent = VpnService.prepare(this)
                    if (vpnIntent != null) {
                        vpnPermissionLauncher.launch(vpnIntent)
                        return
                    }
                }
                PermissionStep.INSTALL_PACKAGES -> {
                    if (!PermissionHelper.isInstallPackagesGranted(this)) {
                        openInstallSourceSettings()
                        return
                    }
                }
            }
        }
        onPermissionStepFinished()
    }

    private fun openBatteryUnrestrictedSettings() {
        val intent = PermissionHelper.batteryUnrestrictedIntent(this)
        val component = intent?.resolveActivity(packageManager)
        if (intent == null || component == null) {
            Toast.makeText(this, "Ajuste de batería sin restricciones no disponible", Toast.LENGTH_LONG).show()
            onPermissionStepFinished()
            return
        }
        if (policyManager.isDeviceOwner()) {
            if (!policyManager.allowTemporaryPackage(component.packageName)) {
                Toast.makeText(this, "No se pudo autorizar Ajustes en modo kiosco", Toast.LENGTH_LONG).show()
                onPermissionStepFinished()
                return
            }
            policyManager.exitLockTask(this)
        }
        try {
            batteryOptimizationLauncher.launch(intent)
        } catch (error: Exception) {
            policyManager.restoreKioskPolicy(storage.policy())
            Toast.makeText(this, "No se pudo abrir ajuste de batería: ${error.message}", Toast.LENGTH_LONG).show()
            onPermissionStepFinished()
        }
    }

    private fun openInstallSourceSettings() {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
        val component = intent.resolveActivity(packageManager)
        if (component == null) {
            Toast.makeText(this, "Ajuste de instalación no disponible", Toast.LENGTH_LONG).show()
            onPermissionStepFinished()
            return
        }
        if (policyManager.isDeviceOwner()) {
            if (!policyManager.beginInstallSourceConfiguration(component.packageName)) {
                Toast.makeText(this, "Kiosco pausado o sin permisos de administrador", Toast.LENGTH_LONG).show()
                onPermissionStepFinished()
                return
            }
            policyManager.exitLockTask(this)
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_INSTALL_SOURCE_SETTINGS)
        } catch (error: Exception) {
            policyManager.restoreKioskPolicy(storage.policy())
            Toast.makeText(this, "No se pudo abrir el ajuste: ${error.message}", Toast.LENGTH_LONG).show()
            onPermissionStepFinished()
        }
    }

    companion object {
        const val EXTRA_OPEN_LAUNCHER = "open_launcher"
        private const val CLOCK_REFRESH_MS = 30_000L
        private const val REQUEST_WIFI_SETTINGS = 2001
        private const val REQUEST_INSTALL_SOURCE_SETTINGS = 2003
        private const val ADMIN_SETUP_DELAY_MS = 1_200L
        @Volatile private var currentActivity = WeakReference<KioskActivity>(null)

        fun refreshCurrent() {
            currentActivity.get()?.runOnUiThread { currentActivity.get()?.render() }
        }
    }
}
