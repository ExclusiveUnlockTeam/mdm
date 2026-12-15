package com.mdm.agent.ui.screens

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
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
import com.mdm.agent.ui.theme.PgDanger
import com.mdm.agent.ui.theme.PgInk
import com.mdm.agent.ui.theme.PgLine
import com.mdm.agent.ui.theme.PgMuted
import com.mdm.agent.ui.theme.PgOk
import com.mdm.agent.ui.theme.PgOkSoft
import com.mdm.agent.ui.theme.PgOnAccent
import com.mdm.agent.ui.theme.PgOnAccentMuted
import com.mdm.agent.ui.theme.PgSurface
import com.mdm.agent.ui.theme.PgWarnSoft
import com.mdm.agent.ui.theme.PgWarn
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

    LaunchedEffect(history.size) {
        if (history.isNotEmpty()) {
            terminalScrollState.animateScrollTo(terminalScrollState.maxValue)
        }
    }

    val quickCommands = remember {
        listOf(
            "getprop ro.product.model",
            "getprop ro.build.version.release",
            "id",
            "uname -a",
            "dumpsys battery",
            "pm list packages -3",
            "ip addr show",
            "help",
        )
    }
    val adbPresets = remember(context.packageName) {
        AdbConsoleRunner.buildAdbPresets(context.packageName)
    }

    fun runCommand(raw: String) {
        val clean = raw.trim()
        if (clean.isEmpty() || isRunning) return
        if (clean.equals("clear", ignoreCase = true) || clean.equals("cls", ignoreCase = true)) {
            history.clear()
            commandInput = ""
            return
        }
        commandInput = ""
        isRunning = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                AdbConsoleRunner.execute(clean, context.packageName)
            }
            history.add(result)
            if (history.size > 40) {
                history.removeAt(0)
            }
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
                    .widthIn(max = 680.dp)
            ) {
                Column(
                    modifier = Modifier
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF0E1620), Color(0xFF153459))
                            )
                        )
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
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
                                    text = "Android ${Build.VERSION.RELEASE} · ${if (isDeviceOwner) "Device Owner activo" else "Shell local sin root"}",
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
                                        text = if (adbStatus.adbEnabled) "adb_enabled = 1 (Activo)" else "adb_enabled = 0 (Inactivo)",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (adbStatus.adbEnabled) PgOk else PgWarn,
                                    )
                                    Text(
                                        text = if (adbStatus.debuggingRestrictedByPolicy) {
                                            "Bloqueado por DISALLOW_DEBUGGING_FEATURES"
                                        } else {
                                            "Opciones desarrollador: ${if (adbStatus.developerOptionsEnabled) "ON" else "OFF"} · Política libre"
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

                    if (isDeviceOwner) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = {
                                    val res = AdbConsoleRunner.enableAdbViaDeviceOwner(context)
                                    adbFeedback = res
                                    statusTick++
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("console_enable_adb_button"),
                            ) {
                                Text("Activar y verificar ADB")
                            }
                            if (adbStatus.adbEnabled) {
                                OutlinedButton(
                                    onClick = {
                                        val res = AdbConsoleRunner.disableAdbViaDeviceOwner(context)
                                        adbFeedback = res
                                        statusTick++
                                    },
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("console_disable_adb_button"),
                                ) {
                                    Text("Desactivar", color = PgOnAccent)
                                }
                            }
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
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("open_developer_settings_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeveloperMode,
                                contentDescription = null,
                                tint = PgOnAccent,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Opciones de desarrollador / Depuración inalámbrica",
                                color = PgOnAccent,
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
                        Text(
                            text = "Terminal de comandos",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(
                                onClick = {
                                    val fullText = history.joinToString("\n\n") { entry ->
                                        "$ ${entry.executedCommand}\n${entry.output}"
                                    }
                                    if (fullText.isNotEmpty()) {
                                        clipboard.setText(AnnotatedString(fullText))
                                        Toast.makeText(context, "Salida copiada.", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                enabled = history.isNotEmpty(),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("adb_console_copy_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "Copiar salida",
                                )
                            }
                            IconButton(
                                onClick = { history.clear() },
                                enabled = history.isNotEmpty(),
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
                            .heightIn(min = 210.dp, max = 360.dp),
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
                                        text = "Escribe un comando de shell o pega «adb shell ...» para inspeccionar el dispositivo en tiempo real.",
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
                                history.forEach { entry ->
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
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = "$ ${entry.executedCommand}",
                                                    fontFamily = JetBrainsMonoFamily,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = ConsolePromptColor,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                                Text(
                                                    text = "[exit ${entry.exitCode} · ${entry.durationMs}ms]",
                                                    fontFamily = JetBrainsMonoFamily,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (entry.exitCode == 0) ConsoleOkColor else ConsoleErrorColor,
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
                            placeholder = { Text("getprop, dumpsys battery, pm list...") },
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
                            if (isRunning) {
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

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(quickCommands) { cmd ->
                            AssistChip(
                                onClick = { runCommand(cmd) },
                                label = {
                                    Text(
                                        text = cmd,
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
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
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Comandos ADB rápidos (PC / USB)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Toca copiar para pegar en tu PC o ejecuta directamente los comandos shell compatibles en el dispositivo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = PgMuted,
                    )
                    adbPresets.forEach { (title, cmd) ->
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = PgInk,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = cmd,
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = PgAccent,
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(cmd))
                                        Toast.makeText(context, "Comando copiado.", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.minimumInteractiveComponentSize(),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = "Copiar $title",
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
