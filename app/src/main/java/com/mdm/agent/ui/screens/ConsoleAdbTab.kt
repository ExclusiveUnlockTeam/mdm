package com.mdm.agent.ui.screens

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mdm.agent.console.AdbConsoleRunner
import com.mdm.agent.console.ConsoleExecutionResult
import com.mdm.agent.ui.theme.JetBrainsMonoFamily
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val ConsoleDarkBg = Color(0xFF0D141D)
private val ConsoleDarkCard = Color(0xFF131D2B)
private val ConsolePromptColor = Color(0xFF5CE1E6)
private val ConsoleTextColor = Color(0xFFE6EDF3)
private val ConsoleMutedText = Color(0xFF8B99AB)
private val ConsoleOkColor = Color(0xFF34D399)
private val ConsoleErrorColor = Color(0xFFF87171)

@Composable
fun ConsoleAdbTab(
    isDeviceOwner: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var commandInput by remember { mutableStateOf("") }
    var isRunning by remember { mutableStateOf(false) }
    var isRunningDebloat by remember { mutableStateOf(false) }
    val history = remember { mutableStateListOf<ConsoleExecutionResult>() }
    val terminalScrollState = rememberScrollState()
    var statusTick by remember { mutableIntStateOf(0) }
    var adbFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                statusTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val adbStatus = remember(statusTick) { AdbConsoleRunner.verifyAdbStatus(context) }
    val adbEnabled = adbStatus.adbEnabled
    val devSettingsIntent = remember { AdbConsoleRunner.developerSettingsIntent(context) }
    val liveLogSnapshot = history.lastOrNull()?.output.orEmpty()

    LaunchedEffect(history.size, liveLogSnapshot) {
        if (history.isNotEmpty()) {
            terminalScrollState.animateScrollTo(terminalScrollState.maxValue)
        }
    }

    fun appendOrReplaceHistory(entry: ConsoleExecutionResult, replaceLast: Boolean) {
        if (replaceLast && history.isNotEmpty()) {
            history[history.lastIndex] = entry
        } else {
            history.add(entry)
            if (history.size > 40) {
                history.removeAt(0)
            }
        }
    }

    fun runDebloatScript() {
        if (isRunning) return
        isRunning = true
        isRunningDebloat = true
        val liveLock = Any()
        val liveLines = mutableListOf("Iniciando debloatads.sh...")
        appendOrReplaceHistory(
            ConsoleExecutionResult(
                rawCommand = "sh debloatads.sh",
                executedCommand = "sh debloatads.sh",
                output = liveLines.joinToString("\n"),
                exitCode = 0,
                durationMs = 0L,
            ),
            replaceLast = false,
        )
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                synchronized(liveLock) { liveLines.clear() }
                AdbConsoleRunner.executeDebloatAds(context) { line ->
                    val snapshotText = synchronized(liveLock) {
                        liveLines.add(line)
                        liveLines.joinToString("\n")
                    }
                    scope.launch(Dispatchers.Main) {
                        appendOrReplaceHistory(
                            ConsoleExecutionResult(
                                rawCommand = "sh debloatads.sh",
                                executedCommand = "sh debloatads.sh",
                                output = snapshotText,
                                exitCode = 0,
                                durationMs = 0L,
                            ),
                            replaceLast = true,
                        )
                    }
                }
            }
            appendOrReplaceHistory(result, replaceLast = true)
            isRunning = false
            isRunningDebloat = false
        }
    }

    fun runCommand(raw: String) {
        val clean = raw.trim()
        if (clean.isEmpty() || isRunning) return
        if (clean.equals("clear", ignoreCase = true) || clean.equals("cls", ignoreCase = true)) {
            history.clear()
            commandInput = ""
            return
        }
        val normalized = AdbConsoleRunner.normalizeShellCommand(clean)
        if (normalized.equals("debloatads.sh", ignoreCase = true) ||
            normalized.equals("sh debloatads.sh", ignoreCase = true) ||
            normalized.equals("./debloatads.sh", ignoreCase = true)
        ) {
            commandInput = ""
            runDebloatScript()
            return
        }
        commandInput = ""
        isRunning = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                AdbConsoleRunner.execute(clean, context.packageName)
            }
            appendOrReplaceHistory(result, replaceLast = false)
            isRunning = false
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
            ) {
                Column(
                    modifier = Modifier
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF0E1620), Color(0xFF153459))
                            )
                        )
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Terminal,
                                contentDescription = "Console ADB",
                                tint = ConsolePromptColor,
                                modifier = Modifier.size(28.dp),
                            )
                            Column {
                                Text(
                                    text = "Console ADB",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = PgOnAccent,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Android ${Build.VERSION.RELEASE} · ${if (isDeviceOwner) "Device Owner activo" else "Shell local"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PgOnAccentMuted,
                                )
                            }
                        }

                        Surface(
                            color = if (adbEnabled) PgOkSoft else PgWarnSoft,
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = if (adbEnabled) "ADB activo" else "ADB off",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (adbEnabled) PgOk else PgWarn,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            color = if (adbStatus.isReadyForAdb) PgOkSoft else PgWarnSoft,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = if (adbStatus.isReadyForAdb) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = if (adbStatus.isReadyForAdb) PgOk else PgWarn,
                                    modifier = Modifier.size(18.dp),
                                )
                                Column {
                                    Text(
                                        text = if (adbStatus.adbEnabled) "adb_enabled = 1 (Listo)" else "adb_enabled = 0 (Inactivo)",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (adbStatus.adbEnabled) PgOk else PgWarn,
                                    )
                                    Text(
                                        text = if (adbStatus.debuggingRestrictedByPolicy) {
                                            "Bloqueado por DISALLOW_DEBUGGING_FEATURES"
                                        } else {
                                            "Opciones dev: ${if (adbStatus.developerOptionsEnabled) "ON" else "OFF"} · Sin restricción"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = PgInk,
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = {
                                statusTick++
                                val fresh = AdbConsoleRunner.verifyAdbStatus(context)
                                adbFeedback = fresh.isReadyForAdb to if (fresh.isReadyForAdb) {
                                    "Verificado: ADB activo y sin restricciones."
                                } else if (fresh.debuggingRestrictedByPolicy) {
                                    "Bloqueado por DISALLOW_DEBUGGING_FEATURES."
                                } else {
                                    "ADB desactivado (adb_enabled = 0)."
                                }
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("verify_adb_status_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Verificar estado ADB",
                                tint = PgOnAccent,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (isDeviceOwner) {
                            Button(
                                onClick = {
                                    val res = if (adbStatus.adbEnabled) {
                                        AdbConsoleRunner.disableAdbViaDeviceOwner(context)
                                    } else {
                                        AdbConsoleRunner.enableAdbViaDeviceOwner(context)
                                    }
                                    adbFeedback = res
                                    statusTick++
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (adbStatus.adbEnabled) PgSurface.copy(alpha = 0.16f) else PgAccent,
                                    contentColor = PgOnAccent,
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag(if (adbStatus.adbEnabled) "console_disable_adb_button" else "console_enable_adb_button"),
                            ) {
                                Text(if (adbStatus.adbEnabled) "Desactivar ADB" else "Activar ADB")
                            }
                        }

                        if (devSettingsIntent != null) {
                            OutlinedButton(
                                onClick = {
                                    runCatching { context.startActivity(devSettingsIntent) }
                                        .onFailure {
                                            Toast.makeText(
                                                context,
                                                "No se pudieron abrir las opciones de desarrollador.",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                },
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("open_developer_settings_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeveloperMode,
                                    contentDescription = null,
                                    tint = PgOnAccent,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Ajustes Dev", color = PgOnAccent)
                            }
                        }
                    }

                    Button(
                        enabled = !isRunning,
                        onClick = { runDebloatScript() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ConsolePromptColor,
                            contentColor = ConsoleDarkBg,
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("run_debloatads_button"),
                    ) {
                        if (isRunningDebloat) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = ConsoleDarkBg,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Ejecutando debloatads.sh…",
                                fontWeight = FontWeight.Bold,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.CleaningServices,
                                contentDescription = "Ejecutar debloatads.sh",
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Ejecutar debloatads.sh",
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    if (adbFeedback != null) {
                        val (ok, msg) = adbFeedback!!
                        Surface(
                            color = if (ok) PgOkSoft else PgWarnSoft,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (ok) PgOk else PgWarn,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = PgSurface),
                border = BorderStroke(1.dp, PgLine),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Log Terminal",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (isRunning) {
                                Surface(color = PgAccentSoft, shape = RoundedCornerShape(999.dp)) {
                                    Text(
                                        text = "En curso",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = PgAccent,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(
                                onClick = {
                                    val fullText = history.joinToString("\n\n") { entry ->
                                        "$ ${entry.executedCommand}\n${entry.output}"
                                    }
                                    if (fullText.isNotEmpty()) {
                                        clipboard.setText(AnnotatedString(fullText))
                                        Toast.makeText(context, "Log copiado.", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                enabled = history.isNotEmpty(),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("adb_console_copy_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "Copiar log",
                                )
                            }
                            IconButton(
                                onClick = { history.clear() },
                                enabled = history.isNotEmpty() && !isRunning,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("adb_console_clear_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteSweep,
                                    contentDescription = "Limpiar consola",
                                )
                            }
                        }
                    }

                    Surface(
                        color = ConsoleDarkBg,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, Color(0xFF223042)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 260.dp, max = 430.dp),
                    ) {
                        if (history.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "$ console-adb --ready",
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ConsolePromptColor,
                                    )
                                    Text(
                                        text = "Pulsa «Ejecutar debloatads.sh» o escribe un comando de shell para ver la salida en vivo.",
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ConsoleMutedText,
                                    )
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(terminalScrollState)
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                history.forEachIndexed { idx, entry ->
                                    val stillRunningThis = isRunning && idx == history.lastIndex
                                    Surface(
                                        color = ConsoleDarkCard,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = "$ ${entry.executedCommand}",
                                                    fontFamily = JetBrainsMonoFamily,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = ConsolePromptColor,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                Text(
                                                    text = if (stillRunningThis) {
                                                        "[running…]"
                                                    } else {
                                                        "[exit ${entry.exitCode} · ${entry.durationMs}ms]"
                                                    },
                                                    fontFamily = JetBrainsMonoFamily,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = when {
                                                        stillRunningThis -> ConsolePromptColor
                                                        entry.exitCode == 0 -> ConsoleOkColor
                                                        else -> ConsoleErrorColor
                                                    },
                                                )
                                            }
                                            Text(
                                                text = entry.output,
                                                fontFamily = JetBrainsMonoFamily,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = ConsoleTextColor,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = commandInput,
                            onValueChange = { commandInput = it },
                            placeholder = { Text("Comando shell o sh debloatads.sh") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { runCommand(commandInput) }),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("adb_console_input"),
                        )
                        Button(
                            onClick = { runCommand(commandInput) },
                            enabled = !isRunning && commandInput.isNotBlank(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .height(54.dp)
                                .testTag("adb_console_run_button"),
                        ) {
                            if (isRunning && !isRunningDebloat) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = PgOnAccent,
                                    modifier = Modifier.size(18.dp),
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = "Ejecutar comando",
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
