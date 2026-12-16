package app.lifeos

import android.os.Bundle
import android.content.Intent
import app.lifeos.capture.ImportBatch
import androidx.fragment.app.FragmentActivity
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.view.WindowManager
import app.lifeos.ui.AppLock
import app.lifeos.ui.LifeTheme
import app.lifeos.ai.AiViewModel
import app.lifeos.automation.AutomationViewModel
import app.lifeos.ui.Onboarding
import app.lifeos.data.DisplayPreferences
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import app.lifeos.ui.LifeOs
import app.lifeos.ui.LifeViewModel
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    private val model: LifeViewModel by viewModels()
    private val ai: AiViewModel by viewModels()
    private val automation: AutomationViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        splash.setKeepOnScreenCondition { model.privacy.value == null }
        setContent {
            val privacy by model.privacy.collectAsStateWithLifecycle()
            val unlocked by model.unlocked.collectAsStateWithLifecycle()
            val display by model.display.collectAsStateWithLifecycle()
            val current = privacy
            SideEffect {
                if (current?.lock == true) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            if (current != null) {
                if (current.lock && !unlocked) {
                    LifeTheme(display) { AppLock(this@MainActivity, model::unlock) }
                } else if (!current.onboarded) {
                    LifeTheme(display) { Onboarding { model.finishOnboarding() } }
                } else LifeOs(model, ai, automation)
            }
        }
        consumeShare(intent)
    }

    override fun onStop() {
        if (!isChangingConfigurations) model.lock()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        consumeShare(intent)
    }

    private fun consumeShare(incoming: Intent) {
        val batch = runCatching { ImportBatch.read(incoming) }.getOrNull()
        val link = incoming.data
        if (batch == null && link == null) return
        setIntent(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN))
        batch?.let { model.import(it) }
        link?.let(model::follow)
    }
}
