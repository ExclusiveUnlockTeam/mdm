package com.mdm.agent.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mdm.agent.ota.PayloadExtractResult
import com.mdm.agent.ota.RemoteInspectionResult
import com.mdm.agent.ota.RemotePayloadPartition
import com.mdm.agent.ota.RemoteZipEntry
import com.mdm.agent.ota.RemoteZipExtractor
import com.mdm.agent.ui.theme.JetBrainsMonoFamily
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgAccentSoft
import com.mdm.agent.ui.theme.PgBg
import com.mdm.agent.ui.theme.PgDanger
import com.mdm.agent.ui.theme.PgDangerSoft
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgOk
import com.mdm.agent.ui.theme.PgOkSoft
import com.mdm.agent.ui.theme.PgOnAccent
import com.mdm.agent.ui.theme.PgOnAccentMuted
import com.mdm.agent.ui.theme.PgSurface
import com.mdm.agent.ui.theme.PgWarn
import com.mdm.agent.ui.theme.PgWarnSoft
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

private sealed interface PendingExtractTarget {
    data class Partition(val partition: RemotePayloadPartition) : PendingExtractTarget
    data class ZipEntry(val entry: RemoteZipEntry) : PendingExtractTarget
}

private data class ExtractionBannerState(
    val title: String,
    val isRunning: Boolean,
    val progress: Float,
    val message: String? = null,
    val verified: Boolean? = null,
    val isError: Boolean = false
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemoteOtaTab(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val extractor = remember { RemoteZipExtractor() }

    var urlInput by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var isInspecting by remember { mutableStateOf(false) }
    var inspectError by remember { mutableStateOf<String?>(null) }
    var inspection by remember { mutableStateOf<RemoteInspectionResult?>(null) }
    var viewMode by remember { mutableIntStateOf(0) } // 0 = Partitions, 1 = ZIP entries

    var pendingTarget by remember { mutableStateOf<PendingExtractTarget?>(null) }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var banner by remember { mutableStateOf<ExtractionBannerState?>(null) }

    fun runInspection() {
        val trimmed = urlInput.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            inspectError = "Ingresa una URL válida que comience con http:// o https://"
            return
        }
        if (isInspecting) return
        inspectError = null
        isInspecting = true
        scope.launch {
            val result = extractor.inspectRemoteArchive(trimmed)
            isInspecting = false
            result.fold(
                onSuccess = { inspected ->
                    inspection = inspected
                    viewMode = if (inspected.partitions.isNotEmpty()) 0 else 1
                },
                onFailure = { error ->
                    inspectError = error.message ?: "No se pudo inspeccionar el archivo remoto."
                }
            )
        }
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val target = pendingTarget
        pendingTarget = null
        val currentInspection = inspection
        if (uri == null || target == null || currentInspection == null) return@rememberLauncherForActivityResult

        val targetTitle = when (target) {
            is PendingExtractTarget.Partition -> "${target.partition.partitionName}.img"
            is PendingExtractTarget.ZipEntry -> target.entry.fileName.substringAfterLast('/').ifBlank { "archivo.bin" }
        }

        activeJob?.cancel()
        banner = ExtractionBannerState(
            title = targetTitle,
            isRunning = true,
            progress = 0f,
            message = "Conectando vía HTTP Range…"
        )

        activeJob = scope.launch {
            try {
                val out = context.contentResolver.openOutputStream(uri)
                    ?: error("No se pudo abrir el archivo de destino.")
                out.use { stream ->
                    when (target) {
                        is PendingExtractTarget.Partition -> {
                            val res: Result<PayloadExtractResult> = extractor.extractPayloadPartitionToStream(
                                zipUrl = urlInput.trim(),
                                partition = target.partition,
                                archiveInfo = currentInspection.archiveInfo,
                                output = stream
                            ) { progress ->
                                banner = ExtractionBannerState(
                                    title = targetTitle,
                                    isRunning = true,
                                    progress = progress,
                                    message = "Extrayendo partición (${(progress * 100f).roundToInt()}%)"
                                )
                            }
                            res.fold(
                                onSuccess = { extract ->
                                    banner = ExtractionBannerState(
                                        title = targetTitle,
                                        isRunning = false,
                                        progress = 1f,
                                        message = "Escritos ${formatByteSize(extract.bytesWritten)} · SHA-256: ${extract.sha256Hex.take(16)}…",
                                        verified = extract.sha256Verified
                                    )
                                    Toast.makeText(
                                        context,
                                        if (extract.sha256Verified) "Partición extraída y verificada." else "Partición extraída.",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                onFailure = { err ->
                                    banner = ExtractionBannerState(
                                        title = targetTitle,
                                        isRunning = false,
                                        progress = 0f,
                                        message = err.message ?: "Error al extraer partición.",
                                        isError = true
                                    )
                                }
                            )
                        }
                        is PendingExtractTarget.ZipEntry -> {
                            val activeUrl = currentInspection.archiveInfo.resolvedUrl.ifBlank { urlInput.trim() }
                            val res = extractor.extractEntryToStream(
                                zipUrl = activeUrl,
                                entry = target.entry,
                                output = stream
                            ) { progress ->
                                banner = ExtractionBannerState(
                                    title = targetTitle,
                                    isRunning = true,
                                    progress = progress,
                                    message = "Descargando entrada ZIP (${(progress * 100f).roundToInt()}%)"
                                )
                            }
                            res.fold(
                                onSuccess = { totalBytes ->
                                    banner = ExtractionBannerState(
                                        title = targetTitle,
                                        isRunning = false,
                                        progress = 1f,
                                        message = "Guardado (${formatByteSize(totalBytes)})",
                                        verified = true
                                    )
                                    Toast.makeText(context, "Archivo extraído correctamente.", Toast.LENGTH_SHORT).show()
                                },
                                onFailure = { err ->
                                    banner = ExtractionBannerState(
                                        title = targetTitle,
                                        isRunning = false,
                                        progress = 0f,
                                        message = err.message ?: "Error al extraer archivo ZIP.",
                                        isError = true
                                    )
                                }
                            )
                        }
                    }
                }
            } catch (_: CancellationException) {
                banner = ExtractionBannerState(
                    title = targetTitle,
                    isRunning = false,
                    progress = 0f,
                    message = "Extracción cancelada.",
                    isError = false
                )
            } catch (err: Exception) {
                banner = ExtractionBannerState(
                    title = targetTitle,
                    isRunning = false,
                    progress = 0f,
                    message = err.message ?: "Fallo al escribir archivo de salida.",
                    isError = true
                )
            } finally {
                activeJob = null
            }
        }
    }

    val filteredPartitions = remember(inspection, searchQuery) {
        val list = inspection?.partitions.orEmpty()
        val q = searchQuery.trim()
        if (q.isEmpty()) list else list.filter { it.partitionName.contains(q, ignoreCase = true) }
    }

    val filteredEntries = remember(inspection, searchQuery) {
        val list = inspection?.entries.orEmpty()
        val q = searchQuery.trim()
        if (q.isEmpty()) list else list.filter { it.fileName.contains(q, ignoreCase = true) }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(PgBg),
        contentPadding = PaddingValues(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = PgAccent),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
            ) {
                Column(
                    modifier = Modifier
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF0A58CA), Color(0xFF063278))
                            )
                        )
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Inspector OTA / ZIP Remoto",
                                style = MaterialTheme.typography.titleLarge,
                                color = PgOnAccent
                            )
                            Text(
                                text = "Extrae particiones payload.bin (CrAU v2) o archivos de firmware ZIP32/ZIP64 vía HTTP Range sin descargar la ROM completa.",
                                style = MaterialTheme.typography.bodySmall,
                                color = PgOnAccentMuted
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            tint = PgOnAccent,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OtaHeaderChip("HTTP Range")
                        OtaHeaderChip("ZIP64 >4 GB")
                        OtaHeaderChip("ZSTD / XZ / BZIP2")
                        OtaHeaderChip("SHA-256")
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
                    Text(
                        text = "URL de Firmware o payload.bin",
                        style = MaterialTheme.typography.titleMedium
                    )
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = {
                            urlInput = it
                            inspectError = null
                        },
                        label = { Text("Enlace directo .zip o payload.bin") },
                        placeholder = { Text("https://servidor.ejemplo/ota_rom.zip") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Search
                        ),
                        keyboardActions = KeyboardActions(onSearch = { runInspection() }),
                        trailingIcon = {
                            if (urlInput.isNotEmpty()) {
                                IconButton(onClick = {
                                    urlInput = ""
                                    inspectError = null
                                }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Limpiar URL")
                                }
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ota_url_input")
                    )

                    if (inspectError != null) {
                        Surface(
                            color = PgDangerSoft,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, PgDanger.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = PgDanger,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = inspectError!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PgDanger
                                )
                            }
                        }
                    }

                    Button(
                        onClick = { runInspection() },
                        enabled = !isInspecting && urlInput.isNotBlank(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("ota_inspect_button")
                    ) {
                        if (isInspecting) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = PgOnAccent,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Inspeccionando cabeceras…")
                        } else {
                            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Inspeccionar archivo remoto")
                        }
                    }
                }
            }
        }

        banner?.let { activeBanner ->
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = when {
                            activeBanner.isError -> PgDangerSoft
                            activeBanner.verified == true -> PgOkSoft
                            else -> PgSurface
                        }
                    ),
                    border = BorderStroke(
                        1.dp,
                        when {
                            activeBanner.isError -> PgDanger.copy(alpha = 0.35f)
                            activeBanner.verified == true -> PgOk.copy(alpha = 0.35f)
                            else -> PgLine
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeBanner.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontFamily = JetBrainsMonoFamily
                                )
                                activeBanner.message?.let { msg ->
                                    Text(
                                        text = msg,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (activeBanner.isError) PgDanger else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (activeBanner.verified == true) {
                                Icon(
                                    imageVector = Icons.Rounded.VerifiedUser,
                                    contentDescription = "Verificado",
                                    tint = PgOk
                                )
                            } else if (!activeBanner.isRunning) {
                                IconButton(onClick = { banner = null }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Cerrar aviso")
                                }
                            }
                        }

                        if (activeBanner.isRunning) {
                            LinearProgressIndicator(
                                progress = { activeBanner.progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                            )
                            OutlinedButton(
                                onClick = { activeJob?.cancel() },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = PgDanger),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("ota_cancel_extract_button")
                            ) {
                                Text("Cancelar extracción")
                            }
                        }
                    }
                }
            }
        }

        val current = inspection
        if (current != null) {
            item {
                val info = current.archiveInfo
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
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Resumen del paquete", style = MaterialTheme.typography.titleMedium)
                            Surface(
                                color = if (info.hasPayloadBin) PgOkSoft else PgAccentSoft,
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    text = if (info.hasPayloadBin) "OTA payload.bin" else "Archivo ZIP",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (info.hasPayloadBin) PgOk else PgAccent,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Text(
                            text = info.resolvedUrl,
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MetaBadge("Tamaño: ${formatByteSize(info.archiveSizeBytes)}")
                            MetaBadge(if (info.isZip64) "Formato: ZIP64" else "Formato: ZIP32")
                            if (info.zipEntryCount > 0) MetaBadge("Entradas: ${info.zipEntryCount}")
                            if (info.partitionCount > 0) MetaBadge("Particiones: ${info.partitionCount}")
                            if (info.hasPayloadBin) MetaBadge("Bloque: ${info.payloadBlockSize} B")
                            if (info.securityPatchLevel.isNotBlank()) MetaBadge("Parche: ${info.securityPatchLevel}")
                        }

                        if (current.partitions.isNotEmpty() || current.entries.isNotEmpty()) {
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                SegmentedButton(
                                    selected = viewMode == 0,
                                    onClick = { viewMode = 0 },
                                    enabled = current.partitions.isNotEmpty(),
                                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                                    modifier = Modifier.testTag("ota_mode_partitions")
                                ) {
                                    Text("Particiones (${current.partitions.size})", maxLines = 1)
                                }
                                SegmentedButton(
                                    selected = viewMode == 1,
                                    onClick = { viewMode = 1 },
                                    enabled = current.entries.isNotEmpty(),
                                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                                    modifier = Modifier.testTag("ota_mode_entries")
                                ) {
                                    Text("Archivos ZIP (${current.entries.size})", maxLines = 1)
                                }
                            }

                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                label = { Text("Filtrar por nombre") },
                                placeholder = { Text("boot, init_boot, vbmeta…") },
                                singleLine = true,
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Limpiar filtro")
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ota_filter_input")
                            )
                        }
                    }
                }
            }

            if (viewMode == 0 && current.partitions.isNotEmpty()) {
                items(filteredPartitions, key = { it.partitionName }) { partition ->
                    PartitionItemCard(
                        partition = partition,
                        extractEnabled = !partition.isDeltaOnly && banner?.isRunning != true,
                        onExtract = {
                            pendingTarget = PendingExtractTarget.Partition(partition)
                            createDocumentLauncher.launch("${partition.partitionName}.img")
                        }
                    )
                }
            } else if (viewMode == 1 && current.entries.isNotEmpty()) {
                itemsIndexed(filteredEntries, key = { idx, item -> "${item.fileName}_$idx" }) { index, entry ->
                    ZipEntryItemCard(
                        index = index,
                        entry = entry,
                        extractEnabled = (entry.compressionMethod == 0 || entry.compressionMethod == 8) &&
                            banner?.isRunning != true,
                        onExtract = {
                            val suggested = entry.fileName.substringAfterLast('/').ifBlank { "entry.bin" }
                            pendingTarget = PendingExtractTarget.ZipEntry(entry)
                            createDocumentLauncher.launch(suggested)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun PartitionItemCard(
    partition: RemotePayloadPartition,
    extractEnabled: Boolean,
    onExtract: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PgSurface),
        border = BorderStroke(1.dp, PgLine),
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 640.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = if (partition.isDeltaOnly) PgWarnSoft else PgAccentSoft,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Memory,
                        contentDescription = null,
                        tint = if (partition.isDeltaOnly) PgWarn else PgAccent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "${partition.partitionName}.img",
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${formatByteSize(partition.sizeBytes)} · ${partition.operationSummary}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (partition.sha256Hex.isNotBlank()) {
                    Text(
                        text = "SHA256: ${partition.sha256Hex.take(16)}…",
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = onExtract,
                enabled = extractEnabled,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("ota_extract_partition_${partition.partitionName}")
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (partition.isDeltaOnly) "Delta" else "Extraer")
            }
        }
    }
}

@Composable
private fun ZipEntryItemCard(
    index: Int,
    entry: RemoteZipEntry,
    extractEnabled: Boolean,
    onExtract: () -> Unit
) {
    val methodLabel = when (entry.compressionMethod) {
        0 -> "STORED"
        8 -> "DEFLATED"
        else -> "MÉTODO ${entry.compressionMethod}"
    }
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PgSurface),
        border = BorderStroke(1.dp, PgLine),
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 640.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = PgAccentSoft,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.FolderZip,
                        contentDescription = null,
                        tint = PgAccent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = entry.fileName,
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$methodLabel · ${formatByteSize(entry.uncompressedSize)} (comp: ${formatByteSize(entry.compressedSize)})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = onExtract,
                enabled = extractEnabled,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("ota_extract_entry_$index")
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Extraer")
            }
        }
    }
}

@Composable
private fun OtaHeaderChip(text: String) {
    Surface(
        color = Color.White.copy(alpha = 0.16f),
        shape = RoundedCornerShape(999.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = PgOnAccent,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun MetaBadge(text: String) {
    Surface(
        color = PgBg,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, PgLine)
    ) {
        Text(
            text = text,
            fontFamily = JetBrainsMonoFamily,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

private fun formatByteSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}
