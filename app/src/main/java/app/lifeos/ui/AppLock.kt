package app.lifeos.ui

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

internal fun authenticate(activity: FragmentActivity, success: () -> Unit, failure: (String) -> Unit) {
    val biometric = BiometricManager.Authenticators.BIOMETRIC_STRONG
    val credentialAvailable = activity.getSystemService(android.app.KeyguardManager::class.java).isDeviceSecure
    val authenticators = if (Build.VERSION.SDK_INT >= 30 && credentialAvailable) {
        biometric or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    } else biometric
    if (BiometricManager.from(activity).canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
        failure("Set up a device screen lock or biometrics in Android settings.")
        return
    }
    val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = success()
        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = failure(errString.toString())
    })
    val info = BiometricPrompt.PromptInfo.Builder().setTitle("Unlock LifeOS")
        .setAllowedAuthenticators(authenticators)
    if (authenticators == biometric) info.setNegativeButtonText("Cancel")
    prompt.authenticate(info.build())
}

@Composable
fun AppLock(activity: FragmentActivity, unlock: () -> Unit) {
    var error by remember { mutableStateOf<String?>(null) }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally) {
            LifeMark()
            Text("LifeOS is locked", style = MaterialTheme.typography.headlineMedium)
            Button(onClick = { authenticate(activity, unlock, { error = it }) }) { Text("Unlock") }
            error?.let { Text(it) }
        }
    }
}
