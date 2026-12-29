package com.mdm.agent.ui.components

import android.os.SystemClock
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.mdm.agent.maintenance.PinAttemptPolicy
import com.mdm.agent.maintenance.PinAttemptStore
import com.mdm.agent.maintenance.PinVerifier
import com.mdm.agent.storage.SecureStorage
import com.mdm.agent.ui.theme.PgAccent
import com.mdm.agent.ui.theme.PgAccentSoft
import com.mdm.agent.ui.theme.PgDanger
import com.mdm.agent.ui.theme.PgDangerSoft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun UnenrollPinDialog(
    isDeviceOwner: Boolean,
    onDismiss: () -> Unit,
    onAuthorized: (clearDeviceOwner: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val storage = remember(context) { SecureStorage(context) }
    val attemptStore = remember(context) { PinAttemptStore(context, "unenroll_pin") }
    val scope = rememberCoroutineScope()

    var pinInput by remember { mutableStateOf("") }
    var showPin by remember { mutableStateOf(false) }
    var clearDeviceOwner by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var errorText by remember {
        val now = SystemClock.elapsedRealtime()
        val state = attemptStore.currentState(now)
        mutableStateOf(
            if (state.isLocked(now)) {
                val wait = PinAttemptPolicy.formatRemainingTime(state.remainingLockMs(now))
                "Demasiados intentos incorrectos. Intenta de nuevo en $wait."
            } else {
                null
            }
        )
    }

    AlertDialog(
        onDismissRequest = { if (!verifying) onDismiss() },
        icon = {
            Surface(
                color = PgDangerSoft,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.LockOpen,
                        contentDescription = null,
                        tint = PgDanger,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        },
        title = {
            Text("Desenrolar dispositivo")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Ingresa el PIN de desenrolamiento para eliminar la vinculación, desactivar el modo kiosco y el launcher independiente y levantar las restricciones activas.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { next ->
                        pinInput = next.filter { it.isDigit() }.take(12)
                        errorText = null
                    },
                    label = { Text("PIN de desenrolamiento") },
                    singleLine = true,
                    enabled = !verifying,
                    isError = errorText != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = if (showPin) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(
                            onClick = { showPin = !showPin },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = if (showPin) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (showPin) "Ocultar PIN" else "Mostrar PIN"
                            )
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("unenroll_pin_input")
                )
                if (isDeviceOwner) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !verifying) { clearDeviceOwner = !clearDeviceOwner }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = clearDeviceOwner,
                            onCheckedChange = { if (!verifying) clearDeviceOwner = it },
                            modifier = Modifier.testTag("unenroll_clear_do_checkbox")
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Quitar también Device Owner",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Permite desinstalar la app. Para volver a activarlo se requiere ADB o QR.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = PgDanger
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !verifying,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("unenroll_pin_cancel_button")
            ) {
                Text("Cancelar")
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val now = SystemClock.elapsedRealtime()
                    val currentState = attemptStore.currentState(now)
                    if (currentState.isLocked(now)) {
                        val wait = PinAttemptPolicy.formatRemainingTime(currentState.remainingLockMs(now))
                        errorText = "Demasiados intentos incorrectos. Intenta de nuevo en $wait."
                        pinInput = ""
                        return@Button
                    }
                    if (pinInput.isBlank()) {
                        errorText = "Ingresa el PIN."
                        return@Button
                    }
                    val entered = pinInput
                    verifying = true
                    scope.launch {
                        val valid = withContext(Dispatchers.Default) {
                            PinVerifier.verifyUnenrollPin(entered, storage.unenrollPinHash())
                        }
                        verifying = false
                        if (!valid) {
                            val failNow = SystemClock.elapsedRealtime()
                            val nextState = attemptStore.recordFailure(failNow)
                            errorText = if (nextState.isLocked(failNow)) {
                                val wait = PinAttemptPolicy.formatRemainingTime(nextState.remainingLockMs(failNow))
                                "Demasiados intentos incorrectos. Bloqueado por $wait."
                            } else {
                                val left = nextState.remainingAttemptsBeforeLock()
                                "PIN incorrecto ($left ${if (left == 1) "intento restante" else "intentos restantes"})."
                            }
                            pinInput = ""
                        } else {
                            attemptStore.reset()
                            onAuthorized(clearDeviceOwner)
                        }
                    }
                },
                enabled = !verifying,
                colors = ButtonDefaults.buttonColors(containerColor = PgDanger),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("unenroll_pin_confirm_button")
            ) {
                if (verifying) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.onError,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(if (verifying) "Verificando…" else "Desenrolar")
            }
        }
    )
}

@Composable
fun ChangeUnenrollPinDialog(
    onDismiss: () -> Unit,
    onPinUpdated: () -> Unit,
) {
    val context = LocalContext.current
    val storage = remember(context) { SecureStorage(context) }
    val attemptStore = remember(context) { PinAttemptStore(context, "unenroll_pin") }
    val scope = rememberCoroutineScope()

    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var showPins by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        icon = {
            Surface(
                color = PgAccentSoft,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = null,
                        tint = PgAccent,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        },
        title = {
            Text("Cambiar PIN de desenrolamiento")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Ingresa el PIN actual y define uno nuevo de 4 a 12 dígitos.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = currentPin,
                    onValueChange = { currentPin = it.filter(Char::isDigit).take(12); errorText = null },
                    label = { Text("PIN actual") },
                    singleLine = true,
                    enabled = !saving,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = if (showPins) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(
                            onClick = { showPins = !showPins },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = if (showPins) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (showPins) "Ocultar PIN" else "Mostrar PIN"
                            )
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("change_unenroll_current_pin_input")
                )
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { newPin = it.filter(Char::isDigit).take(12); errorText = null },
                    label = { Text("Nuevo PIN") },
                    singleLine = true,
                    enabled = !saving,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = if (showPins) VisualTransformation.None else PasswordVisualTransformation(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("change_unenroll_new_pin_input")
                )
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { confirmPin = it.filter(Char::isDigit).take(12); errorText = null },
                    label = { Text("Confirmar nuevo PIN") },
                    singleLine = true,
                    enabled = !saving,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = if (showPins) VisualTransformation.None else PasswordVisualTransformation(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("change_unenroll_confirm_pin_input")
                )
                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = PgDanger
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !saving,
                modifier = Modifier.height(48.dp)
            ) {
                Text("Cancelar")
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val now = SystemClock.elapsedRealtime()
                    val currentState = attemptStore.currentState(now)
                    if (currentState.isLocked(now)) {
                        val wait = PinAttemptPolicy.formatRemainingTime(currentState.remainingLockMs(now))
                        errorText = "Demasiados intentos incorrectos. Intenta de nuevo en $wait."
                        currentPin = ""
                        return@Button
                    }
                    if (!PinVerifier.isValidNewUnenrollPin(newPin)) {
                        errorText = "El nuevo PIN debe tener entre 4 y 12 dígitos."
                        return@Button
                    }
                    if (newPin != confirmPin) {
                        errorText = "El nuevo PIN y la confirmación no coinciden."
                        return@Button
                    }
                    val oldCandidate = currentPin
                    val newCandidate = newPin
                    saving = true
                    scope.launch {
                        val result = withContext(Dispatchers.Default) {
                            val ok = PinVerifier.verifyUnenrollPin(oldCandidate, storage.unenrollPinHash())
                            if (!ok) {
                                null
                            } else {
                                PinVerifier.hash(newCandidate)
                            }
                        }
                        saving = false
                        if (result == null) {
                            val failNow = SystemClock.elapsedRealtime()
                            val nextState = attemptStore.recordFailure(failNow)
                            errorText = if (nextState.isLocked(failNow)) {
                                val wait = PinAttemptPolicy.formatRemainingTime(nextState.remainingLockMs(failNow))
                                "Demasiados intentos incorrectos. Bloqueado por $wait."
                            } else {
                                val left = nextState.remainingAttemptsBeforeLock()
                                "PIN actual incorrecto ($left ${if (left == 1) "intento restante" else "intentos restantes"})."
                            }
                            currentPin = ""
                        } else {
                            if (storage.saveUnenrollPinHash(result)) {
                                attemptStore.reset()
                                onPinUpdated()
                            } else {
                                errorText = "No se pudo guardar el nuevo PIN."
                            }
                        }
                    }
                },
                enabled = !saving,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("change_unenroll_pin_save_button")
            ) {
                Text(if (saving) "Guardando…" else "Guardar")
            }
        }
    )
}
