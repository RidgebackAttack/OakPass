package io.github.ridgebackattack.oakpass

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/** Entsperren per Fingerabdruck, Gesicht oder Bildschirmsperre. */
object Auth {
    private const val KINDS = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL

    /** Ohne Bildschirmsperre auf dem Gerät gibt es nichts zu prüfen. */
    fun available(activity: FragmentActivity) =
        BiometricManager.from(activity).canAuthenticate(KINDS) == BiometricManager.BIOMETRIC_SUCCESS

    fun prompt(activity: FragmentActivity, title: String, onSuccess: () -> Unit) {
        if (!available(activity)) {
            onSuccess()
            return
        }
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
        })
        val info = BiometricPrompt.PromptInfo.Builder().setTitle(title).setAllowedAuthenticators(KINDS).build()
        runCatching { prompt.authenticate(info) }
    }
}

/** Geschützte Karten: einmal entsperrt bleiben sie offen, bis die App in den Hintergrund geht (höchstens 5 Minuten). */
object CardLock {
    private val opened = HashMap<String, Long>()

    fun isOpen(id: String): Boolean = synchronized(opened) { (opened[id] ?: 0L) > now() - 5 * 60_000L }

    fun open(id: String) = synchronized(opened) { opened[id] = now() }

    fun closeAll() = synchronized(opened) { opened.clear() }
}
