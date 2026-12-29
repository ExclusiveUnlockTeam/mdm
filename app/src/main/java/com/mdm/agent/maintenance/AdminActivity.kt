package com.mdm.agent.maintenance

import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WorkOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mdm.agent.BuildConfig
import com.mdm.agent.admin.AntiBypassManager
import com.mdm.agent.admin.LocalPolicyController
import com.mdm.agent.admin.PermissionHelper
import com.mdm.agent.admin.PermissionStep
import com.mdm.agent.admin.PolicyManager
import com.mdm.agent.core.AppContainer
import com.mdm.agent.enrollment.EnrollmentManager
import com.mdm.agent.kiosk.KioskActivity
import com.mdm.agent.kiosk.MultiBrandLauncherHelper
import com.mdm.agent.storage.SecureStorage
import com.mdm.agent.sync.DeviceSyncManager
import com.mdm.agent.ui.components.AntiBypassCard
import com.mdm.agent.ui.components.ChangeUnenrollPinDialog
import com.mdm.agent.ui.components.EnrollmentCard
import com.mdm.agent.ui.components.LauncherAppsManagerDialog
import com.mdm.agent.ui.components.PermissionStatusCard
import com.mdm.agent.ui.components.UnenrollPinDialog
import com.mdm.agent.ui.screens.AppNetworkFirewallTab
import com.mdm.agent.ui.screens.DnsSectionTab
import com.mdm.agent.ui.screens.RestrictionsTab
import com.mdm.agent.ui.screens.CompactVpnDnsTopBar
import com.mdm.agent.vpn.MdmOverlayNotificationGuard
import com.mdm.agent.vpn.Prefs
import com.mdm.agent.ui.theme.LocalBrandStyle
import com.mdm.agent.ui.theme.MdmeuTheme
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgAccentSoft
import com.mdm.agent.ui.theme.PgBg
import com.mdm.agent.ui.theme.PgDanger
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgOnAccent
import com.mdm.agent.ui.theme.PgOnAccentMuted
import com.mdm.agent.ui.theme.PgSurface
import com.mdm.agent.ui.theme.PgWarn
import com.mdm.agent.ui.theme.PgWarnSoft
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

class AdminActivity : ComponentActivity() {
    private lateinit var viewModel: AdminViewModel
    private lateinit var storage: SecureStorage
    private lateinit var policyManager: PolicyManager
    private lateinit var enrollmentManager: EnrollmentManager
    private lateinit var localController: LocalPolicyController
    private lateinit var syncManager: DeviceSyncManager
    private lateinit var maintenancePinAttempts: PinAttemptStore

    private var activeSettingsRequest = REQUEST_NONE
    private var permissionBatchQueue by mutableStateOf<List<PermissionStep>>(emptyList())
    private var isBatchPermissionFlow by mutableStateOf(false)
    private var showUnenrollDialog by mutableStateOf(false)
    private var showChangeUnenrollPinDialog by mutableStateOf(false)

    private val foregroundPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.bumpRefresh()
        if (isBatchPermissionFlow) {
            onPermissionStepFinished()
        }
    }

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.bumpRefresh()
        if (isBatchPermissionFlow) onPermissionStepFinished()
    }

    private val batteryOptimizationLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        policyManager.restoreKioskPolicy(storage.policy())
        policyManager.enterLockTask(this)
        viewModel.bumpRefresh()
        if (isBatchPermissionFlow) onPermissionStepFinished()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        viewModel = ViewModelProvider(this)[AdminViewModel::class.java]
        val container = AppContainer.get(this)
        storage = container.secureStorage
        maintenancePinAttempts = PinAttemptStore(this, "admin_maintenance")
        policyManager = container.policyManager
        enrollmentManager = container.enrollmentManager
        localController = container.localPolicyController
        syncManager = container.deviceSyncManager
        val initialPolicy = storage.policy()
        kotlin.concurrent.thread {
            AntiBypassManager.enforceOnly(applicationContext, initialPolicy)
        }
        if (savedInstanceState == null) {
            if (intent.getBooleanExtra(EXTRA_OPEN_APPS, false)) {
                viewModel.selectTab(TAB_HIDDEN_APPS)
            } else if (intent.getBooleanExtra(EXTRA_OPEN_DNS, false)) {
                viewModel.selectTab(TAB_DNS)
            }
            if (storage.policy()?.adminPinHash.isNullOrBlank()) {
                viewModel.unlockMaintenance()
            }
        }
        setContent {
            MdmeuTheme {
                AdminRootScreen()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.bumpRefresh()
        val blockOverlays = Prefs(this).blockMdmOverlaysAndNotifications
        MdmOverlayNotificationGuard.applyWindowOverlayProtection(this, blockOverlays)
        if (blockOverlays) {
            MdmOverlayNotificationGuard.enforceAsync(this)
        }
        if (viewModel.uiState.value.maintenanceUnlocked && activeSettingsRequest != REQUEST_NONE) {
            activeSettingsRequest = REQUEST_NONE
            policyManager.restoreKioskPolicy(storage.policy())
            policyManager.enterLockTask(this)
            if (isBatchPermissionFlow) {
                onPermissionStepFinished()
            }
        }
    }

    @Composable
    private fun AdminRootScreen() {
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()
        val tick = uiState.refreshTick
        val selectedAdminTab = uiState.selectedTab
        val maintenanceUnlocked = uiState.maintenanceUnlocked
        val showEnrollmentDialog = uiState.showEnrollmentDialog
        val brandStyle = LocalBrandStyle.current
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(PgBg)
        ) {
            Surface(
                color = Color.Transparent,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.horizontalGradient(brandStyle.headerGradient))
                    .windowInsetsPadding(WindowInsets.statusBars)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { finish() },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Volver",
                                tint = PgOnAccent
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (selectedAdminTab == TAB_HIDDEN_APPS) "Sección Apps" else "Mantenimiento Exclusive Unlock",
                                style = MaterialTheme.typography.titleMedium,
                                color = PgOnAccent
                            )
                            Text(
                                text = "Agente ${BuildConfig.VERSION_NAME} · build ${BuildConfig.VERSION_CODE}",
                                style = MaterialTheme.typography.labelSmall,
                                color = PgOnAccentMuted
                            )
                        }
                        if (maintenanceUnlocked) {
                            var menuExpanded by remember { mutableStateOf(false) }
                            Box {
                                IconButton(
                                    onClick = { menuExpanded = true },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("admin_header_options_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = "Opciones",
                                        tint = PgOnAccent
                                    )
                                }
                                DropdownMenu(
                                    expanded = menuExpanded,
                                    onDismissRequest = { menuExpanded = false }
                                ) {
                                    DropdownMenuItem(
                                        text = {
                                            val enabled = remember(tick) { Prefs(this@AdminActivity).curatedLauncherEnabled }
                                            Text(if (enabled) "Abrir launcher" else "Activar launcher")
                                        },
                                        leadingIcon = { Icon(Icons.Rounded.Home, contentDescription = null) },
                                        onClick = {
                                            menuExpanded = false
                                            val enabled = Prefs(this@AdminActivity).curatedLauncherEnabled
                                            if (enabled) {
                                                openStandaloneLauncher()
                                            } else {
                                                setStandaloneLauncherEnabled(true)
                                            }
                                        },
                                        modifier = Modifier.testTag("admin_menu_standalone_launcher_item")
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (storage.hasEnrollment()) "Enrollment (Vinculado)" else "Enrollment") },
                                        leadingIcon = { Icon(Icons.Rounded.CloudQueue, contentDescription = null) },
                                        onClick = {
                                            menuExpanded = false
                                            viewModel.setShowEnrollmentDialog(true)
                                        },
                                        modifier = Modifier.testTag("admin_menu_enrollment_item")
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Desenrolar con PIN") },
                                        leadingIcon = { Icon(Icons.Rounded.LockOpen, contentDescription = null) },
                                        onClick = {
                                            menuExpanded = false
                                            showUnenrollDialog = true
                                        },
                                        modifier = Modifier.testTag("admin_menu_unenroll_item")
                                    )
                                }
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        com.mdm.agent.ui.theme.EuGradientGreen,
                                        com.mdm.agent.ui.theme.EuGradientTeal,
                                        com.mdm.agent.ui.theme.EuGradientBlue
                                    )
                                )
                            )
                    )
                }
            }

            if (!maintenanceUnlocked) {
                PinGateScreen()
            } else if (selectedAdminTab == TAB_HIDDEN_APPS) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                ) {
                    AppNetworkFirewallTab(controller = localController)
                }
            } else {
                val isDeviceOwner = policyManager.isDeviceOwner()
                val effectiveTab = if (!isDeviceOwner && selectedAdminTab == TAB_RESTRICTIONS) TAB_GENERAL else selectedAdminTab
                Column(modifier = Modifier.weight(1f)) {
                    if (effectiveTab != TAB_DNS) {
                        CompactVpnDnsTopBar(
                            controller = localController,
                            onScanBlockedPackages = { viewModel.bumpRefresh() }
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        when (effectiveTab) {
                            TAB_GENERAL -> MaintenanceDashboardScreen(tick)
                            TAB_RESTRICTIONS -> RestrictionsTab(controller = localController)
                            else -> DnsSectionTab(controller = localController)
                        }
                    }
                    NavigationBar(
                        containerColor = PgSurface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        val tabs = buildList {
                            add(Triple(TAB_GENERAL, "General", Icons.Rounded.Home))
                            if (isDeviceOwner) {
                                add(Triple(TAB_RESTRICTIONS, "Restricciones", Icons.Rounded.Security))
                            }
                            add(Triple(TAB_DNS, "DNS", Icons.Rounded.Dns))
                        }
                        tabs.forEach { (tabId, label, icon) ->
                            NavigationBarItem(
                                selected = effectiveTab == tabId,
                                onClick = { viewModel.selectTab(tabId) },
                                icon = { Icon(icon, contentDescription = label) },
                                label = {
                                    Text(
                                        text = label,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag("admin_nav_tab_$tabId")
                            )
                        }
                    }
                }
            }
        }

        if (showEnrollmentDialog) {
            val record = enrollmentManager.currentRecord()
            AlertDialog(
                onDismissRequest = { viewModel.setShowEnrollmentDialog(false) },
                containerColor = PgSurface,
                title = { Text("Enrollment") },
                text = {
                    EnrollmentCard(
                        record = record,
                        onEnrollmentChanged = {
                            viewModel.bumpRefresh()
                            KioskActivity.refreshCurrent()
                            viewModel.setShowEnrollmentDialog(false)
                        }
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = { viewModel.setShowEnrollmentDialog(false) },
                        modifier = Modifier.testTag("admin_close_enrollment_dialog_button")
                    ) {
                        Text("Cerrar")
                    }
                }
            )
        }

        if (showUnenrollDialog) {
            UnenrollPinDialog(
                isDeviceOwner = policyManager.isDeviceOwner(),
                onDismiss = { showUnenrollDialog = false },
                onAuthorized = { clearDeviceOwner ->
                    showUnenrollDialog = false
                    performUnenroll(clearDeviceOwner)
                }
            )
        }

        if (showChangeUnenrollPinDialog) {
            ChangeUnenrollPinDialog(
                onDismiss = { showChangeUnenrollPinDialog = false },
                onPinUpdated = {
                    showChangeUnenrollPinDialog = false
                    viewModel.bumpRefresh()
                    Toast.makeText(
                        this@AdminActivity,
                        "PIN de desenrolamiento actualizado.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            )
        }
    }

    @Composable
    private fun PinGateScreen() {
        var pinInput by remember { mutableStateOf("") }
        var showPin by remember { mutableStateOf(false) }
        var errorText by remember {
            val now = android.os.SystemClock.elapsedRealtime()
            val state = maintenancePinAttempts.currentState(now)
            mutableStateOf(
                if (state.isLocked(now)) {
                    val wait = PinAttemptPolicy.formatRemainingTime(state.remainingLockMs(now))
                    "Demasiados intentos incorrectos. Intenta de nuevo en $wait."
                } else null
            )
        }
        var checking by remember { mutableStateOf(false) }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = PgSurface),
                border = BorderStroke(1.dp, PgLine),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp)
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        color = PgAccentSoft,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.size(52.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = PgAccent,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                    Text("Acceso de mantenimiento", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "Ingresa el código PIN configurado en tu consola MDM-EU.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = {
                            pinInput = it
                            errorText = null
                        },
                        label = { Text("Código de mantenimiento") },
                        singleLine = true,
                        isError = errorText != null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = if (showPin) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPin = !showPin }) {
                                Icon(
                                    imageVector = if (showPin) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = "Mostrar u ocultar PIN"
                                )
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_pin_input")
                    )
                    if (errorText != null) {
                        Text(
                            text = errorText!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = PgDanger
                        )
                    }
                    Button(
                        onClick = {
                            val now = android.os.SystemClock.elapsedRealtime()
                            val attemptState = maintenancePinAttempts.currentState(now)
                            if (attemptState.isLocked(now)) {
                                val wait = PinAttemptPolicy.formatRemainingTime(attemptState.remainingLockMs(now))
                                errorText = "Demasiados intentos incorrectos. Intenta de nuevo en $wait."
                                pinInput = ""
                                return@Button
                            }
                            val stored = storage.policy()?.adminPinHash
                            val entered = pinInput
                            checking = true
                            thread {
                                val valid = stored.isNullOrBlank() || PinVerifier.verify(entered, stored)
                                runOnUiThread {
                                    if (!isFinishing && !isDestroyed) {
                                        checking = false
                                        if (valid) {
                                            maintenancePinAttempts.reset()
                                            viewModel.unlockMaintenance()
                                        } else {
                                            val failNow = android.os.SystemClock.elapsedRealtime()
                                            val nextState = maintenancePinAttempts.recordFailure(failNow)
                                            errorText = if (nextState.isLocked(failNow)) {
                                                val wait = PinAttemptPolicy.formatRemainingTime(nextState.remainingLockMs(failNow))
                                                "Demasiados intentos incorrectos. Bloqueado por $wait."
                                            } else {
                                                val left = nextState.remainingAttemptsBeforeLock()
                                                "Código incorrecto ($left ${if (left == 1) "intento restante" else "intentos restantes"})."
                                            }
                                            pinInput = ""
                                        }
                                    }
                                }
                            }
                        },
                        enabled = !checking,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("admin_pin_submit")
                    ) {
                        Text(if (checking) "Verificando…" else "Abrir mantenimiento")
                    }
                }
            }
        }
    }

    @Composable
    private fun MaintenanceDashboardScreen(@Suppress("UNUSED_PARAMETER") tick: Int) {
        val policy = storage.policy()
        val record = enrollmentManager.currentRecord()
        val vpnOptionActivated = PermissionHelper.isNetworkOrVpnActivated(this)
        val runtimePermissions = remember(vpnOptionActivated) {
            PermissionHelper.labeledRuntimePermissions(includeNetwork = vpnOptionActivated)
        }
        val allRuntimePermissionsGranted = PermissionHelper.allRuntimePermissionsGranted(this)
        val installSourceAllowed = PermissionHelper.isInstallPackagesGranted(this)
        val batteryUnrestricted = PermissionHelper.isBatteryUnrestricted(this)
        val vpnPrepared = PermissionHelper.isVpnPrepared(this)
        val isDeviceOwner = policyManager.isDeviceOwner()
        val antiBypassStatus = remember(tick) { AntiBypassManager.currentStatus(this@AdminActivity) }
        val prefs = remember { Prefs(this@AdminActivity) }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                val brandStyle = LocalBrandStyle.current
                Card(
                    shape = RoundedCornerShape(brandStyle.cardCorner),
                    colors = CardDefaults.cardColors(containerColor = brandStyle.accentColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .background(Brush.linearGradient(brandStyle.headerGradient))
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = policy?.organizationName?.takeIf { it.isNotBlank() } ?: "Organización no configurada",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = PgOnAccent
                                )
                                Text(
                                    text = "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PgOnAccentMuted
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = PgOnAccent,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        val lastSyncStr = storage.lastSync().let { ts ->
                            if (ts > 0L) SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(ts))
                            else "Sin sincronizar"
                        }
                        Text(
                            text = "Device Owner: ${if (isDeviceOwner) "Sí" else "No"} · Kiosco: ${if (policy?.kioskEnabled == true) "Activo" else "Inactivo"} · Sync: $lastSyncStr",
                            style = MaterialTheme.typography.labelSmall,
                            color = PgOnAccentMuted
                        )
                    }
                }
            }

            item {
                val brandStyle = LocalBrandStyle.current
                val launcherEnabled = remember(tick) { prefs.curatedLauncherEnabled }
                Card(
                    shape = RoundedCornerShape(brandStyle.cardCorner),
                    colors = CardDefaults.cardColors(containerColor = PgSurface),
                    border = BorderStroke(
                        width = if (launcherEnabled) 1.5.dp else 1.dp,
                        color = if (launcherEnabled) PgAccent.copy(alpha = 0.55f) else PgLine
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                color = PgAccentSoft,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.size(40.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Home,
                                        contentDescription = null,
                                        tint = PgAccent,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Launcher independiente",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = if (launcherEnabled) {
                                        "Activo · iconos originales · sin marca MDM"
                                    } else {
                                        "Sin modo kiosco · iconos originales · sin marca MDM"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (launcherEnabled) PgAccent else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            text = if (launcherEnabled) {
                                "Mantén presionado el reloj en el launcher para volver al panel."
                            } else {
                                "Actívalo directamente sin modo kiosco. Los íconos de tus apps se muestran originales y sin logos ni textos del MDM."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (launcherEnabled) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = { openStandaloneLauncher() },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("admin_open_launcher_button")
                                ) {
                                    Icon(Icons.Rounded.Home, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Abrir launcher")
                                }
                                OutlinedButton(
                                    onClick = { setStandaloneLauncherEnabled(false) },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("admin_disable_launcher_button")
                                ) {
                                    Text("Desactivar")
                                }
                            }
                        } else {
                            Button(
                                onClick = { setStandaloneLauncherEnabled(true) },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("admin_activate_launcher_button")
                            ) {
                                Icon(Icons.Rounded.Home, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Activar launcher")
                            }
                        }

                        var showLauncherAppsDialog by remember { mutableStateOf(false) }
                        OutlinedButton(
                            onClick = { showLauncherAppsDialog = true },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("admin_manage_launcher_apps_button")
                        ) {
                            Icon(Icons.Rounded.Apps, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Agregar o elegir apps")
                        }

                        if (showLauncherAppsDialog) {
                            LauncherAppsManagerDialog(
                                onDismiss = { showLauncherAppsDialog = false },
                                onChanged = { viewModel.bumpRefresh() }
                            )
                        }

                        val blockOverlaysAndNotifs = remember(tick) { prefs.blockMdmOverlaysAndNotifications }
                        val listenerEnabled = remember(tick) {
                            MdmOverlayNotificationGuard.isNotificationListenerEnabled(this@AdminActivity)
                        }

                        HorizontalDivider(color = PgLine)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsOff,
                                contentDescription = null,
                                tint = if (blockOverlaysAndNotifs) PgAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Bloquear superposiciones y avisos MDM",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    text = if (blockOverlaysAndNotifs) {
                                        if (listenerEnabled) {
                                            "Activo · oculta ventanas encima y cancela notificaciones MDM"
                                        } else {
                                            "Superposiciones bloqueadas · falta activar acceso a notificaciones"
                                        }
                                    } else {
                                        "Desactivado"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = blockOverlaysAndNotifs,
                                onCheckedChange = { enabled ->
                                    prefs.blockMdmOverlaysAndNotifications = enabled
                                    MdmOverlayNotificationGuard.applyWindowOverlayProtection(this@AdminActivity, enabled)
                                    if (enabled) {
                                        MdmOverlayNotificationGuard.enforceAsync(this@AdminActivity)
                                    }
                                    viewModel.bumpRefresh()
                                },
                                modifier = Modifier.testTag("admin_block_mdm_overlays_switch")
                            )
                        }

                        if (blockOverlaysAndNotifs && !listenerEnabled) {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        startActivity(MdmOverlayNotificationGuard.notificationListenerSettingsIntent())
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("admin_enable_notification_blocker_button")
                            ) {
                                Icon(
                                    Icons.Rounded.NotificationsOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Permitir bloqueo de notificaciones")
                            }
                        }
                    }
                }
            }

            item {
                val pendingCount = PermissionHelper.pendingStepsForBatch(this@AdminActivity, isDeviceOwner).size
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Permisos del sistema",
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (pendingCount > 0) {
                        Button(
                            onClick = { startAllPermissionsFlow() },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("admin_authorize_all_permissions_button")
                        ) {
                            Text("Autorizar todos los permisos ($pendingCount pendientes)")
                        }
                    }
                }
            }

            item {
                PermissionStatusCard(
                    title = "Administración del dispositivo",
                    description = "Necesaria para la gestión silenciosa y modo kiosco.",
                    granted = isDeviceOwner
                )
            }

            items(runtimePermissions, key = { it.second }) { (label, permission) ->
                PermissionStatusCard(
                    title = label,
                    description = permission,
                    granted = isPermissionGranted(permission)
                )
            }

            if (!allRuntimePermissionsGranted) {
                item {
                    OutlinedButton(
                        onClick = {
                            if (isDeviceOwner) {
                                policyManager.prepareAgentPermissions()
                            }
                            val missingFg = PermissionHelper.missingForegroundRuntimePermissions(this@AdminActivity)
                            if (missingFg.isNotEmpty()) {
                                foregroundPermissionsLauncher.launch(missingFg.toTypedArray())
                            } else {
                                Toast.makeText(this@AdminActivity, "Permisos verificados.", Toast.LENGTH_SHORT).show()
                            }
                            viewModel.bumpRefresh()
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 640.dp)
                            .height(48.dp)
                    ) {
                        Text(if (isDeviceOwner) "Reactivar permisos Android" else "Solicitar permisos Android")
                    }
                }
            }

            item {
                val updatesReady = installSourceAllowed || isDeviceOwner
                PermissionStatusCard(
                    title = "Actualizaciones e instalación de APK",
                    description = if (prefs.allowAppUpdates) {
                        "Permitido: la app puede recibir actualizaciones (servidor MDM, ADB o Play Store) sin perder la configuración."
                    } else {
                        "Autoriza a MDM-EU a instalar APK de la biblioteca y actualizaciones."
                    },
                    granted = updatesReady && prefs.allowAppUpdates,
                    actionLabel = if (!installSourceAllowed) "Autorizar instalación APK" else null,
                    onAction = { openInstallSourceSettings() }
                )
            }

            item {
                PermissionStatusCard(
                    title = "Segundo plano sin restricciones",
                    description = "Permiso total en Android sin drenar batería.",
                    granted = batteryUnrestricted,
                    actionLabel = if (!batteryUnrestricted) "Permitir sin restricciones" else null,
                    onAction = { openBatteryUnrestrictedSettings() }
                )
            }

            if (vpnOptionActivated || vpnPrepared) {
                item {
                    PermissionStatusCard(
                        title = "VPN Local y Firewall por App",
                        description = "Permite filtrar DNS y bloquear Wi-Fi o datos por app sin Admin.",
                        granted = vpnPrepared,
                        actionLabel = if (!vpnPrepared && vpnOptionActivated) "Autorizar VPN" else null,
                        onAction = {
                            VpnService.prepare(this@AdminActivity)?.let { vpnIntent ->
                                vpnPermissionLauncher.launch(vpnIntent)
                            }
                        }
                    )
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = PgSurface),
                    border = BorderStroke(1.dp, PgLine),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                        val isSyncing = uiState.isSyncing
                        val isCheckingUpdate = uiState.isCheckingUpdate
                        Text("Acciones rápidas", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    if (!isSyncing) {
                                        viewModel.setSyncing(true)
                                        Toast.makeText(this@AdminActivity, "Sincronización iniciada…", Toast.LENGTH_SHORT).show()
                                        thread {
                                            val result = syncManager.syncOnce()
                                            runOnUiThread {
                                                if (!isFinishing && !isDestroyed) {
                                                    viewModel.setSyncing(false)
                                                    viewModel.bumpRefresh()
                                                    KioskActivity.refreshCurrent()
                                                    Toast.makeText(
                                                        this@AdminActivity,
                                                        result.error ?: "Sincronización completada",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                            }
                                        }
                                    }
                                },
                                enabled = !isSyncing && storage.hasEnrollment(),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (isSyncing) "Sincronizando…" else "Sincronizar")
                            }
                            OutlinedButton(
                                onClick = {
                                    startActivity(Intent(this@AdminActivity, KioskActivity::class.java))
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Text("Ir al kiosco")
                            }
                        }
                        if (storage.hasEnrollment() && isDeviceOwner) {
                            OutlinedButton(
                                onClick = {
                                    if (!isCheckingUpdate) {
                                        viewModel.setCheckingUpdate(true)
                                        Toast.makeText(this@AdminActivity, "Buscando actualización…", Toast.LENGTH_SHORT).show()
                                        thread {
                                            val outcome = runCatching {
                                                val server = storage.serverUrl() ?: error("Servicio no vinculado")
                                                val cred = storage.credential() ?: error("Sin credencial")
                                                val api = com.mdm.agent.api.MyMDMApi(server, cred)
                                                com.mdm.agent.update.AgentUpdateManager(this@AdminActivity)
                                                    .checkAndInstall(api, force = true)
                                            }
                                            runOnUiThread {
                                                if (!isFinishing && !isDestroyed) {
                                                    viewModel.setCheckingUpdate(false)
                                                    val msg = outcome.fold(
                                                        onSuccess = { started ->
                                                            if (started) "Actualización encontrada; instalando en segundo plano…"
                                                            else "La app ya está actualizada."
                                                        },
                                                        onFailure = { err ->
                                                            com.mdm.agent.api.MyMDMApi.cleanExceptionMessage(
                                                                err,
                                                                "No se pudo verificar actualizaciones."
                                                            )
                                                        }
                                                    )
                                                    Toast.makeText(this@AdminActivity, msg, Toast.LENGTH_LONG).show()
                                                }
                                            }
                                        }
                                    }
                                },
                                enabled = !isCheckingUpdate,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("check_agent_update_button")
                            ) {
                                Text(if (isCheckingUpdate) "Buscando actualización…" else "Buscar actualización de la app")
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                val message = when (
                                    val result = com.mdm.agent.admin.WorkProfileHelper.tryLaunchWorkProfileSetup(this@AdminActivity)
                                ) {
                                    is com.mdm.agent.core.Outcome.Success -> result.value
                                    is com.mdm.agent.core.Outcome.Failure -> result.reason
                                }
                                Toast.makeText(this@AdminActivity, message, Toast.LENGTH_LONG).show()
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("maintenance_work_profile_button")
                        ) {
                            Icon(Icons.Rounded.WorkOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                if (com.mdm.agent.admin.WorkProfileHelper.isWorkProfileActive(this@AdminActivity)) {
                                    "Perfil de trabajo activo"
                                } else {
                                    "Configurar perfil de trabajo"
                                }
                            )
                        }
                        Button(
                            onClick = {
                                startActivity(Intent(this@AdminActivity, KioskActivity::class.java).putExtra("request_exit", true))
                                finish()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = PgWarnSoft,
                                contentColor = PgWarn
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Text("Salir temporalmente del kiosco")
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = PgSurface),
                    border = BorderStroke(1.dp, PgLine),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                color = PgAccentSoft,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.size(40.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.LockOpen,
                                        contentDescription = null,
                                        tint = PgAccent,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Desenrolamiento con PIN",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = if (storage.unenrollPinHash().isNullOrBlank()) {
                                        "PIN predeterminado activo · puedes cambiarlo aquí"
                                    } else {
                                        "PIN personalizado activo"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Button(
                            onClick = { showUnenrollDialog = true },
                            colors = ButtonDefaults.buttonColors(containerColor = PgDanger),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("admin_unenroll_pin_button")
                        ) {
                            Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Desenrolar con PIN")
                        }
                        OutlinedButton(
                            onClick = { showChangeUnenrollPinDialog = true },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("admin_change_unenroll_pin_button")
                        ) {
                            Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Cambiar PIN de desenrolamiento")
                        }
                    }
                }
            }

            item {
                AntiBypassCard(
                    status = antiBypassStatus,
                    onToggleMaster = { enabled ->
                        prefs.antiBypassEnabled = enabled
                        AntiBypassManager.enforce(this@AdminActivity, storage.policy())
                        viewModel.bumpRefresh()
                    },
                    onToggleWatchdog = { enabled ->
                        prefs.antiBypassWatchdogEnabled = enabled
                        AntiBypassManager.enforce(this@AdminActivity, storage.policy())
                        viewModel.bumpRefresh()
                    },
                    onToggleBlockForceStop = { enabled ->
                        prefs.antiBypassBlockForceStop = enabled
                        AntiBypassManager.enforce(this@AdminActivity, storage.policy())
                        viewModel.bumpRefresh()
                    },
                    onApplyHardening = {
                        prefs.antiBypassEnabled = true
                        val updated = AntiBypassManager.enforce(this@AdminActivity, storage.policy())
                        viewModel.bumpRefresh()
                        if (!PermissionHelper.isBatteryUnrestricted(this@AdminActivity)) {
                            openBatteryUnrestrictedSettings()
                        } else {
                            Toast.makeText(
                                this@AdminActivity,
                                "Blindaje Anti-Bypass aplicado (${updated.assessment.protectedLayers}/${updated.assessment.totalLayers} capas).",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    onRequestBatteryUnrestricted = { openBatteryUnrestrictedSettings() },
                    onOpenAppDetails = { openApplicationDetails() },
                    onOpenDataSaver = { openDataSaverSettings() },
                    onOpenOemPowerSettings = { openOemPowerSettings() },
                    modifier = Modifier.widthIn(max = 640.dp)
                )
            }
        }
    }

    private fun isPermissionGranted(permission: String): Boolean =
        PermissionHelper.isGranted(this, permission)

    private fun openInstallSourceSettings() {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
        val component = intent.resolveActivity(packageManager)
        if (component == null) {
            showUnavailable("Ajuste de instalación no disponible")
            return
        }
        if (policyManager.isDeviceOwner() && !policyManager.beginInstallSourceConfiguration(component.packageName)) {
            showUnavailable("No se pudo autorizar Ajustes en modo kiosco")
            return
        }
        openProtectedSettings(intent, REQUEST_INSTALL_SOURCE)
    }

    private fun openApplicationDetails() {
        openProtectedSettings(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
            REQUEST_APP_DETAILS,
        )
    }

    private fun openDataSaverSettings() {
        val intent = AntiBypassManager.dataSaverExemptionIntent(this)
        if (intent == null) {
            showUnavailable("Ajuste de datos en segundo plano no disponible")
            return
        }
        openProtectedSettings(intent, REQUEST_DATA_SAVER)
    }

    private fun openOemPowerSettings() {
        val intent = AntiBypassManager.oemPowerIntent(this)
        if (intent == null) {
            showUnavailable("Ajustes de batería del fabricante no disponibles")
            return
        }
        openProtectedSettings(intent, REQUEST_OEM_POWER)
    }

    private fun openProtectedSettings(intent: Intent, requestCode: Int) {
        val component = intent.resolveActivity(packageManager)
        if (component == null) {
            showUnavailable("Ajuste de Android no disponible")
            return
        }
        if (policyManager.isDeviceOwner()) {
            if (!policyManager.allowTemporaryPackage(component.packageName)) {
                showUnavailable("No se pudo autorizar Ajustes en modo kiosco")
                return
            }
            policyManager.exitLockTask(this)
        }
        activeSettingsRequest = requestCode
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, requestCode)
        } catch (error: Exception) {
            activeSettingsRequest = REQUEST_NONE
            policyManager.restoreKioskPolicy(storage.policy())
            policyManager.enterLockTask(this)
            showUnavailable("No se pudo abrir el ajuste: ${error.message}")
        }
    }

    private fun startAllPermissionsFlow() {
        val isOwner = policyManager.isDeviceOwner()
        if (isOwner) {
            policyManager.prepareAgentPermissions()
        }
        val queue = PermissionHelper.pendingStepsForBatch(this, isOwner)
        if (queue.isEmpty()) {
            Toast.makeText(this, "Todos los permisos autorizados.", Toast.LENGTH_SHORT).show()
            return
        }
        isBatchPermissionFlow = true
        permissionBatchQueue = queue
        launchNextBatchStep()
    }

    private fun onPermissionStepFinished() {
        if (permissionBatchQueue.isNotEmpty()) {
            launchNextBatchStep()
            return
        }
        isBatchPermissionFlow = false
        val remaining = PermissionHelper.pendingStepsForBatch(this, policyManager.isDeviceOwner())
        val msg = if (remaining.isEmpty()) {
            "Todos los permisos autorizados."
        } else {
            "Quedan ${remaining.size} permisos pendientes por activar."
        }
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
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
            showUnavailable("Ajuste de batería sin restricciones no disponible")
            if (isBatchPermissionFlow) onPermissionStepFinished()
            return
        }
        if (policyManager.isDeviceOwner()) {
            if (!policyManager.allowTemporaryPackage(component.packageName)) {
                showUnavailable("No se pudo autorizar Ajustes en modo kiosco")
                if (isBatchPermissionFlow) onPermissionStepFinished()
                return
            }
            policyManager.exitLockTask(this)
        }
        try {
            batteryOptimizationLauncher.launch(intent)
        } catch (error: Exception) {
            policyManager.restoreKioskPolicy(storage.policy())
            policyManager.enterLockTask(this)
            showUnavailable("No se pudo abrir ajuste de batería: ${error.message}")
            if (isBatchPermissionFlow) onPermissionStepFinished()
        }
    }

    private fun setStandaloneLauncherEnabled(enabled: Boolean) {
        Prefs(this).curatedLauncherEnabled = enabled
        if (enabled && policyManager.isPaused()) {
            runCatching { policyManager.resumeKiosk() }
        }
        policyManager.syncCuratedLauncherHome(enabled)
        if (enabled && Prefs(this).blockMdmOverlaysAndNotifications) {
            MdmOverlayNotificationGuard.enforceAsync(this)
        }
        viewModel.bumpRefresh()
        if (enabled) {
            val homeSetupIntent = if (!policyManager.isDeviceOwner() && !MultiBrandLauncherHelper.isDefaultHomeLauncher(this)) {
                MultiBrandLauncherHelper.buildDefaultHomeSetupIntent(this)
            } else {
                null
            }
            val launcherIntent = Intent(this, KioskActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra(KioskActivity.EXTRA_OPEN_LAUNCHER, true)
            }
            startActivity(launcherIntent)
            homeSetupIntent?.let { runCatching { startActivity(it) } }
            finish()
        } else {
            Toast.makeText(this, "Launcher independiente desactivado.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openStandaloneLauncher() {
        val intent = Intent(this, KioskActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(KioskActivity.EXTRA_OPEN_LAUNCHER, true)
        }
        startActivity(intent)
        finish()
    }

    private fun performUnenroll(clearDeviceOwner: Boolean) {
        policyManager.exitLockTask(this)
        MdmOverlayNotificationGuard.applyWindowOverlayProtection(this, false)
        thread {
            val result = enrollmentManager.unenrollDevice(clearDeviceOwner = clearDeviceOwner)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess {
                    viewModel.bumpRefresh()
                    KioskActivity.refreshCurrent()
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
                        finish()
                    }
                }.onFailure { err ->
                    Toast.makeText(
                        this,
                        "No se pudo completar el desenrolamiento: ${err.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun showUnavailable(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    companion object {
        const val EXTRA_OPEN_APPS = "open_apps_section"
        const val EXTRA_OPEN_DNS = "open_dns_section"
        private const val TAB_GENERAL = 0
        private const val TAB_RESTRICTIONS = 2
        private const val TAB_DNS = 3
        private const val TAB_HIDDEN_APPS = 99
        private const val REQUEST_NONE = 0
        private const val REQUEST_APP_DETAILS = 3002
        private const val REQUEST_INSTALL_SOURCE = 3003
        private const val REQUEST_DATA_SAVER = 3004
        private const val REQUEST_OEM_POWER = 3005
    }
}
