package com.lifestyletracker.ui

import android.app.Activity
import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Keeps saved information behind the phone's fingerprint or PIN. */
object AppLock {
    var unlocked by mutableStateOf(false)
        private set
    /** Copied from Settings by MainActivity. */
    var lockAfterMs = 60_000L

    private var visibleScreens = 0
    private var leftAt = 0L
    private var allowAwayUntil = 0L
    /** True while one of the app's screens is showing. */
    val visible get() = visibleScreens > 0

    /** Call before opening a file picker or a system settings page, so coming straight back doesn't lock. */
    fun expectShortTrip() { allowAwayUntil = SystemClock.elapsedRealtime() + 5 * 60_000L }

    /** The trip ended without leaving the app, so the lock works as usual again. */
    fun tripOver() { if (visibleScreens > 0) allowAwayUntil = 0 }

    fun onStarted() {
        if (visibleScreens++ == 0) {
            val now = SystemClock.elapsedRealtime()
            if (now > allowAwayUntil && now - leftAt >= lockAfterMs) unlocked = false
            allowAwayUntil = 0
        }
    }

    fun onStopped() {
        if (--visibleScreens == 0) leftAt = SystemClock.elapsedRealtime()
    }

    /** False when the phone has no PIN, pattern, password or fingerprint at all. */
    fun phoneHasLock(a: Activity) = a.getSystemService(KeyguardManager::class.java).isDeviceSecure

    fun ask(a: Activity, title: String, onSuccess: () -> Unit) {
        if (!phoneHasLock(a)) { onSuccess(); return }
        // Typing a PIN can briefly cover this app; that must not count as leaving it.
        expectShortTrip()
        BiometricPrompt.Builder(a).setTitle(title)
            .setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL).build()
            .authenticate(CancellationSignal(), a.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) { tripOver(); onSuccess() }
                override fun onAuthenticationError(code: Int, message: CharSequence) = tripOver()
            })
    }

    fun unlock(a: Activity) = ask(a, "Unlock LifestyleTracker") { unlocked = true }
}
