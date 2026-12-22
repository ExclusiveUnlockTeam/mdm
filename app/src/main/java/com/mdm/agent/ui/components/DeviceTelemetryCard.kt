package com.mdm.agent.ui.components

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mdm.agent.enrollment.EnrollmentRecord
import com.mdm.agent.ui.theme.EuGradientTeal
import com.mdm.agent.ui.theme.JetBrainsMonoFamily
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgAccentCyan
import com.mdm.agent.ui.theme.PgAccentSoft
import com.mdm.agent.ui.theme.PgDanger
import com.mdm.agent.ui.theme.PgDangerSoft
import com.mdm.agent.ui.theme.PgInk
import com.mdm.agent.ui.theme.PgKeyBg
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgMuted
import com.mdm.agent.ui.theme.PgOk
import com.mdm.agent.ui.theme.PgOkSoft
import com.mdm.agent.ui.theme.PgSurface
import com.mdm.agent.ui.theme.PgWarn
import com.mdm.agent.ui.theme.PgWarnSoft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class EnrollmentDotLevel(val label: String) {
    GREEN("Enrolado"),
    YELLOW("Parcial"),
    RED("Sin vincular")
}

data class DeviceTelemetryInfo(
    val displayName: String,
    val manufacturer: String,
    val modelCode: String,
    val deviceCode: String,
    val socName: String,
    val androidVersion: String,
    val sdkInt: Int,
    val securityPatch: String,
    val kernelRelease: String,
    val kernelShort: String,
    val abi: String,
    val is64Bit: Boolean,
    val ramTotalBytes: Long,
    val ramAvailBytes: Long,
    val storageTotalBytes: Long,
    val storageUsedBytes: Long,
    val fingerprint: String
) {
    val ramUsedBytes: Long get() = (ramTotalBytes - ramAvailBytes).coerceAtLeast(0L)

    fun toDiagnosticsText(
        enrollmentLabel: String,
        deviceId: String?,
        isDeviceOwner: Boolean
    ): String = buildString {
        appendLine("Dispositivo: $displayName ($deviceCode)")
        appendLine("Modelo: $modelCode")
        appendLine("Fabricante: $manufacturer")
        appendLine("SoC: $socName")
        appendLine("Android: $androidVersion (SDK $sdkInt)")
        appendLine("Parche: $securityPatch")
        appendLine("Kernel: $kernelRelease")
        appendLine("ABI: $abi")
        appendLine("Enrollment: $enrollmentLabel${if (!deviceId.isNullOrBlank()) " ($deviceId)" else ""}")
        appendLine("Device Owner: ${if (isDeviceOwner) "Sí" else "No"}")
        if (ramTotalBytes > 0L) {
            appendLine("RAM: ${formatGb(ramUsedBytes)} / ${formatGb(ramTotalBytes)}")
        }
        if (storageTotalBytes > 0L) {
            appendLine("Almacenamiento: ${formatGb(storageUsedBytes)} / ${formatGb(storageTotalBytes)}")
        }
        append("Fingerprint: $fingerprint")
    }

    companion object {
        fun formatGb(bytes: Long): String {
            if (bytes <= 0L) return "0 GB"
            val gb = bytes / (1024.0 * 1024.0 * 1024.0)
            return String.format(Locale.US, "%.1f GB", gb)
        }
    }
}

object DeviceTelemetryCollector {
    fun resolveEnrollmentDot(
        isEnrolled: Boolean,
        isDeviceOwner: Boolean,
        hasPendingQr: Boolean
    ): Pair<EnrollmentDotLevel, String> = when {
        isEnrolled && isDeviceOwner -> EnrollmentDotLevel.GREEN to "Enrolado"
        isEnrolled -> EnrollmentDotLevel.YELLOW to "Sin DO"
        hasPendingQr -> EnrollmentDotLevel.YELLOW to "Pendiente"
        isDeviceOwner -> EnrollmentDotLevel.YELLOW to "Sin vincular"
        else -> EnrollmentDotLevel.RED to "Sin vincular"
    }

    fun collect(context: Context): DeviceTelemetryInfo {
        val rawMfg = Build.MANUFACTURER.orEmpty().trim()
        val mfg = rawMfg.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
        val model = Build.MODEL.orEmpty().trim().ifBlank { "Android" }
        val displayName = if (mfg.isNotBlank() && !model.startsWith(mfg, ignoreCase = true)) {
            "$mfg $model"
        } else {
            model
        }
        val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.orEmpty().takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
        } else {
            null
        } ?: Build.HARDWARE.orEmpty().ifBlank { "Desconocido" }

        val fullKernel = System.getProperty("os.version").orEmpty().ifBlank { "—" }
        val shortKernel = fullKernel
            .substringBefore("+")
            .substringBefore("-android")
            .take(16)
            .ifBlank { "—" }

        val memInfo = ActivityManager.MemoryInfo()
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        runCatching { am?.getMemoryInfo(memInfo) }

        var stTotal = 0L
        var stUsed = 0L
        runCatching {
            val stat = StatFs(Environment.getDataDirectory().path)
            stTotal = stat.totalBytes
            stUsed = (stat.totalBytes - stat.availableBytes).coerceAtLeast(0L)
        }

        return DeviceTelemetryInfo(
            displayName = displayName,
            manufacturer = mfg.ifBlank { "—" },
            modelCode = model,
            deviceCode = Build.DEVICE.orEmpty().ifBlank { "—" },
            socName = soc,
            androidVersion = Build.VERSION.RELEASE.orEmpty().ifBlank { "—" },
            sdkInt = Build.VERSION.SDK_INT,
            securityPatch = Build.VERSION.SECURITY_PATCH.orEmpty().ifBlank { "—" },
            kernelRelease = fullKernel,
            kernelShort = shortKernel,
            abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty().ifBlank { "—" },
            is64Bit = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty(),
            ramTotalBytes = memInfo.totalMem,
            ramAvailBytes = memInfo.availMem,
            storageTotalBytes = stTotal,
            storageUsedBytes = stUsed,
            fingerprint = Build.FINGERPRINT.orEmpty().ifBlank { "—" }
        )
    }
}

@Composable
fun DeviceTelemetryCard(
    enrollmentRecord: EnrollmentRecord?,
    isDeviceOwner: Boolean,
    hasPendingQr: Boolean,
    vpnActive: Boolean,
    modifier: Modifier = Modifier,
    defaultExpanded: Boolean = false
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var telemetry by remember { mutableStateOf<DeviceTelemetryInfo?>(null) }
    var knoxReport by remember { mutableStateOf<SecurityKnoxReport?>(null) }
    var scanningKnox by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var expanded by rememberSaveable(defaultExpanded) { mutableStateOf(defaultExpanded) }

    LaunchedEffect(Unit) {
        telemetry = withContext(Dispatchers.IO) { DeviceTelemetryCollector.collect(context) }
        scanningKnox = true
        knoxReport = SecurityKnoxScanner.scan(context)
        scanningKnox = false
    }

    val chevronAngle by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(240, easing = FastOutSlowInEasing),
        label = "telemetry_chevron"
    )

    val (dotLevel, dotText) = DeviceTelemetryCollector.resolveEnrollmentDot(
        isEnrolled = enrollmentRecord != null,
        isDeviceOwner = isDeviceOwner,
        hasPendingQr = hasPendingQr
    )
    val (dotColor, badgeBg, badgeFg) = when (dotLevel) {
        EnrollmentDotLevel.GREEN -> Triple(PgOk, PgOkSoft, PgOk)
        EnrollmentDotLevel.YELLOW -> Triple(PgWarn, PgWarnSoft, PgWarn)
        EnrollmentDotLevel.RED -> Triple(PgDanger, PgDangerSoft, PgDanger)
    }

    val t = telemetry
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = PgSurface),
        border = BorderStroke(1.dp, PgLine),
        modifier = modifier
            .fillMaxWidth()
            .testTag("device_telemetry_card")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Glanceable clickable header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(16.dp)
                    .testTag("device_telemetry_toggle"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = t?.displayName ?: "${Build.MANUFACTURER} ${Build.MODEL}",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = PgInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            val code = t?.deviceCode ?: Build.DEVICE.orEmpty()
                            if (code.isNotBlank() && code != "—") {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(PgKeyBg)
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = code,
                                        fontSize = 10.5.sp,
                                        fontFamily = JetBrainsMonoFamily,
                                        fontWeight = FontWeight.Medium,
                                        color = PgMuted,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        val osLine = listOfNotNull(
                            t?.socName?.takeIf { it.isNotBlank() && it != "Desconocido" },
                            "Android ${t?.androidVersion ?: Build.VERSION.RELEASE}",
                            "SDK ${t?.sdkInt ?: Build.VERSION.SDK_INT}"
                        ).joinToString(" · ")
                        Text(
                            text = osLine,
                            fontSize = 12.sp,
                            color = PgMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Enrollment status dot badge (Green / Yellow / Red)
                    Surface(
                        color = badgeBg,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, dotColor.copy(alpha = 0.35f)),
                        modifier = Modifier.testTag("enrollment_status_dot_badge")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                            Text(
                                text = dotText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = badgeFg,
                                maxLines = 1
                            )
                        }
                    }

                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Contraer" else "Expandir",
                        tint = PgMuted,
                        modifier = Modifier
                            .size(20.dp)
                            .graphicsLayer { rotationZ = chevronAngle }
                    )
                }

                // Scannable key specs chip matrix
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TelemetryChip(
                        label = "Parche",
                        value = t?.securityPatch ?: Build.VERSION.SECURITY_PATCH.ifBlank { "—" },
                        accentColor = PgAccentCyan,
                        containerColor = PgAccentSoft
                    )
                    TelemetryChip(
                        label = "Kernel",
                        value = t?.kernelShort ?: "—",
                        accentColor = PgInk,
                        containerColor = PgKeyBg
                    )
                    TelemetryChip(
                        label = "ABI",
                        value = t?.abi ?: Build.SUPPORTED_ABIS.firstOrNull().orEmpty().ifBlank { "—" },
                        accentColor = if (t?.is64Bit != false) PgInk else PgDanger,
                        containerColor = if (t?.is64Bit != false) PgKeyBg else PgDangerSoft
                    )
                    TelemetryChip(
                        label = "Owner",
                        value = if (isDeviceOwner) "Activo" else "No",
                        accentColor = if (isDeviceOwner) PgOk else PgWarn,
                        containerColor = if (isDeviceOwner) PgOkSoft else PgWarnSoft
                    )
                    TelemetryChip(
                        label = "VPN",
                        value = if (vpnActive) "Activa" else "Off",
                        accentColor = if (vpnActive) EuGradientTeal else PgMuted,
                        containerColor = if (vpnActive) PgAccentSoft else PgKeyBg
                    )
                    val kr = knoxReport
                    TelemetryChip(
                        label = "MDM",
                        value = kr?.mdmChipValue ?: if (scanningKnox) "…" else "—",
                        accentColor = when (kr?.mdmChipSeverity) {
                            ValueSeverity.OK -> PgOk
                            ValueSeverity.WARN -> PgWarn
                            ValueSeverity.ERROR -> PgDanger
                            else -> PgMuted
                        },
                        containerColor = when (kr?.mdmChipSeverity) {
                            ValueSeverity.OK -> PgOkSoft
                            ValueSeverity.WARN -> PgWarnSoft
                            ValueSeverity.ERROR -> PgDangerSoft
                            else -> PgKeyBg
                        }
                    )
                    kr?.verifiedBootChipValue?.let { vb ->
                        val vbOk = vb == "green"
                        val vbWarn = vb == "yellow" || vb == "orange"
                        TelemetryChip(
                            label = "VBoot",
                            value = vb,
                            accentColor = when {
                                vbOk -> PgOk
                                vbWarn -> PgWarn
                                else -> PgDanger
                            },
                            containerColor = when {
                                vbOk -> PgOkSoft
                                vbWarn -> PgWarnSoft
                                else -> PgDangerSoft
                            }
                        )
                    }
                    kr?.warrantyChipValue?.let { wVal ->
                        TelemetryChip(
                            label = "Knox",
                            value = wVal,
                            accentColor = when (kr.status) {
                                KnoxOverallStatus.INTACT -> PgOk
                                KnoxOverallStatus.TRIPPED -> PgDanger
                                else -> PgMuted
                            },
                            containerColor = when (kr.status) {
                                KnoxOverallStatus.INTACT -> PgOkSoft
                                KnoxOverallStatus.TRIPPED -> PgDangerSoft
                                else -> PgKeyBg
                            }
                        )
                    }
                    kr?.kgChipValue?.let { kgVal ->
                        TelemetryChip(
                            label = "KG",
                            value = kgVal,
                            accentColor = PgWarn,
                            containerColor = PgWarnSoft
                        )
                    }
                }
            }

            // Expandable diagnostic drawer
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(200)) + expandVertically(spring(dampingRatio = 0.88f, stiffness = 400f)),
                exit = fadeOut(tween(150)) + shrinkVertically(tween(200))
            ) {
                val info = t
                SelectionContainer {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        HorizontalDivider(thickness = 0.5.dp, color = PgLine)

                        TelemetryEyebrow("Sistema y Seguridad")
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            TelemetryInfoRow(
                                label = "Android / SDK",
                                value = "Android ${info?.androidVersion ?: Build.VERSION.RELEASE} (SDK ${info?.sdkInt ?: Build.VERSION.SDK_INT})",
                                modifier = Modifier.weight(1f)
                            )
                            TelemetryInfoRow(
                                label = "Parche de seguridad",
                                value = info?.securityPatch ?: Build.VERSION.SECURITY_PATCH.ifBlank { "—" },
                                monospace = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            TelemetryInfoRow(
                                label = "Modelo / Marca",
                                value = "${info?.manufacturer ?: Build.MANUFACTURER} · ${info?.modelCode ?: Build.MODEL}",
                                modifier = Modifier.weight(1f)
                            )
                            TelemetryInfoRow(
                                label = "Enrollment",
                                value = if (enrollmentRecord != null) {
                                    "$dotText (${enrollmentRecord.deviceId})"
                                } else {
                                    dotText
                                },
                                valueColor = dotColor,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        TelemetryInfoRow(
                            label = "Kernel",
                            value = info?.kernelRelease ?: "—",
                            monospace = true
                        )

                        HorizontalDivider(thickness = 0.5.dp, color = PgLine)

                        TelemetryEyebrow("Hardware y Memoria")
                        if (info != null && info.ramTotalBytes > 0L) {
                            TelemetryCapacityBar(
                                label = "Memoria (RAM)",
                                detail = "${DeviceTelemetryInfo.formatGb(info.ramAvailBytes)} libre / ${DeviceTelemetryInfo.formatGb(info.ramTotalBytes)}",
                                fraction = (info.ramUsedBytes.toFloat() / info.ramTotalBytes.toFloat()).coerceIn(0f, 1f),
                                barColor = PgAccent
                            )
                        }
                        if (info != null && info.storageTotalBytes > 0L) {
                            TelemetryCapacityBar(
                                label = "Almacenamiento interno",
                                detail = "${DeviceTelemetryInfo.formatGb(info.storageUsedBytes)} / ${DeviceTelemetryInfo.formatGb(info.storageTotalBytes)}",
                                fraction = (info.storageUsedBytes.toFloat() / info.storageTotalBytes.toFloat()).coerceIn(0f, 1f),
                                barColor = EuGradientTeal
                            )
                        }
                        if (enrollmentRecord != null && enrollmentRecord.lastSyncMs > 0L) {
                            val syncStr = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
                                .format(Date(enrollmentRecord.lastSyncMs))
                            TelemetryInfoRow(
                                label = "Última sincronización",
                                value = syncStr,
                                monospace = true
                            )
                        }
                        TelemetryInfoRow(
                            label = "Fingerprint",
                            value = info?.fingerprint ?: Build.FINGERPRINT,
                            monospace = true
                        )

                        HorizontalDivider(thickness = 0.5.dp, color = PgLine)

                        // Knox / KG & Security Scan Section
                        KnoxSecuritySection(
                            report = knoxReport,
                            scanning = scanningKnox
                        )

                        // Action Footer
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(PgKeyBg)
                                    .clickable {
                                        val snap = info ?: return@clickable
                                        val fullText = buildString {
                                            append(snap.toDiagnosticsText(dotText, enrollmentRecord?.deviceId, isDeviceOwner))
                                            knoxReport?.let {
                                                appendLine()
                                                appendLine()
                                                append(it.toReportText())
                                            }
                                        }
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("Diagnóstico del equipo", fullText))
                                        Toast.makeText(context, "Datos copiados", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .testTag("telemetry_copy_button"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = null,
                                    tint = PgInk,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Copiar datos",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = PgInk
                                )
                            }

                            val spinAngle = if (refreshing) {
                                val transition = rememberInfiniteTransition(label = "telemetry_spin")
                                val anim by transition.animateFloat(
                                    initialValue = 0f,
                                    targetValue = 360f,
                                    animationSpec = infiniteRepeatable(
                                        animation = tween(800, easing = LinearEasing),
                                        repeatMode = RepeatMode.Restart
                                    ),
                                    label = "telemetry_spin_deg"
                                )
                                anim
                            } else {
                                0f
                            }

                            Row(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(PgKeyBg)
                                    .clickable(enabled = !refreshing && !scanningKnox) {
                                        scope.launch {
                                            refreshing = true
                                            scanningKnox = true
                                            telemetry = withContext(Dispatchers.IO) {
                                                DeviceTelemetryCollector.collect(context)
                                            }
                                            knoxReport = SecurityKnoxScanner.scan(context)
                                            scanningKnox = false
                                            refreshing = false
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                                    .testTag("telemetry_refresh_button"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Actualizar",
                                    tint = PgInk,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .graphicsLayer { rotationZ = spinAngle }
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "Actualizar",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = PgInk
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryChip(
    label: String,
    value: String,
    accentColor: Color,
    containerColor: Color
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(9.dp),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.18f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                fontSize = 10.5.sp,
                color = PgMuted,
                maxLines = 1
            )
            Text(
                text = value,
                fontSize = 10.5.sp,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.SemiBold,
                color = accentColor,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun TelemetryEyebrow(text: String) {
    Text(
        text = text.uppercase(Locale.getDefault()),
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
        color = PgAccentCyan
    )
}

@Composable
private fun TelemetryInfoRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    monospace: Boolean = false,
    valueColor: Color = PgInk
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = PgMuted
        )
        Text(
            text = value,
            fontSize = 12.sp,
            fontFamily = if (monospace) JetBrainsMonoFamily else MaterialTheme.typography.bodySmall.fontFamily,
            fontWeight = FontWeight.Medium,
            color = valueColor
        )
    }
}

@Composable
private fun TelemetryCapacityBar(
    label: String,
    detail: String,
    fraction: Float,
    barColor: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = label, fontSize = 11.5.sp, color = PgMuted)
            Text(
                text = detail,
                fontSize = 11.sp,
                fontFamily = JetBrainsMonoFamily,
                color = PgInk
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(PgKeyBg)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .background(barColor)
            )
        }
    }
}

@Composable
private fun KnoxSecuritySection(
    report: SecurityKnoxReport?,
    scanning: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("knox_security_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        TelemetryEyebrow("MDM / IT Admin y Seguridad")

        if (scanning && report == null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = PgKeyBg,
                border = BorderStroke(0.5.dp, PgLine)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = PgMuted,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Escaneando MDM, IT Admin, bootloader y seguridad…",
                        fontSize = 12.sp,
                        color = PgMuted
                    )
                }
            }
            return@Column
        }

        if (report == null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = PgKeyBg,
                border = BorderStroke(0.5.dp, PgLine)
            ) {
                Text(
                    text = "Sin resultados de escaneo. Pulsa Actualizar para analizar el equipo.",
                    fontSize = 12.sp,
                    color = PgMuted,
                    modifier = Modifier.padding(12.dp)
                )
            }
            return@Column
        }

        val bannerAccent = when (report.bannerTone) {
            SecurityBannerTone.OK -> PgOk
            SecurityBannerTone.INFO -> PgAccentCyan
            SecurityBannerTone.WARN -> PgWarn
            SecurityBannerTone.ERROR -> PgDanger
        }
        val bannerBg = when (report.bannerTone) {
            SecurityBannerTone.OK -> PgOkSoft
            SecurityBannerTone.INFO -> PgAccentSoft
            SecurityBannerTone.WARN -> PgWarnSoft
            SecurityBannerTone.ERROR -> PgDangerSoft
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("knox_status_banner"),
            shape = RoundedCornerShape(12.dp),
            color = bannerBg,
            border = BorderStroke(0.75.dp, bannerAccent.copy(alpha = 0.45f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(bannerAccent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = bannerAccent,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = report.statusTitle,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = bannerAccent
                    )
                    Text(
                        text = report.statusSubtitle,
                        fontSize = 11.sp,
                        color = PgInk.copy(alpha = 0.85f)
                    )
                }
                if (scanning) {
                    Text(
                        text = "…",
                        fontSize = 12.sp,
                        fontFamily = JetBrainsMonoFamily,
                        color = PgMuted
                    )
                }
            }
        }

        if (report.mdmDetails.isNotEmpty()) {
            TelemetryEyebrow("MDM / IT Admin / Políticas")
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(PgKeyBg)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                report.mdmDetails.forEach { row ->
                    SecurityDetailLine(row)
                }
            }
        }

        if (report.integrityDetails.isNotEmpty()) {
            TelemetryEyebrow("Integridad, Bootloader y Hardware")
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(PgKeyBg)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                report.integrityDetails.forEach { row ->
                    SecurityDetailLine(row)
                }
            }
        }

        if (report.securityChecks.isNotEmpty()) {
            TelemetryEyebrow("Seguridad y Permisos")
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(PgKeyBg)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                report.securityChecks.forEach { row ->
                    SecurityDetailLine(row)
                }
            }
        }

        if (report.oemKnoxDetails.isNotEmpty()) {
            TelemetryEyebrow("Detalles OEM · Knox / KG")
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(PgKeyBg)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                report.oemKnoxDetails.forEach { row ->
                    SecurityDetailLine(row)
                }
            }
        }

        Text(
            text = "Escaneo universal sin root ni admin · ${report.timestamp} · BL ${report.bootloaderVersion}" +
                if (report.csc != "N/A") " · CSC ${report.csc}" else "",
            fontSize = 10.sp,
            fontFamily = JetBrainsMonoFamily,
            color = PgMuted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SecurityDetailLine(row: SecurityDetailRow) {
    val valueColor = when (row.severity) {
        ValueSeverity.OK -> PgOk
        ValueSeverity.WARN -> PgWarn
        ValueSeverity.ERROR -> PgDanger
        ValueSeverity.NORMAL -> PgInk
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = row.key,
            fontSize = 11.sp,
            color = PgMuted,
            modifier = Modifier.weight(0.42f)
        )
        Text(
            text = row.value,
            fontSize = 11.sp,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Medium,
            color = valueColor,
            modifier = Modifier.weight(0.58f)
        )
    }
}

