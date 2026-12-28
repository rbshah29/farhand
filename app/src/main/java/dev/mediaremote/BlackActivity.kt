package dev.mediaremote

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BlackActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val black = View(this).apply {
            setBackgroundColor(Color.BLACK)
            contentDescription = "Black screen. Tap to close."
            setOnClickListener { finish() }
        }
        setContentView(black)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply { screenBrightness = MIN_BRIGHTNESS }
        WindowCompat.getInsetsController(window, black).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        val app = application as App
        app.blackScreen.value = true
        lifecycleScope.launch {
            combine(app.camera, app.blackScreen) { camera, black -> camera == null || !black }.first { it }
            finish()
        }
    }

    override fun onDestroy() {
        if (isFinishing) (application as App).blackScreen.value = false
        super.onDestroy()
    }

    private companion object {
        const val MIN_BRIGHTNESS = 0.01f
    }
}
