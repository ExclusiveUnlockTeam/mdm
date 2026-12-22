package com.mdm.agent.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mdm.agent.ui.theme.JetBrainsMonoFamily
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgAccentCyan
import com.mdm.agent.ui.theme.PgAccentSoft
import com.mdm.agent.ui.theme.PgDanger
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgMuted
import com.mdm.agent.ui.theme.PgOk
import com.mdm.agent.ui.theme.PgOnAccent
import com.mdm.agent.ui.theme.PgSurface
import com.mdm.agent.vpn.DnsListSpec
import com.mdm.agent.vpn.DnsTransportMode
import com.mdm.agent.vpn.DnsUpstreamProvider

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DnsTransportAndProviderSection(
    selectedTransport: DnsTransportMode,
    selectedProvider: DnsUpstreamProvider,
    onTransportChange: (DnsTransportMode) -> Unit,
    onProviderChange: (DnsUpstreamProvider) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Transporte cifrado",
            style = MaterialTheme.typography.labelMedium,
            color = PgMuted
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            DnsTransportMode.entries.forEachIndexed { index, mode ->
                SegmentedButton(
                    selected = selectedTransport == mode,
                    onClick = { onTransportChange(mode) },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = DnsTransportMode.entries.size
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("dns_transport_${mode.key}")
                ) {
                    Text(
                        text = mode.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Text(
            text = when (selectedTransport) {
                DnsTransportMode.DOH -> "HTTPS cifrado (RFC 8484) con respaldo UDP."
                DnsTransportMode.DOT -> "TLS puerto 853 (RFC 7858) con respaldo UDP."
                DnsTransportMode.UDP -> "Consultas UDP protegidas con bloqueo MDM y caché TTL."
            },
            style = MaterialTheme.typography.bodySmall,
            color = PgMuted
        )

        Text(
            text = "Proveedor DNS",
            style = MaterialTheme.typography.labelMedium,
            color = PgMuted
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            DnsUpstreamProvider.entries.forEach { provider ->
                FilterChip(
                    selected = selectedProvider == provider,
                    onClick = { onProviderChange(provider) },
                    label = { Text(provider.label, maxLines = 1) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("dns_provider_${provider.key}")
                )
            }
        }
    }
}

@Composable
fun DnsCustomRulesSection(
    rulesText: String,
    activeRuleCount: Int,
    onRulesTextChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        HorizontalDivider(thickness = 1.dp, color = PgLine)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = "Reglas personalizadas",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = PgAccentSoft
                ) {
                    Text(
                        text = "Predeterminada",
                        style = MaterialTheme.typography.labelSmall,
                        color = PgAccentCyan,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Text(
                text = "$activeRuleCount regla(s)",
                style = MaterialTheme.typography.labelSmall,
                color = PgMuted,
                maxLines = 1
            )
        }
        OutlinedTextField(
            value = rulesText,
            onValueChange = onRulesTextChange,
            placeholder = {
                Text(
                    text = "ads.ejemplo.com\n*.tracker.net\n!permitido.com",
                    fontFamily = JetBrainsMonoFamily
                )
            },
            minLines = 3,
            maxLines = 6,
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("dns_custom_rules_input")
        )
        Text(
            text = "!dominio permite · *.dominio comodín · # comentario",
            style = MaterialTheme.typography.labelSmall,
            color = PgMuted
        )
    }
}

@Composable
fun DnsBlocklistsSection(
    catalog: List<DnsListSpec>,
    enabledMap: Map<String, Boolean>,
    sizeKbMap: Map<String, Long>,
    loadedCountsMap: Map<String, Int>,
    deviceBlockedDomainsCount: Int,
    downloadingKey: String?,
    statusMessage: String?,
    statusIsError: Boolean,
    onToggleList: (String, Boolean) -> Unit,
    onDownloadList: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        HorizontalDivider(thickness = 1.dp, color = PgLine)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Listas por hash (FNV-1a)",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "$deviceBlockedDomainsCount en equipo",
                style = MaterialTheme.typography.labelSmall,
                color = if (deviceBlockedDomainsCount > 0) PgOk else PgMuted,
                maxLines = 1
            )
        }

        catalog.forEach { spec ->
            val enabled = enabledMap[spec.key] ?: spec.defaultEnabled
            val sizeKb = sizeKbMap[spec.key] ?: 0L
            val count = loadedCountsMap[spec.key] ?: 0
            val isDownloading = downloadingKey == spec.key
            val subtitle = when {
                isDownloading -> "Descargando y verificando SHA-256…"
                sizeKb > 0L && count > 0 -> "$sizeKb KB · $count dom. activos"
                sizeKb > 0L -> "$sizeKb KB · descargada"
                else -> "Sin descargar"
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = PgSurface,
                border = BorderStroke(1.dp, PgLine),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = spec.label,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (sizeKb > 0L && enabled) PgOk else PgMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(
                        enabled = downloadingKey == null,
                        onClick = { onDownloadList(spec.key) },
                        modifier = Modifier.testTag("dns_list_download_${spec.key}")
                    ) {
                        if (isDownloading) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = PgAccent,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Icon(
                                imageVector = if (sizeKb > 0L) Icons.Rounded.Refresh else Icons.Rounded.Download,
                                contentDescription = if (sizeKb > 0L) "Actualizar ${spec.label}" else "Descargar ${spec.label}",
                                tint = PgAccent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Switch(
                        checked = enabled,
                        onCheckedChange = { onToggleList(spec.key, it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = PgOnAccent,
                            checkedTrackColor = PgOk
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("dns_list_toggle_${spec.key}")
                    )
                }
            }
        }

        if (!statusMessage.isNullOrBlank()) {
            Text(
                text = statusMessage,
                style = MaterialTheme.typography.labelSmall,
                color = if (statusIsError) PgDanger else PgOk
            )
        }
    }
}
