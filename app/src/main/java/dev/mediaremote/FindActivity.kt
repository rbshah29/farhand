package dev.mediaremote

import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import dev.mediaremote.service.CommandService
import dev.mediaremote.ui.FarhandTheme
import dev.mediaremote.ui.FindScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class FindActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ringing = (application as App).ringing
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { FarhandTheme((application as App).settings) { FindScreen(ringing) { startService(CommandService.stopRingingIntent(this)) } } }
        lifecycleScope.launch {
            ringing.first { it == null }
            finish()
        }
    }
}
