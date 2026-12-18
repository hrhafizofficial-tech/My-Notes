package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.security.PinVerifyResult
import kotlinx.coroutines.launch

@Composable
fun PinLockScreen(
    hasGoogleAccount: Boolean,
    googleEmail: String?,
    recoveryError: String? = null,
    onVerifyPin: suspend (String) -> PinVerifyResult,
    onRecoverPinWithGoogle: (newPin: String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var enteredPin by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var showRecoveryDialog by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_launcher_art),
                contentDescription = "My Notes App Icon",
                modifier = Modifier
                    .size(76.dp)
                    .clip(RoundedCornerShape(18.dp))
            )
            Spacer(Modifier.height(12.dp))
            Text("My Notes", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("Enter PIN to Unlock", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(20.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val dotsCount = maxOf(4, enteredPin.length)
                repeat(dotsCount) { idx ->
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(
                                if (idx < enteredPin.length) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                            )
                    )
                }
            }

            val activeError = errorMsg ?: recoveryError
            if (activeError != null) {
                Spacer(Modifier.height(10.dp))
                Text(activeError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            Spacer(Modifier.height(24.dp))

            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9")
            )
            rows.forEach { r ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    r.forEach { digit ->
                        FilledTonalButton(
                            onClick = {
                                if (enteredPin.length < 8) {
                                    enteredPin += digit
                                    errorMsg = null
                                }
                            },
                            shape = CircleShape,
                            modifier = Modifier.size(68.dp)
                        ) {
                            Text(digit, style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { if (enteredPin.isNotEmpty()) enteredPin = enteredPin.dropLast(1) },
                    modifier = Modifier.size(68.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Backspace, "Backspace")
                }
                FilledTonalButton(
                    onClick = { if (enteredPin.length < 8) enteredPin += "0" },
                    shape = CircleShape,
                    modifier = Modifier.size(68.dp)
                ) {
                    Text("0", style = MaterialTheme.typography.titleLarge)
                }
                Button(
                    onClick = {
                        scope.launch {
                            when (val res = onVerifyPin(enteredPin)) {
                                PinVerifyResult.Success -> enteredPin = ""
                                is PinVerifyResult.Invalid -> {
                                    enteredPin = ""
                                    errorMsg = "Incorrect PIN. ${res.attemptsRemaining} attempts left."
                                }
                                is PinVerifyResult.LockedOut -> {
                                    enteredPin = ""
                                    errorMsg = "Too many wrong attempts. Try again in ${res.secondsRemaining}s."
                                }
                            }
                        }
                    },
                    shape = CircleShape,
                    enabled = enteredPin.length >= 4,
                    modifier = Modifier.size(68.dp).testTag("pin_unlock_btn")
                ) {
                    Text("OK")
                }
            }

            Spacer(Modifier.height(18.dp))
            if (hasGoogleAccount) {
                TextButton(onClick = { showRecoveryDialog = true }) {
                    Text("Forgot PIN? Recover via Google ($googleEmail)")
                }
            }
        }
    }

    if (showRecoveryDialog) {
        var newPin by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showRecoveryDialog = false },
            title = { Text("Reset PIN via Verified Google Account") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Verified Account: $googleEmail\nExisting local data remains intact. Note: Encrypted cloud backups still require your separate Recovery Passphrase.")
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { if (it.length <= 8 && it.all { c -> c.isDigit() }) newPin = it },
                        label = { Text("New PIN (4-8 digits)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRecoverPinWithGoogle(newPin)
                        showRecoveryDialog = false
                    },
                    enabled = newPin.length >= 4
                ) { Text("Set New PIN") }
            },
            dismissButton = { TextButton(onClick = { showRecoveryDialog = false }) { Text("Cancel") } }
        )
    }
}
