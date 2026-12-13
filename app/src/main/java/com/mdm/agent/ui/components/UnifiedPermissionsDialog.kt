package com.mdm.agent.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mdm.agent.admin.PermissionItemStatus
import com.mdm.agent.admin.PermissionStep
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgAccentSoft
import com.mdm.agent.ui.theme.PgInk
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgMuted
import com.mdm.agent.ui.theme.PgOk
import com.mdm.agent.ui.theme.PgOkSoft
import com.mdm.agent.ui.theme.PgOnAccent
import com.mdm.agent.ui.theme.PgOnAccentMuted
import com.mdm.agent.ui.theme.PgSurface
import com.mdm.agent.ui.theme.PgWarn
import com.mdm.agent.ui.theme.PgWarnSoft

@Composable
fun UnifiedPermissionsDialog(
    items: List<PermissionItemStatus>,
    isDeviceOwner: Boolean,
    onAuthorizeAll: () -> Unit,
    onAuthorizeSingle: (PermissionStep) -> Unit,
    onOpenRestrictedSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val grantedCount = items.count { it.granted }
    val allGranted = grantedCount == items.size

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = PgSurface,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, PgLine),
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .fillMaxWidth()
                .widthIn(max = 520.dp)
        ) {
            Column {
                // Hero header
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF0E1620), Color(0xFF0A49A8))
                            )
                        )
                        .padding(20.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (allGranted) Icons.Rounded.VerifiedUser else Icons.Rounded.Security,
                                contentDescription = null,
                                tint = PgOnAccent,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Permisos de MDM-EU",
                                style = MaterialTheme.typography.titleLarge,
                                color = PgOnAccent
                            )
                            Text(
                                text = "$grantedCount de ${items.size} autorizados",
                                style = MaterialTheme.typography.labelMedium,
                                color = PgOnAccentMuted
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = PgAccentSoft,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (isDeviceOwner) {
                                "Device Owner activo: los permisos de la app ya están concedidos. Pulsa «Autorizar todo» para completar los ajustes pendientes en secuencia."
                            } else {
                                "Pulsa «Autorizar todo» para aceptar todos los permisos en un solo recorrido guiado. Android mostrará sus avisos de seguridad por cada permiso."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = PgInk,
                            modifier = Modifier.padding(12.dp)
                        )
                    }

                    items.forEach { item ->
                        PermissionChecklistRow(
                            item = item,
                            onClick = { onAuthorizeSingle(item.step) },
                            onOpenRestrictedSettings = if (item.step == PermissionStep.ACCESSIBILITY && !item.granted) {
                                onOpenRestrictedSettings
                            } else {
                                null
                            }
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 18.dp, bottom = 16.dp, top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("dismiss_permissions_button")
                    ) {
                        Text(if (allGranted) "Cerrar" else "Más tarde")
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Button(
                        onClick = if (allGranted) onDismiss else onAuthorizeAll,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("authorize_all_permissions_button")
                    ) {
                        Text(if (allGranted) "Listo" else "Autorizar todo")
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionChecklistRow(
    item: PermissionItemStatus,
    onClick: () -> Unit,
    onOpenRestrictedSettings: (() -> Unit)?
) {
    val pillBg by animateColorAsState(
        targetValue = if (item.granted) PgOkSoft else PgWarnSoft,
        label = "perm_pill_bg"
    )
    val pillText = if (item.granted) PgOk else PgWarn
    val icon: ImageVector = when (item.step) {
        PermissionStep.FOREGROUND_RUNTIME -> Icons.Rounded.Security
        PermissionStep.BACKGROUND_LOCATION -> Icons.Rounded.LocationOn
        PermissionStep.BATTERY_UNRESTRICTED -> Icons.Rounded.BatteryChargingFull
        PermissionStep.VPN -> Icons.Rounded.VpnLock
        PermissionStep.INSTALL_PACKAGES -> Icons.Rounded.InstallMobile
        PermissionStep.ACCESSIBILITY -> Icons.Rounded.AccessibilityNew
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PgSurface),
        border = BorderStroke(1.dp, if (item.granted) PgOk.copy(alpha = 0.35f) else PgLine),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = !item.granted, onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (item.granted) PgOkSoft else PgAccentSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (item.granted) Icons.Rounded.CheckCircle else icon,
                        contentDescription = null,
                        tint = if (item.granted) PgOk else PgAccent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = PgInk
                    )
                    Text(
                        text = item.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = PgMuted
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = pillBg
                ) {
                    Text(
                        text = if (item.granted) "Listo" else "Activar",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = pillText,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            if (onOpenRestrictedSettings != null) {
                OutlinedButton(
                    onClick = onOpenRestrictedSettings,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                ) {
                    Text(
                        text = "Permitir ajustes restringidos (Android 13+)",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}
