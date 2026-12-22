package com.vertex.dm

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.vertex.dm.core.datastore.PinCredentialStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun AppLockScreen(
    biometricAvailable: Boolean,
    biometricEnabled: Boolean,
    biometricError: String? = null,
    onPinSubmit: suspend (String) -> Boolean,
    onBiometric: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var failedAttempts by remember { mutableIntStateOf(0) }
    var lockoutUntilElapsedMs by remember { mutableLongStateOf(0L) }
    var lockoutSecondsRemaining by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(lockoutUntilElapsedMs) {
        if (lockoutUntilElapsedMs <= 0L) {
            lockoutSecondsRemaining = 0
            return@LaunchedEffect
        }
        while (true) {
            val remainingMs = lockoutUntilElapsedMs - SystemClock.elapsedRealtime()
            if (remainingMs <= 0L) {
                lockoutSecondsRemaining = 0
                lockoutUntilElapsedMs = 0L
                break
            }
            lockoutSecondsRemaining = ((remainingMs + 999L) / 1000L).toInt()
            delay(250L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Outlined.Lock, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.app_lock_title), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.app_lock_subtitle), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            value = pin,
            onValueChange = {
                if (it.length <= PinCredentialStore.MAX_PIN_LENGTH && it.all(Char::isDigit)) {
                    pin = it
                    error = false
                }
            },
            label = { Text(stringResource(R.string.app_lock_pin)) },
            singleLine = true,
            enabled = !verifying && lockoutSecondsRemaining == 0,
            isError = error,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        when {
            lockoutSecondsRemaining > 0 -> {
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.app_lock_locked_out, lockoutSecondsRemaining),
                    color = MaterialTheme.colorScheme.error,
                )
            }

            error -> {
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.app_lock_incorrect_pin), color = MaterialTheme.colorScheme.error)
            }

            !biometricError.isNullOrBlank() -> {
                Spacer(Modifier.height(6.dp))
                Text(biometricError, color = MaterialTheme.colorScheme.error)
            }
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                if (verifying || lockoutSecondsRemaining > 0) return@Button
                verifying = true
                error = false
                val candidate = pin
                scope.launch {
                    val ok = onPinSubmit(candidate)
                    verifying = false
                    if (ok) {
                        failedAttempts = 0
                        lockoutUntilElapsedMs = 0L
                        pin = ""
                    } else {
                        error = true
                        failedAttempts++
                        val backoffSec = lockoutDurationSeconds(failedAttempts)
                        if (backoffSec > 0) {
                            lockoutUntilElapsedMs = SystemClock.elapsedRealtime() + backoffSec * 1000L
                        }
                    }
                }
            },
            enabled = !verifying &&
                lockoutSecondsRemaining == 0 &&
                pin.length >= PinCredentialStore.MIN_PIN_LENGTH,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.app_lock_unlock))
        }
        if (biometricAvailable && biometricEnabled) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onBiometric, enabled = !verifying, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Fingerprint, null)
                Spacer(Modifier.padding(horizontal = 4.dp))
                Text(stringResource(R.string.app_lock_biometric))
            }
        }
    }
}

internal fun lockoutDurationSeconds(failedAttempts: Int): Int = when {
    failedAttempts < 3 -> 0
    failedAttempts == 3 -> 5
    failedAttempts == 4 -> 15
    failedAttempts == 5 -> 30
    else -> 60
}
