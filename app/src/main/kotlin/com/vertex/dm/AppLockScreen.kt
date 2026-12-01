package com.vertex.dm

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import com.vertex.dm.R
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.delay

// PIN creation requires 6-12 digits; the unlock form enforces the same
// minimum so a short PIN can never be submitted. Five consecutive wrong
// PINs trigger a lockout (30s, doubling each time, capped at 5 minutes).
private const val MIN_PIN_LENGTH = 6
private const val MAX_FAILED_ATTEMPTS = 5
private const val BASE_LOCKOUT_SECONDS = 30L
private const val MAX_LOCKOUT_SECONDS = 300L

@Composable
fun AppLockScreen(
    biometricAvailable: Boolean,
    biometricEnabled: Boolean,
    onPinSubmit: (String) -> Boolean,
    onBiometric: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var failedAttempts by remember { mutableIntStateOf(0) }
    var lockoutCount by remember { mutableIntStateOf(0) }
    var lockoutUntilMs by remember { mutableLongStateOf(0L) }
    var remainingSeconds by remember { mutableLongStateOf(0L) }
    val lockedOut = lockoutUntilMs > SystemClock.elapsedRealtime()

    LaunchedEffect(lockoutUntilMs) {
        while (SystemClock.elapsedRealtime() < lockoutUntilMs) {
            remainingSeconds =
                (lockoutUntilMs - SystemClock.elapsedRealtime() + 999) / 1000
            delay(1_000)
        }
        remainingSeconds = 0
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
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
            onValueChange = { if (it.length <= 12 && it.all(Char::isDigit)) { pin = it; error = false } },
            label = { Text(stringResource(R.string.app_lock_pin)) },
            singleLine = true,
            isError = error,
            enabled = !lockedOut,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        if (error) Text(stringResource(R.string.app_lock_incorrect_pin), color = MaterialTheme.colorScheme.error)
        if (lockedOut) {
            Text(
                stringResource(R.string.app_lock_too_many_attempts, remainingSeconds),
                color = MaterialTheme.colorScheme.error,
            )
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                if (onPinSubmit(pin)) {
                    failedAttempts = 0
                    lockoutCount = 0
                } else {
                    error = true
                    failedAttempts++
                    if (failedAttempts >= MAX_FAILED_ATTEMPTS) {
                        val seconds = (BASE_LOCKOUT_SECONDS shl lockoutCount)
                            .coerceAtMost(MAX_LOCKOUT_SECONDS)
                        lockoutCount++
                        failedAttempts = 0
                        lockoutUntilMs = SystemClock.elapsedRealtime() + seconds * 1000
                    }
                }
            },
            enabled = pin.length >= MIN_PIN_LENGTH && !lockedOut,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.app_lock_unlock))
        }
        if (biometricAvailable && biometricEnabled) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onBiometric, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Fingerprint, null)
                Spacer(Modifier.padding(horizontal = 4.dp))
                Text(stringResource(R.string.app_lock_biometric))
            }
        }
    }
}
