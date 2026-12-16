package app.lifeos.ui

import app.lifeos.R

import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

internal fun authenticate(activity: FragmentActivity, strings: android.content.res.Resources,
    success: () -> Unit, failure: (String) -> Unit) {
    val biometric = BiometricManager.Authenticators.BIOMETRIC_STRONG
    val credentialAvailable = activity.getSystemService(android.app.KeyguardManager::class.java).isDeviceSecure
    val authenticators = if (Build.VERSION.SDK_INT >= 30 && credentialAvailable) {
        biometric or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    } else biometric
    if (BiometricManager.from(activity).canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
        failure(strings.getString(R.string.ui_set_up_a_device_screen_lock_or_biometrics_in_android_settings))
        return
    }
    val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = success()
        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = failure(errString.toString())
    })
    val info = BiometricPrompt.PromptInfo.Builder().setTitle(strings.getString(R.string.ui_unlock_lifeos))
        .setAllowedAuthenticators(authenticators)
    if (authenticators == biometric) info.setNegativeButtonText(strings.getString(R.string.ui_cancel))
    prompt.authenticate(info.build())
}

@Composable
fun AppLock(activity: FragmentActivity, unlock: () -> Unit) {
    val strings = uiResources()
    var error by remember { mutableStateOf<String?>(null) }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally) {
            LifeMark()
            Text(uiText(R.string.ui_lifeos_is_locked), style = MaterialTheme.typography.headlineMedium)
            Button(onClick = { authenticate(activity, strings, unlock, { error = it }) }) { Text(uiText(R.string.ui_unlock)) }
            error?.let { Text(it) }
        }
    }
}
