package com.mdm.agent.kiosk

import android.Manifest
import android.app.ActivityOptions
import android.content.BroadcastReceiver
import android.content.ComponentName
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import com.google.android.gms.common.api.ResolvableApiException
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
import com.mdm.agent.ui.components.UnifiedPermissionsDialog
import com.mdm.agent.ui.screens.AgentDashboardScreen
import com.mdm.agent.ui.screens.AppsFirewallSubScreen
import com.mdm.agent.ui.screens.ConsoleAdbSubScreen
import com.mdm.agent.ui.screens.CuratedHomeLauncherScreen
import com.mdm.agent.ui.screens.KioskAppEntry
import com.mdm.agent.ui.screens.KioskAppsListScreen
import com.mdm.agent.ui.screens.KioskLauncherItem
import com.mdm.agent.ui.screens.KioskLauncherScreen
import com.mdm.agent.ui.screens.KioskTopHeader
import com.mdm.agent.ui.screens.LauncherConfigSubScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.mdm.agent.ui.theme.MdmeuTheme
import com.mdm.agent.ui.theme.PgBg
import com.mdm.agent.ui.theme.PgDanger
import com.mdm.agent.ui.theme.PgSurface
import com.mdm.agent.vpn.BlocklistRepository
import com.mdm.agent.vpn.MdmVpnService
import com.mdm.agent.vpn.Prefs
import java.io.File
import java.lang.ref.WeakReference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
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
    private var showConsoleAdbState by mutableStateOf(false)
    private var showLauncherConfigState by mutableStateOf(false)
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

    private val backgroundLocationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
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

    private val defaultHomeLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        refreshTick++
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
        storage = SecureStorage(this)
        prefs = Prefs(this)
        exitPinAttempts = PinAttemptStore(this, "kiosk_exit")
        policyManager = PolicyManager(this)
        enrollmentManager = EnrollmentManager(this)
        policyManager.resumeKiosk()
        storage.policy()?.let { policyManager.apply(it, launchKiosk = false) }
        syncManager = DeviceSyncManager(this)

        updateBatteryLabel(registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))

        setContent {
            MdmeuTheme {
                KioskRootContent()
            }
        }

        if (!storage.hasEnrollment() && ProvisioningExtrasStore.load(this) != null) {
            isProvisioningState = true
            provisioningErrorState = null
            thread {
                try {
                    ProvisioningRunner.runIfNeeded(this)
                    runOnUiThread {
                        isProvisioningState = false
                        render()
                        scheduleStartupPermissionCheck()
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        isProvisioningState = false
                        provisioningErrorState = MyMDMApi.cleanExceptionMessage(e, "Error en aprovisionamiento")
                        render()
                    }
                }
            }
            return
        }

        DeviceSyncService.start(this)
        prefetchRemoteDnsBlacklist()
        if (policyManager.isDeviceOwner()) {
            thread {
                com.mdm.agent.admin.AntiResetGuard.activateQrAntiResetLock(applicationContext)
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) refreshTick++
                }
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
        val hasEnrollment = storage.hasEnrollment()
        val policy = storage.policy()
        val record: EnrollmentRecord? = enrollmentManager.currentRecord()
        val isDeviceOwner = policyManager.isDeviceOwner()
        val activeKiosk = hasEnrollment && policy != null && policy.kioskEnabled && policy.hasTarget && !exiting && !policyManager.isPaused()
        val curatedLauncherEnabled = remember(tick) { prefs.curatedLauncherEnabled }
        val isDefaultHome = remember(tick) { MultiBrandLauncherHelper.isDefaultHomeLauncher(this@KioskActivity) }
        val brandFamily = remember { MultiBrandLauncherHelper.currentBrandFamily() }
        var curatedApps by remember { mutableStateOf<List<CuratedLauncherApp>>(emptyList()) }

        LaunchedEffect(tick, curatedLauncherEnabled, activeKiosk) {
            if (!activeKiosk && curatedLauncherEnabled) {
                curatedApps = withContext(Dispatchers.IO) {
                    MultiBrandLauncherHelper.loadAllowedApps(this@KioskActivity, prefs)
                }
            }
        }

        if (activeKiosk) {
            BackHandler(enabled = true) {
                if (!policy!!.isAppMode) {
                    navigateWebViewBack()
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(PgBg)
        ) {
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
                onOpenAppsFirewall = {
                    if (activeKiosk) {
                        startActivity(
                            Intent(this@KioskActivity, AdminActivity::class.java)
                                .putExtra(AdminActivity.EXTRA_OPEN_APPS, true)
                        )
                    } else {
                        showConsoleAdbState = false
                        showLauncherConfigState = false
                        showAppsSectionState = true
                    }
                },
                onOpenConsoleAdb = {
                    if (activeKiosk) {
                        startActivity(
                            Intent(this@KioskActivity, AdminActivity::class.java)
                                .putExtra(AdminActivity.EXTRA_OPEN_CONSOLE_ADB, true)
                        )
                    } else {
                        showAppsSectionState = false
                        showLauncherConfigState = false
                        showConsoleAdbState = true
                    }
                },
                onOpenLauncherConfig = {
                    showAppsSectionState = false
                    showConsoleAdbState = false
                    showLauncherConfigState = true
                },
                onOpenDashboard = if (curatedLauncherEnabled && !activeKiosk && !showDashboardInLauncherMode) {
                    {
                        showAppsSectionState = false
                        showConsoleAdbState = false
                        showLauncherConfigState = false
                        showDashboardInLauncherMode = true
                    }
                } else {
                    null
                },
                onRequestExit = { showExitDialog() }
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when {
                    isProvisioningState -> {
                        ProvisioningInProgressView()
                    }

                    showLauncherConfigState && !activeKiosk -> {
                        LauncherConfigSubScreen(
                            isDefaultHome = isDefaultHome,
                            brandFamily = brandFamily,
                            onSetDefaultHome = { requestDefaultHomeLauncher() },
                            onOpenHomeSettings = { openHomeSettingsFallback() },
                            onConfigChanged = {
                                policyManager.syncCuratedLauncherHome(prefs.curatedLauncherEnabled)
                                refreshTick++
                            },
                            onOpenLauncherNow = {
                                showLauncherConfigState = false
                                showDashboardInLauncherMode = false
                                refreshTick++
                            },
                            onBack = { showLauncherConfigState = false }
                        )
                    }

                    showAppsSectionState && !activeKiosk -> {
                        val controller = remember(this@KioskActivity) { LocalPolicyController(this@KioskActivity) }
                        AppsFirewallSubScreen(
                            controller = controller,
                            onBack = { showAppsSectionState = false }
                        )
                    }

                    showConsoleAdbState && !activeKiosk -> {
                        ConsoleAdbSubScreen(
                            isDeviceOwner = isDeviceOwner,
                            onBack = { showConsoleAdbState = false }
                        )
                    }

                    !activeKiosk && curatedLauncherEnabled && !showDashboardInLauncherMode -> {
                        CuratedHomeLauncherScreen(
                            apps = curatedApps,
                            brandFamily = brandFamily,
                            isDefaultHome = isDefaultHome,
                            onLaunchApp = { launchCuratedLauncherApp(it) },
                            onSetDefaultHome = { requestDefaultHomeLauncher() },
                            onOpenConfig = {
                                showAppsSectionState = false
                                showConsoleAdbState = false
                                showLauncherConfigState = true
                            }
                        )
                    }

                    !hasEnrollment -> {
                        BackHandler(enabled = curatedLauncherEnabled && showDashboardInLauncherMode) {
                            showDashboardInLauncherMode = false
                        }
                        val subtitle = provisioningErrorState?.let {
                            "Aprovisionamiento pendiente ($it). Puedes enrolar manualmente con URL y token."
                        } ?: "Vincula este dispositivo con el servidor MDM-EU usando un token de enrolamiento."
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
                            onOpenLauncherConfig = { showLauncherConfigState = true },
                            onToggleCuratedLauncher = { toggleCuratedLauncher(it) },
                            onSetDefaultHome = { requestDefaultHomeLauncher() },
                            curatedLauncherEnabled = curatedLauncherEnabled,
                            isDefaultHome = isDefaultHome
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
                            onOpenLauncherConfig = { showLauncherConfigState = true },
                            onToggleCuratedLauncher = { toggleCuratedLauncher(it) },
                            onSetDefaultHome = { requestDefaultHomeLauncher() },
                            curatedLauncherEnabled = curatedLauncherEnabled,
                            isDefaultHome = isDefaultHome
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
                            onOpenLauncherConfig = { showLauncherConfigState = true },
                            onToggleCuratedLauncher = { toggleCuratedLauncher(it) },
                            onSetDefaultHome = { requestDefaultHomeLauncher() },
                            curatedLauncherEnabled = curatedLauncherEnabled,
                            isDefaultHome = isDefaultHome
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
                            onOpenLauncherConfig = { showLauncherConfigState = true },
                            onToggleCuratedLauncher = { toggleCuratedLauncher(it) },
                            onSetDefaultHome = { requestDefaultHomeLauncher() },
                            curatedLauncherEnabled = curatedLauncherEnabled,
                            isDefaultHome = isDefaultHome
                        )
                    }

                    policy.isAppMode && policy.kioskType == "launcher" -> {
                        val bgColor = runCatching {
                            Color(AndroidColor.parseColor(policy.launcherBackgroundColor))
                        }.getOrDefault(Color(0xFF0E1620))
                        val bgBitmap = policy.launcherBackground?.let { item ->
                            val file = DeviceLibraryManager.cachedFile(this@KioskActivity, item)
                            if (file.isFile) decodeLauncherBackground(file) else null
                        }
                        val items = buildLauncherItems(policy, tick)
                        KioskLauncherScreen(
                            backgroundColor = bgColor,
                            backgroundBitmap = bgBitmap,
                            items = items
                        )
                    }

                    policy.isAppMode -> {
                        val apps = buildAppEntries(policy, tick)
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
                onOpenRestrictedSettings = {
                    showUnifiedPermissionsDialog = false
                    openRestrictedApplicationDetails()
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
        KioskScreenSnapshot.attach(this)
        storage.policy()?.let { if (it.kioskEnabled && it.hasTarget) policyManager.enterLockTask(this) }
        refreshTick++
        render()
    }

    override fun onPause() {
        resumed = false
        if (currentActivity.get() === this) currentActivity.clear()
        KioskScreenSnapshot.detach(this)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val homeRequested = intent.hasCategory(Intent.CATEGORY_HOME)
        if (intent.hasCategory(Intent.CATEGORY_LAUNCHER) || homeRequested) autoLaunchPending = true
        policyManager.resumeKiosk()
        storage.policy()?.let { policyManager.apply(it, launchKiosk = false) }
        if (homeRequested && prefs.curatedLauncherEnabled) {
            showAppsSectionState = false
            showConsoleAdbState = false
            showLauncherConfigState = false
            showDashboardInLauncherMode = false
        }
        render()
        if (homeRequested) {
            val policy = storage.policy()
            if (policy != null && policy.kioskEnabled && !policy.isAppMode && policy.hasTarget) {
                currentWebView?.stopLoading()
                currentWebView?.loadUrl(policy.url)
            }
        }
        if (intent.getBooleanExtra("request_exit", false)) showExitDialog()
    }

    private fun toggleCuratedLauncher(enabled: Boolean) {
        prefs.curatedLauncherEnabled = enabled
        policyManager.syncCuratedLauncherHome(enabled)
        if (enabled) {
            showDashboardInLauncherMode = false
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

    private fun requestDefaultHomeLauncher() {
        if (MultiBrandLauncherHelper.isDefaultHomeLauncher(this)) {
            Toast.makeText(this, "MDM-EU ya es el launcher predeterminado", Toast.LENGTH_SHORT).show()
            refreshTick++
            return
        }
        val intent = MultiBrandLauncherHelper.buildDefaultHomeSetupIntent(this)
        if (intent == null) {
            Toast.makeText(this, "Ajustes de pantalla de inicio no disponibles en este equipo", Toast.LENGTH_LONG).show()
            return
        }
        runCatching {
            defaultHomeLauncher.launch(intent)
        }.onFailure {
            openHomeSettingsFallback()
        }
    }

    private fun openHomeSettingsFallback() {
        val intent = MultiBrandLauncherHelper.buildHomeSettingsFallbackIntent(this)
        if (intent == null) {
            Toast.makeText(this, "No se pudo abrir Ajustes de Inicio", Toast.LENGTH_LONG).show()
            return
        }
        runCatching {
            defaultHomeLauncher.launch(intent)
        }.onFailure { error ->
            Toast.makeText(this, "No se pudo abrir Ajustes de Inicio: ${error.message}", Toast.LENGTH_LONG).show()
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
        if (requestCode == REQUEST_LOCATION_SETTINGS) {
            policyManager.restoreKioskPolicy(storage.policy())
            val message = if (resultCode == RESULT_OK) {
                "Precisión de ubicación activada. Reintenta la solicitud."
            } else {
                "La precisión de ubicación no fue activada."
            }
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
        if (requestCode == REQUEST_INSTALL_SOURCE_SETTINGS) {
            policyManager.restoreKioskPolicy(storage.policy())
            refreshTick++
            onPermissionStepFinished()
        }
        if (requestCode == REQUEST_SCREEN_CAPTURE_SETTINGS) {
            policyManager.restoreKioskPolicy(storage.policy())
            refreshTick++
            if (!ManagedScreenCaptureService.isEnabled(this)) {
                Toast.makeText(
                    this,
                    "Si Android bloqueó Accesibilidad, usa «Permitir ajustes restringidos» en la ventana de permisos.",
                    Toast.LENGTH_LONG
                ).show()
            }
            onPermissionStepFinished()
        }
        if (requestCode == REQUEST_RESTRICTED_APP_DETAILS) {
            policyManager.restoreKioskPolicy(storage.policy())
            refreshTick++
            openBackgroundScreenCaptureSettings()
        }
    }

    private fun showExitDialog() {
        if (showExitDialogState || exiting) return
        val stored = storage.policy()?.adminPinHash
        if (stored.isNullOrBlank()) {
            showMissingPinDialog = true
            return
        }
        val state = exitPinAttempts.currentState()
        exitPinInput = ""
        exitPinError = if (state.isLocked(System.currentTimeMillis())) {
            val wait = PinAttemptPolicy.formatRemainingTime(state.remainingLockMs(System.currentTimeMillis()))
            "Demasiados intentos incorrectos. Intenta de nuevo en $wait."
        } else {
            null
        }
        showExitPin = false
        exitVerifying = false
        showExitDialogState = true
    }

    private fun verifyAndExitKiosk() {
        val now = System.currentTimeMillis()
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
                    val failNow = System.currentTimeMillis()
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
                        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                        val launcher = packageManager.queryIntentActivities(home, 0)
                            .firstOrNull { it.activityInfo.packageName != packageName }
                            ?: error("No hay pantalla de inicio disponible")
                        exiting = true
                        policyManager.pauseKiosk(this)
                        startActivity(
                            home.setComponent(ComponentName(launcher.activityInfo.packageName, launcher.activityInfo.name))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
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

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        currentWebView?.invalidate()
    }

    override fun onDestroy() {
        currentWebView?.destroy()
        KioskScreenSnapshot.detach(this)
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("auto_launch_pending", autoLaunchPending)
        outState.putBoolean("startup_permissions_requested", startupPermissionsRequested)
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
                PermissionStep.BACKGROUND_LOCATION -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && PermissionHelper.needsBackgroundLocation(this)) {
                        backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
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
                PermissionStep.ACCESSIBILITY -> {
                    if (!PermissionHelper.isAccessibilityCaptureGranted(this)) {
                        openBackgroundScreenCaptureSettings()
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

    private fun openBackgroundScreenCaptureSettings() {
        if (policyManager.isDeviceOwner() && !policyManager.permitManagedAccessibilityService()) {
            Toast.makeText(this, "MDM-EU debe estar autorizado por la política de accesibilidad.", Toast.LENGTH_LONG).show()
            onPermissionStepFinished()
            return
        }
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        val component = intent.resolveActivity(packageManager)
        if (component == null) {
            Toast.makeText(this, "Ajuste de captura de pantalla no disponible", Toast.LENGTH_LONG).show()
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
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_SCREEN_CAPTURE_SETTINGS)
        } catch (error: Exception) {
            policyManager.restoreKioskPolicy(storage.policy())
            Toast.makeText(this, "No se pudo abrir el ajuste: ${error.message}", Toast.LENGTH_LONG).show()
            onPermissionStepFinished()
        }
    }

    private fun openRestrictedApplicationDetails() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        val component = intent.resolveActivity(packageManager)
        if (component == null) {
            Toast.makeText(this, "Ficha MDM-EU no disponible", Toast.LENGTH_LONG).show()
            showUnifiedPermissionsDialog = true
            return
        }
        if (policyManager.isDeviceOwner()) {
            if (!policyManager.allowTemporaryPackage(component.packageName)) {
                Toast.makeText(this, "Ficha MDM-EU bloqueada en kiosco", Toast.LENGTH_LONG).show()
                showUnifiedPermissionsDialog = true
                return
            }
            policyManager.exitLockTask(this)
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_RESTRICTED_APP_DETAILS)
        } catch (error: Exception) {
            policyManager.restoreKioskPolicy(storage.policy())
            Toast.makeText(this, "No se pudo abrir la ficha: ${error.message}", Toast.LENGTH_LONG).show()
            showUnifiedPermissionsDialog = true
        }
    }

    companion object {
        private const val CLOCK_REFRESH_MS = 30_000L
        private const val REQUEST_WIFI_SETTINGS = 2001
        private const val REQUEST_LOCATION_SETTINGS = 2002
        private const val REQUEST_INSTALL_SOURCE_SETTINGS = 2003
        private const val REQUEST_SCREEN_CAPTURE_SETTINGS = 2004
        private const val REQUEST_RESTRICTED_APP_DETAILS = 2005
        private const val ADMIN_SETUP_DELAY_MS = 1_200L
        @Volatile private var currentActivity = WeakReference<KioskActivity>(null)

        fun requestLocationSettingsResolution(resolution: ResolvableApiException): Boolean {
            val activity = currentActivity.get() ?: return false
            val completed = CountDownLatch(1)
            var started = false
            activity.runOnUiThread {
                started = runCatching {
                    check(activity.policyManager.beginLocationConfiguration("com.google.android.gms"))
                    resolution.startResolutionForResult(activity, REQUEST_LOCATION_SETTINGS)
                    true
                }.onFailure {
                    activity.policyManager.restoreKioskPolicy(activity.storage.policy())
                    Toast.makeText(activity, "No se pudo abrir ubicación: ${it.message}", Toast.LENGTH_LONG).show()
                }.getOrDefault(false)
                completed.countDown()
            }
            return completed.await(5, TimeUnit.SECONDS) && started
        }

        fun refreshCurrent() {
            currentActivity.get()?.runOnUiThread { currentActivity.get()?.render() }
        }
    }
}
