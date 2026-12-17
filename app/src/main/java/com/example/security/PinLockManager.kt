package com.example.security

import com.example.data.preferences.AppPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import java.util.Arrays

class PinLockManager(
    private val preferences: AppPreferences,
    private val cryptoManager: CryptoManager
) {
    private val _isLocked = MutableStateFlow(false)
    val isLocked: StateFlow<Boolean> = _isLocked.asStateFlow()

    private var lastBackgroundedAt: Long = 0L

    suspend fun initializeLockState() {
        val state = preferences.stateFlow.first()
        if (state.pinEnabled) {
            _isLocked.value = true
        }
    }

    fun onAppBackgrounded() {
        lastBackgroundedAt = System.currentTimeMillis()
    }

    suspend fun onAppForegrounded() {
        val state = preferences.stateFlow.first()
        if (!state.pinEnabled) {
            _isLocked.value = false
            return
        }
        val timeoutSec = state.lockTimeoutSeconds
        if (timeoutSec < 0) return
        if (lastBackgroundedAt > 0L) {
            val elapsedMs = System.currentTimeMillis() - lastBackgroundedAt
            if (elapsedMs >= timeoutSec * 1000L) {
                _isLocked.value = true
            }
        }
    }

    fun lockNow() {
        _isLocked.value = true
    }

    suspend fun setupOrChangePin(newPin: String, timeoutSeconds: Int) {
        val chars = newPin.toCharArray()
        try {
            val (hash, salt) = cryptoManager.hashPin(chars)
            preferences.savePin(hash, salt, timeoutSeconds)
            _isLocked.value = false
        } finally {
            Arrays.fill(chars, '\u0000')
        }
    }

    suspend fun unlockWithPin(pinInput: String): PinVerifyResult {
        val state = preferences.stateFlow.first()
        val now = System.currentTimeMillis()
        if (state.lockoutUntilMs > now) {
            val remainingSec = ((state.lockoutUntilMs - now) / 1000L).coerceAtLeast(1L)
            return PinVerifyResult.LockedOut(remainingSec)
        }
        val creds = preferences.getPinCredentials() ?: return PinVerifyResult.Success.also {
            _isLocked.value = false
        }
        val chars = pinInput.toCharArray()
        val ok = try {
            cryptoManager.verifyPin(chars, creds.first, creds.second)
        } finally {
            Arrays.fill(chars, '\u0000')
        }
        return if (ok) {
            preferences.recordPinAttempt(0, 0L)
            _isLocked.value = false
            PinVerifyResult.Success
        } else {
            val nextAttempts = state.failedPinAttempts + 1
            val lockoutMs = if (nextAttempts >= 5) {
                val penaltySec = (nextAttempts - 4) * 30L
                now + penaltySec * 1000L
            } else 0L
            preferences.recordPinAttempt(nextAttempts, lockoutMs)
            if (lockoutMs > now) {
                PinVerifyResult.LockedOut((lockoutMs - now) / 1000L)
            } else {
                PinVerifyResult.Invalid(attemptsRemaining = 5 - nextAttempts)
            }
        }
    }

    suspend fun resetPinAfterGoogleVerification(newPin: String): Boolean {
        val state = preferences.stateFlow.first()
        if (state.googleEmail.isNullOrBlank()) return false
        setupOrChangePin(newPin, state.lockTimeoutSeconds)
        return true
    }
}

sealed class PinVerifyResult {
    data object Success : PinVerifyResult()
    data class Invalid(val attemptsRemaining: Int) : PinVerifyResult()
    data class LockedOut(val secondsRemaining: Long) : PinVerifyResult()
}
